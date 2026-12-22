"""Read-only incremental historical classification using the R80/R86 ledger rules.

Bootstrap from an independently verified full literal prefix ONCE. Subsequent
reads consume only the exact bounded suffix, with all scope boundaries intact.
Local checksums detect corruption; neither a checkpoint nor a report authorizes
remote reuse, establishes freshness, or proves human review. No network writes.
"""
from dataclasses import asdict, dataclass
import json
import os
from pathlib import Path
import re
import tempfile
import unicodedata

from change_reader import Anchor, _valid, _read_interval
from ledger_archive import HEADER, History, MAX_ARCHIVE_BYTES
from reader import _unique
from staged import encode, digest, require, string_ok, hash_ok, Refused

SCHEMA = 'bf-reviewed-replay-v1'
BULK = 'MY_SUMMONER_BULK_PROFILE'
MEMBER = 'MY_SUMMONER_MEMBERSHIP_V1'
PARTIAL = 'PROVISIONAL_PARTIAL'
COMPLETE = 'COMPLETE_MEMBERSHIP'
MAX_FIELDS = 200_000
MAX_STATE_BYTES = 32 * 1024 * 1024
MAX_EVENTS = 50_000
MAX_EVENT_BYTES = 16 * 1024 * 1024
ID = r'[1-9][0-9]{0,31}'
WHOLE = r'(?:0|[1-9][0-9]{0,15})'
UNIT_NUM = set('unit_id level max_level rarity cost bb_level sbb_level exp sphere_slots omni_boost elgif_id evolution_id imp_hp imp_atk imp_def imp_rec sp_spent sp_available sp_max sp_selected_count'.split())
ITEM_NUM = set('owned stock worn type rarity'.split())
ACCOUNT_NUM = set('level raid_rank raid_class exp exp_to_next deck_cost_cap active_squad hunter_rank unit_box_used unit_box_capacity item_box_used item_box_capacity energy_now energy_max arena_orbs_now arena_orbs_max gems zel karma merit_points merit_points_lifetime friend_points hunter_orbs guild_tokens brave_medals brave_insignia brave_points_available brave_points_total'.split())
ACCOUNT_LIST = set('vortex_keys event_tokens summon_tickets selector_tickets'.split())
LABEL_DENY = re.compile(r'https?:|www\.|/my-summoner|[\w.+-]+@[\w.-]+\.[a-z]{2,}|\b(?:password|access token|refresh token|session token|authorization code|api key|cookie)\b|[\x00-\x1f\x7f]', re.I|re.ASCII)
CATEGORIES = {'UNITS','ITEMS','SPHERES','SQUADS','ACCOUNT'}


def _label(value):
    return bool(value) and value == value.strip(''.join(chr(i) for i in range(33))) and len(value.encode('utf-16-le')) <= 512 and not LABEL_DENY.search(value)


def _list(value, maximum, grammar):
    parts = value.split(',')
    return len(parts) <= maximum and all(re.fullmatch(grammar, p) for p in parts)


def _valid_field(category, key, value):
    # Conservative port of R73BulkData.validField. Unsupported/invalid values
    # remain UNVERIFIED, not confirmed changes. Never expose rejected raw values.
    if not string_ok(value) or len(value.encode('utf-16-le')) > 9000: return False
    whole = bool(re.fullmatch(WHOLE,value))
    if category == 'UNITS':
        if key in ('unit_id','elgif_id','evolution_id','dbb_partner_copy_id'): return bool(re.fullmatch(ID,value))
        if key == 'omni_boost': return value in ('0','1','2','3')
        if key in UNIT_NUM: return whole
        if key in ('locked','maxed','dual_bb','dbb_unlocked'): return value in ('true','false')
        if key == 'sphere_by_slot': return _list(value,8,ID+'|empty')
        if key == 'spheres': return _list(value,8,ID)
        if key == 'sp_skill_ids': return _list(value,128,ID)
        return key in ('name','type','element') and _label(value)
    if category in ('ITEMS','SPHERES'):
        return whole if key in ITEM_NUM else key in ('name','sphere_type') and _label(value)
    if category == 'SQUADS':
        if key in ('deck_type','number','cost','cap'): return whole
        if re.fullmatch(r'slot_(?:[1-9]|10)_copy_id',key): return bool(re.fullmatch(ID,value))
        if re.fullmatch(r'slot_(?:[1-9]|10)_leader',key): return value in ('true','false')
        return key in ('label','kind') and _label(value)
    return category == 'ACCOUNT' and (whole if key in ACCOUNT_NUM else key in ACCOUNT_LIST and _list(value,64,ID+':'+WHOLE))


def _time(value):
    # R80 uses Java Long.parseLong, then requires a positive timestamp and
    # identical literal time cells. Java accepts BMP decimal digits and '+';
    # membership still requires the canonical decimal row on reconstruction.
    if not isinstance(value,str) or not value or value[0]=='-': return None
    digits=value[1:] if value[0]=='+' else value
    if not digits: return None
    at=0
    for c in digits:
        if ord(c)>0xffff: return None
        digit=unicodedata.decimal(c,None)
        if digit is None: return None
        at=at*10+digit
        if at>2**63-1: return None
    return at or None


def _key_ok(key):
    if not (isinstance(key,(tuple,list)) and len(key)==3 and all(isinstance(x,str) for x in key) and key[0] in CATEGORIES and
            re.fullmatch(r'[a-z][a-z0-9_]{0,63}',key[2])): return False
    category,record,_=key
    if category=='ACCOUNT': return record=='bulk-current'
    if category=='SQUADS': return bool(re.fullmatch('bulk-'+WHOLE+'-'+WHOLE,record))
    return bool(re.fullmatch('bulk-'+ID,record))


def _member_hash(scope, copies):
    return digest(('bf-membership-v1\n'+scope+'\n'+','.join(copies)).encode())


def _manifest(scope, at, copies):
    require(type(at) is int and 0<at<=2**63-1 and isinstance(copies,list) and 0<len(copies)<=5000 and
            all(isinstance(x,str) and re.fullmatch(ID,x) for x in copies) and copies==sorted(set(copies)), 'membership manifest identity')
    h=_member_hash(scope,copies); t=str(at); ident='membership-'+digest((scope+'\n'+t+'\n'+h).encode()); marker=f'{len(copies)}:{h}'
    def row(record,field,value,status): return [ident,scope,'MEMBERSHIP',t,COMPLETE,record,t,field,value,t,MEMBER,status]
    rows=[row('manifest','count_sha256',marker,'MEMBERSHIP_BEGIN')]
    for i in range(0,len(copies),100): rows.append(row(f'part-{i//100+1}','owned_copy_ids',','.join(copies[i:i+100]),'MEMBERSHIP_PART'))
    rows.append(row('manifest','count_sha256',marker,'MEMBERSHIP_COMPLETE'))
    return h,rows


def _view(key, prior):
    if prior is None: return {'value':None,'recorded_at':None,'state':'UNVERIFIED'}
    at,value,invalid,conflict,_=prior
    valid=_valid_field(key[0],key[2],value)
    return {'value':value if valid else None,'recorded_at':str(at) if at else None,
            'state':'LAST_RECORDED' if valid and not invalid and not conflict else 'UNVERIFIED'}


def _marker(category, field, status):
    if status=='UNVERIFIED': return 'UNVERIFIED_OBSERVATION'
    if field=='membership': return 'UNIT_ADDED' if status=='NEW' else 'UNIT_ABSENT_FROM_COMPLETE_MANIFEST'
    if status=='NEW': return 'FIRST_RECORDED_FIELD'
    if category=='UNITS':
        if field in ('sphere_by_slot','spheres','sphere_slots','elgif_id'): return 'EQUIPMENT_FIELD_CHANGED'
        if field=='type': return 'TYPING_FIELD_CHANGED'
        if field in ('unit_id','evolution_id','rarity'): return 'IDENTITY_OR_EVOLUTION_FIELD_CHANGED'
        if field in UNIT_NUM or field=='sp_skill_ids': return 'PROGRESSION_FIELD_CHANGED'
    if category in ('ITEMS','SPHERES') and field in ('owned','stock','worn'): return 'QUANTITY_FIELD_CHANGED'
    if category=='SQUADS': return 'SQUAD_FIELD_CHANGED'
    if category=='ACCOUNT': return 'ACCOUNT_FIELD_CHANGED'
    return 'FIELD_CHANGED'


class _Replay:
    def __init__(self, scope, *, collect):
        self.scope=scope; self.fields={}; self.record=None; self.membership=None; self.pending=[]
        self.collect=collect; self.events=[]; self.event_bytes=0; self.field_bytes=0

    def _event(self,n,key,old,new,status,row):
        if not self.collect: return
        e={'ledger_row':n,'category':key[0],'entity_id':key[1],'field':key[2],
           'old':old,'new':new,'status':status,'marker':_marker(key[0],key[2],status),'observation_id':row[0]}
        self.event_bytes+=len(encode(e))+1; require(len(self.events)<MAX_EVENTS and self.event_bytes<=MAX_EVENT_BYTES,'classified event cap')
        self.events.append(e)

    def _membership(self,n,row):
        if row[1]!=self.scope or row[10]!=MEMBER:
            self.pending.clear(); return
        status=row[11]
        if status=='MEMBERSHIP_BEGIN': self.pending=[list(row)]; return
        if status=='MEMBERSHIP_PART':
            if self.pending:
                require(len(self.pending)<=50,'membership part cap'); self.pending.append(list(row))
            return
        require(status=='MEMBERSHIP_COMPLETE' and self.pending,'membership completion without prefix')
        self.pending.append(list(row))
        copies=[x for p in self.pending[1:-1] for x in p[8].split(',')]
        at=_time(row[3]); h,canonical=_manifest(self.scope,at,copies)
        require(self.pending==canonical,'noncanonical membership manifest')
        old=self.membership
        require(old is None or at>old['at'] or at==old['at'] and h==old['hash'],'conflicting membership history')
        if old is not None:
            previous=set(old['copies']); current=set(copies)
            def member(value,time): return {'value':value,'recorded_at':str(time),'state':COMPLETE}
            for cid in sorted(current-previous): self._event(n,('UNITS','bulk-'+cid,'membership'),member('ABSENT',old['at']),member('PRESENT',at),'NEW',row)
            for cid in sorted(previous-current): self._event(n,('UNITS','bulk-'+cid,'membership'),member('PRESENT',old['at']),member('ABSENT',at),'ABSENT',row)
        self.membership={'at':at,'hash':h,'copies':copies}; self.pending=[]

    def observe(self,n,row):
        self._membership(n,row)
        if row[1]!=self.scope or row[10]!=BULK or row[4]!=PARTIAL:
            self.record=None; return
        if row[11]=='PROVISIONAL_RECORD': self.record=row[:7]; return
        if row[11]!='PROVISIONAL_FIELD' or self.record is None or row[:7]!=self.record:
            self.record=None; return
        key=(row[2],row[5],row[7]); require(_key_ok(key),'unsupported field identity')
        before=self.fields.get(key); at,value,invalid,conflict,rejected_hash=before or (0,None,False,False,None)
        seen=_time(row[9])
        if seen is None or row[9]!=row[3] or row[9]!=row[6]: invalid=True
        else:
            # Rejected field values are never retained as raw text, including
            # in the private cursor. Their hash preserves equality/conflict
            # detection without exposing out-of-grammar labels or values.
            valid=_valid_field(key[0],key[2],row[8]); new_value=row[8] if valid else None
            rejected=None if valid else digest(row[8].encode('utf-8'))
            if seen>at: at,value,conflict,rejected_hash=seen,new_value,False,rejected
            elif seen==at and (new_value,rejected)!=(value,rejected_hash): conflict=True
        after=(at,value,invalid,conflict,rejected_hash)
        if before is not None: self.field_bytes-=len(encode([*key,*before]))+1
        self.field_bytes+=len(encode([*key,*after]))+1
        self.fields[key]=after
        require(len(self.fields)<=MAX_FIELDS and self.field_bytes<=MAX_STATE_BYTES,'replay field cap')
        if self.collect:
            old_view,new_view=_view(key,before),_view(key,after)
            if before is None or (before[1],before[4],old_view['state'])!=(after[1],after[4],new_view['state']):
                status='UNVERIFIED' if new_view['state']=='UNVERIFIED' else 'NEW' if before is None else 'CHANGED'
                self._event(n,key,old_view,new_view,status,row)

    def freeze(self,anchor):
        require(_valid(anchor) and self.scope==anchor.scope and self.membership is not None and not self.pending,'complete reviewed membership unavailable')
        state={'schema':SCHEMA,'anchor':asdict(anchor),'record':self.record,'membership':self.membership,
               'fields':[[*key,*prior] for key,prior in sorted(self.fields.items())]}
        body=encode(state); require(len(body)<=MAX_STATE_BYTES,'replay checkpoint cap')
        return ReplayCheckpoint(anchor,body)


@dataclass(frozen=True)
class ReplayCheckpoint:
    anchor: Anchor
    body: bytes

    @property
    def sha256(self): return digest(self.body)


def _decode(checkpoint, *, collect):
    require(isinstance(checkpoint,ReplayCheckpoint) and _valid(checkpoint.anchor) and isinstance(checkpoint.body,bytes) and len(checkpoint.body)<=MAX_STATE_BYTES,'replay checkpoint shape')
    try:
        s=json.loads(checkpoint.body,object_pairs_hook=_unique)
        require(isinstance(s,dict) and set(s)=={'schema','anchor','record','membership','fields'} and s['schema']==SCHEMA and Anchor(**s['anchor'])==checkpoint.anchor and encode(s)==checkpoint.body,'replay checkpoint identity')
        r=_Replay(checkpoint.anchor.scope,collect=collect); m=s['membership']
        require(isinstance(m,dict) and set(m)=={'at','hash','copies'},'membership checkpoint shape')
        h,_=_manifest(r.scope,m['at'],m['copies']); require(h==m['hash'],'membership checkpoint digest');r.membership=m
        record=s['record'];require(record is None or isinstance(record,list) and len(record)==7 and all(string_ok(x) for x in record) and record[1]==r.scope and record[4]==PARTIAL,'record checkpoint shape');r.record=record
        fields=s['fields'];require(isinstance(fields,list) and len(fields)<=min(MAX_FIELDS,checkpoint.anchor.rows-1),'field checkpoint cap')
        for v in fields:
            require(isinstance(v,list) and len(v)==8 and _key_ok(v[:3]),'field checkpoint shape')
            key=tuple(v[:3]);at,value,invalid,conflict,rejected=v[3:]
            require(key not in r.fields and type(at) is int and 0<=at<=2**63-1 and type(invalid) is bool and type(conflict) is bool,'field checkpoint value')
            require((at>0 and ((_valid_field(key[0],key[2],value) and rejected is None) or (value is None and hash_ok(rejected)))) or (at==0 and value is None and rejected is None and invalid and not conflict),'field checkpoint evidence')
            r.fields[key]=(at,value,invalid,conflict,rejected);r.field_bytes+=len(encode(v))+1
        require(r.field_bytes<=MAX_STATE_BYTES,'replay field bytes')
        return r
    except (ValueError,TypeError,KeyError,UnicodeError,RecursionError) as e: raise Refused('replay checkpoint malformed') from e


def seed_reviewed(anchor, rows):
    """Replay a supplied trusted literal prefix once, including header. No I/O.

    `anchor` must already be independently observed/reviewed. The full chain is
    recomputed here; an unverified previous-fields dictionary is not accepted.
    """
    require(_valid(anchor),'invalid reviewed anchor'); h=History();r=_Replay(anchor.scope,collect=False);size=0
    for row in rows:
        require(h.count<anchor.rows and isinstance(row,list) and len(row)==len(HEADER) and all(string_ok(x) for x in row),'reviewed prefix literal shape')
        size+=sum(len(v.encode('utf-8'))+4 for v in row);require(size<=MAX_ARCHIVE_BYTES,'reviewed prefix byte cap')
        h.observe(row)
        if h.count>1: r.observe(h.count,row)
    require(h.count==anchor.rows and h.chain.hex()==anchor.history_sha256,'reviewed prefix digest mismatch')
    return r.freeze(anchor)


@dataclass(frozen=True)
class ClassifiedInterval:
    previous_sha256: str
    report_bytes: bytes
    checkpoint: ReplayCheckpoint

    @property
    def report(self): return json.loads(self.report_bytes,object_pairs_hook=_unique)

    @property
    def report_sha256(self): return digest(self.report_bytes)


def classify_interval(reviewed, observe, read_page):
    """Stable exact suffix plus old/new observations, with no implicit ack.

    All replay state is private to this invocation until stable chain proof
    succeeds. No additional range calls vs. the original interval reader.
    """
    r=_decode(reviewed,collect=True)
    result=_read_interval(reviewed.anchor,observe,read_page,_consume=r.observe,_collect=False)
    endpoint=Anchor(**result['to'])
    next_checkpoint=reviewed if endpoint==reviewed.anchor and result['rows_read']==0 else r.freeze(endpoint)
    result.pop('observations');result['proof']='EXACT_PUBLISHED_LEDGER_REPLAY_NOT_GAME_FRESHNESS'
    result['changes']=r.events;result['change_count']=len(r.events)
    result['recommendations']=[];result['recommendation_status']='NOT_EVALUATED'
    result['previous_checkpoint_sha256']=reviewed.sha256;result['next_checkpoint_sha256']=next_checkpoint.sha256
    return ClassifiedInterval(reviewed.sha256,encode(result),next_checkpoint)


class ReviewReplayStore:
    """Atomic private reviewed anchor + replay state. Caller serializes access.

    Local digest is corruption detection, not authentication. Explicit review
    remains a caller responsibility. The native read path never writes here.
    """
    def __init__(self,path): self.path=Path(path)
    def load(self):
        if not self.path.exists(): return None
        with self.path.open('rb') as f: raw=f.read(MAX_STATE_BYTES+66)
        require(65<len(raw)<=MAX_STATE_BYTES+65 and raw[64:65]==b'\n','review replay file size')
        body=raw[65:]; require(raw[:64]==digest(body).encode(),'review replay checksum')
        try: anchor=Anchor(**json.loads(body,object_pairs_hook=_unique)['anchor'])
        except (ValueError,TypeError,KeyError,RecursionError) as e: raise Refused('review replay file malformed') from e
        checkpoint=ReplayCheckpoint(anchor,body);_decode(checkpoint,collect=False);return checkpoint

    def _save(self,checkpoint):
        _decode(checkpoint,collect=False);raw=checkpoint.sha256.encode()+b'\n'+checkpoint.body
        fd,tmp=tempfile.mkstemp(prefix='.review-replay-',dir=self.path.parent)
        try:
            with os.fdopen(fd,'wb') as f: f.write(raw);f.flush();os.fsync(f.fileno())
            os.replace(tmp,self.path)
            d=os.open(self.path.parent,os.O_RDONLY)
            try: os.fsync(d)
            finally: os.close(d)
        finally:
            if os.path.exists(tmp): os.unlink(tmp)

    def initialize(self,checkpoint,*,explicit=False):
        require(explicit is True and self.load() is None,'explicit initial review required');self._save(checkpoint)

    def acknowledge(self,expected,interval,*,explicit=False):
        require(explicit is True and isinstance(expected,ReplayCheckpoint) and self.load()==expected and isinstance(interval,ClassifiedInterval) and interval.previous_sha256==expected.sha256,'review replay acknowledgment or cursor changed')
        a,b=expected.anchor,interval.checkpoint.anchor
        require(_valid(b) and (a.tracker,a.proof_scope,a.scope,a.ledger_id)==(b.tracker,b.proof_scope,b.scope,b.ledger_id) and a.rows<=b.rows and a.source_revision<=b.source_revision and a.observed_revision<=b.observed_revision and (a.rows!=b.rows or a.history_sha256==b.history_sha256) and (a.source_revision!=b.source_revision or a.rows==b.rows),'review replay regression')
        require(isinstance(interval.report_bytes,bytes) and len(interval.report_bytes)<=MAX_EVENT_BYTES+8192,'review replay report size')
        report=interval.report
        require(isinstance(report,dict) and encode(report)==interval.report_bytes and report.get('from')==asdict(a) and report.get('to')==asdict(b) and report.get('proof')=='EXACT_PUBLISHED_LEDGER_REPLAY_NOT_GAME_FRESHNESS' and report.get('review_status')=='NOT_ACKNOWLEDGED' and report.get('previous_checkpoint_sha256')==expected.sha256 and report.get('next_checkpoint_sha256')==interval.checkpoint.sha256,'review replay interval identity')
        self._save(interval.checkpoint)

"""Offline-only RAW planner and restart-safe protocol. No Google client.
Backend must implement literal readback, stable metadata and explicit rejection semantics.
Single exclusive writer required; revisions are not CAS locks.
"""
import hashlib
import json
import os
import re
import tempfile
from dataclasses import dataclass
from pathlib import Path

MAX_BYTES, MAX_ROWS, MAX_CELLS = 450_000, 1200, 20_000
BOOK_CELLS, EXPORT_CELLS, EXPORT_BYTES = 10_000_000, 2_000_000, 32*1024*1024
NAMES = frozenset(('Metadata','Current roster','Unit details','Equipment','Squads','Sphere catalog','Unit builds','Sphere availability'))

class Refused(Exception): pass
class Quota(Refused):
    """Explicit provider rejection, guaranteed no write. Caller honors Retry-After."""
class Interrupted(Refused): pass

def require(ok, reason):
    if not ok: raise Refused(reason)

def encode(value):
    return json.dumps(value, ensure_ascii=False, separators=(',',':'), sort_keys=True, allow_nan=False).encode('utf-8','strict')

def digest(data): return hashlib.sha256(data).hexdigest()
def hash_ok(s): return isinstance(s,str) and re.fullmatch('[0-9a-f]{64}',s) is not None

def string_ok(s):
    return isinstance(s,str) and len(s)<=20_000 and not any(0xD800<=ord(c)<=0xDFFF for c in s)

@dataclass(frozen=True, order=True)
class Grid:
    id: int
    rows: int
    cols: int
    owner: str

@dataclass(frozen=True)
class Chunk:
    sheet: int
    start: int
    rows: tuple
    body: bytes
    @property
    def end(self): return self.start+len(self.rows)
    @property
    def width(self): return len(self.rows[0])

@dataclass(frozen=True)
class Plan:
    generation: str
    source: str
    revision: int
    grids: tuple
    old_pointer: str
    chunks: tuple
    pointer: Chunk
    fingerprint: str


def raw(sheet, start, end, width, values):
    return encode({'valueInputOption':'RAW','includeValuesInResponse':False,'data':[{'dataFilter':{'gridRange':{'sheetId':sheet,'startRowIndex':start,'endRowIndex':end,'startColumnIndex':0,'endColumnIndex':width}},'majorDimension':'ROWS','values':values}]})


def split(sheet, rows):
    width=len(rows[0]); first=0
    while first<len(rows):
        end=first; row_bytes=0
        while end<len(rows) and end-first<min(MAX_ROWS,MAX_CELLS//width):
            n=len(encode(rows[end])); candidate=end+1
            size=len(raw(sheet,first,candidate,width,[]))+row_bytes+n+(end-first)
            if size>MAX_BYTES: break
            row_bytes+=n;end=candidate
        require(end>first,'single row exceeds RAW budget')
        part=rows[first:end]; body=raw(sheet,first,end,width,part)
        require(len(body)<=MAX_BYTES,'encoded RAW budget');yield Chunk(sheet,first,part,body)
        first=end


def plan(tables, grids, targets, pointer_id, old_pointer, generation, source, revision):
    """All grids, including manual/active/inactive, must be supplied; no resizing."""
    require(set(tables)==NAMES and set(targets)==NAMES,'eight table contract')
    require(isinstance(generation,str) and re.fullmatch('[A-Za-z0-9_-]{1,64}',generation),'generation ID')
    require(hash_ok(source) and type(revision)==int and 0<revision<2**63-10000,'source proof')
    require(string_ok(old_pointer),'old pointer shape')
    active_ids=set();active=[]
    if old_pointer:
        try: old=json.loads(old_pointer)
        except (TypeError,ValueError): raise Refused('old pointer malformed')
        require(isinstance(old,dict) and old.get('schema')=='bf-ai-stage-v1' and isinstance(old.get('generation'),str) and old['generation']!=generation,'active generation cannot be staged')
        active=old.get('tables');require(isinstance(active,list) and len(active)==8 and all(isinstance(t,dict) and type(t.get('sheetId'))==int and isinstance(t.get('name'),str) and type(t.get('rows'))==int and type(t.get('cols'))==int and hash_ok(t.get('sha256')) for t in active),'old pointer table manifest')
        active_ids={t['sheetId'] for t in active};require(len(active_ids)==8 and {t['name'] for t in active}==NAMES,'old pointer table identity')
    grids=tuple(sorted(grids)); by_id={g.id:g for g in grids}
    require(len(by_id)==len(grids) and all(type(g.id)==int and 0<=g.id<2**31 and type(g.rows)==int and type(g.cols)==int and g.rows>0 and g.cols>0 for g in grids),'grid metadata')
    require(sum(g.rows*g.cols for g in grids)<=BOOK_CELLS,'workbook allocated cell cap')
    require(len(set(targets.values())|{pointer_id})==9 and pointer_id in by_id and by_id[pointer_id]==Grid(pointer_id,1,1,'pointer'),'pointer grid ownership')
    require(active_ids<=set(by_id) and not active_ids.intersection(set(targets.values())|{pointer_id}),'active grid overlap')
    require(all(by_id[t['sheetId']]==Grid(t['sheetId'],t['rows'],t['cols'],'stage:'+old['generation']) for t in active),'active grid ownership')
    clean={}; cells=0; total_bytes=2+len(tables)-1
    for name in sorted(tables):
        rows=tables[name];require(isinstance(rows,(list,tuple)) and rows and isinstance(rows[0],(list,tuple)),'table shape')
        width=len(rows[0]);require(0<width<=128,'table width')
        cells+=len(rows)*width;require(cells<=EXPORT_CELLS,'export cell cap')
        require(all(isinstance(r,(list,tuple)) and len(r)==width and all(string_ok(v) for v in r) for r in rows),'literal table shape')
        require(len(set(rows[0]))==width and all(rows[0]),'header shape')
        sheet=targets[name];require(by_id.get(sheet)==Grid(sheet,len(rows),width,'stage:'+generation),'inactive exact grid ownership')
        total_bytes+=len(encode(name))+3+len(rows)-1
        for r in rows:
            total_bytes+=len(encode(r));require(total_bytes<=EXPORT_BYTES,'export byte cap')
        clean[name]=tuple(tuple(r) for r in rows)
    meta=clean['Metadata'];require(meta[0]==('key','value') and len({r[0] for r in meta[1:]})==len(meta)-1,'metadata keys')
    m=dict(meta[1:]);require(m.get('comparison_status')=='OFFLINE_FINAL_COMPARISON_MATCH' and m.get('ledger_revision')==str(revision) and m.get('final_revision')==str(revision),'final offline proof required')
    require(hash_ok(m.get('membership_sha256')) and hash_ok(m.get('roster_sha256')),'membership proof')
    ids=[]
    for name in ('Current roster','Unit builds'):
        rows=clean[name];require(rows[0][0]=='copy_id','copy ID header')
        a=[r[0] for r in rows[1:]];require(0<len(a)<=5000 and len(a)==len(set(a)) and all(re.fullmatch('[1-9][0-9]{0,31}',v) for v in a),'copy membership shape');ids.append(set(a))
    require(ids[0]==ids[1] and m.get('membership_count')==str(len(ids[0])),'membership count mismatch')
    chunks=[]; manifest=[]
    for name,rows in clean.items():
        sheet=targets[name];chunks.extend(split(sheet,rows));manifest.append({'name':name,'sheetId':sheet,'rows':len(rows),'cols':len(rows[0]),'sha256':digest(encode(rows))})
    pointer_value=encode({'schema':'bf-ai-stage-v1','generation':generation,'source_sha256':source,'source_revision':revision,'proof_scope':'OFFLINE_SYNTHETIC_ONLY','membership_sha256':m['membership_sha256'],'roster_sha256':m['roster_sha256'],'tables':manifest}).decode()
    require(string_ok(pointer_value),'pointer cell limit')
    pointer=next(split(pointer_id,((pointer_value,),)))
    fp=digest(encode([generation,source,revision,[[g.id,g.rows,g.cols,g.owner] for g in grids],old_pointer,[digest(c.body) for c in chunks],digest(pointer.body)]))
    return Plan(generation,source,revision,grids,old_pointer,tuple(chunks),pointer,fp)


class FileJournal:
    """Single-writer journal; atomically replace, fsync file and directory. No raw cells."""
    def __init__(self,path): self.path=Path(path)
    def load(self):
        if not self.path.exists(): return None
        with self.path.open('rb') as f: data=f.read(4097)
        require(len(data)<=4096,'journal size')
        try:
            outer=json.loads(data);state=outer['state'];require(outer['sha256']==digest(encode(state)),'journal checksum')
            require(set(state)=={'plan','next','revision','pending'} and hash_ok(state['plan']) and type(state['next'])==int and type(state['revision'])==int and type(state['pending'])==bool,'journal shape')
            return state
        except (ValueError,TypeError,KeyError): raise Refused('journal malformed')
    def save(self,state):
        data=encode({'state':state,'sha256':digest(encode(state))});require(len(data)<=4096,'journal size')
        fd,tmp=tempfile.mkstemp(prefix='.stage-',dir=self.path.parent)
        try:
            with os.fdopen(fd,'wb') as f: f.write(data);f.flush();os.fsync(f.fileno())
            os.replace(tmp,self.path)
            d=os.open(self.path.parent,os.O_RDONLY)
            try: os.fsync(d)
            finally: os.close(d)
        finally:
            if os.path.exists(tmp): os.unlink(tmp)


def publish(p, backend, journal):
    """Offline state machine. Backend.inspect -> (revision, source digest, grids).
    Backend.read(chunk) -> tuple of literal string rows, rejects notes/formulas/etc.
    Backend.write(chunk) -> exactly one attempted RAW write; Quota is known rejected.
    Any other failure leaves pending intent. No automatic retry of unresolved write.
    """
    parts=p.chunks+(p.pointer,); total=len(parts)
    def inspect():
        rev,src,grids=backend.inspect();require(src==p.source and tuple(sorted(grids))==p.grids,'source or grid changed');require(type(rev)==int and rev>0,'revision unavailable');return rev
    def stable(rev): require(inspect()==rev,'revision changed')
    def read(c):
        rows=backend.read(c)
        require(isinstance(rows,tuple) and len(rows)==len(c.rows) and all(isinstance(r,tuple) and len(r)==c.width and all(string_ok(v) for v in r) for r in rows),'nonliteral or incomplete readback')
        return rows
    def exact(c,expected,rev):
        stable(rev);require(read(c)==expected,'literal readback mismatch');stable(rev)
    def blank(c): return tuple(('',)*c.width for _ in c.rows)
    def old(rev): exact(p.pointer,((p.old_pointer,),),rev)
    def verified_data(rev):
        stable(rev)
        for c in p.chunks: require(read(c)==c.rows,'staged generation mismatch')
        stable(rev)
    def settle(expected):
        for _ in range(4):
            rev=inspect()
            require(expected-1<=rev<=expected,'unexpected revision advance')
            if rev==expected:return
        raise Refused('revision not settled; pending retained')
    def state(n,rev,pending): return {'plan':p.fingerprint,'next':n,'revision':rev,'pending':pending}
    s=journal.load()
    if s is None:
        stable(p.revision);old(p.revision)
        for c in p.chunks: require(read(c)==blank(c),'inactive range not empty')
        stable(p.revision);s=state(0,p.revision,False);journal.save(s)
    require(s['plan']==p.fingerprint and 0<=s['next']<=total and s['revision']==p.revision+s['next'] and not(s['pending'] and s['next']==total),'journal does not match plan')
    n,rev=s['next'],s['revision']
    if s['pending']:
        settle(rev+1);exact(parts[n],parts[n].rows,rev+1)
        if n==total-1: verified_data(rev+1)
        n+=1;rev+=1;journal.save(state(n,rev,False))
    while n<total:
        c=parts[n];old(rev)
        if n==total-1: verified_data(rev)
        else: exact(c,blank(c),rev)
        journal.save(state(n,rev,True))
        # A crash between journal and write is deliberately unresolved, not retried.
        stable(rev)
        try: backend.write(c)
        except Quota:
            journal.save(state(n,rev,False));raise
        settle(rev+1);exact(c,c.rows,rev+1)
        if n==total-1: verified_data(rev+1)
        n+=1;rev+=1;journal.save(state(n,rev,False))
    verified_data(rev);exact(p.pointer,p.pointer.rows,rev)
    return {'generation':p.generation,'revision':rev,'status':'OFFLINE_SYNTHETIC_VERIFIED'}

"""Offline model of preallocated-ID immutable remote staging. No network.

Only the concrete synthetic provider is admitted. Ambiguous creates remain
pending until exact ID metadata and content readback. Missing/inaccessible
objects never permit a new create or replacement ID. No pointer activation.
"""
from pathlib import Path
import re
from staged import encode,digest,require,hash_ok,Refused
from grouped_verify import parse,shape,CAP
from shadow_stage import prepare,finish,verified_mapping,check_bytes
from shadow_sync import LocalStore,_read,_put

SCOPE='https://www.googleapis.com/auth/drive.file'
ID=re.compile(r'sim_[A-Za-z0-9_-]{15,100}\Z')
ACCOUNT=re.compile(r'synthetic-[a-z0-9_-]{1,64}\Z')

class LostAck(Refused):pass
class Unavailable(Refused):pass
class Cooldown(Refused):pass
class Conflict(Refused):pass

def valid_id(value):return isinstance(value,str) and ID.fullmatch(value) is not None

def metadata(account,folder,fid,name,n):
    return dict(id=fid,name=name,mimeType='application/json',parents=[folder],
                ownedByMe=True,shared=False,trashed=False,size=n,account=account)

class SyntheticProvider:
    """In-memory fixture; all identifiers synthetic and all writes immutable."""
    def __init__(self,account='synthetic-owner',folder='sim_private_fixture_folder'):
        self.account=account;self.folder=folder;self.scopes=[SCOPE]
        self.private=True;self.blocked=False;self.pointer='a'*64
        self.objects={};self.allocated=set();self.counter=0;self.calls=[]
        self.allocate_fault=None;self.create_fault=None;self.read_fault=None
    def guard(self,account,folder,pointer):
        require(self.account==account and self.folder==folder and self.scopes==[SCOPE]
                and self.private is True and self.pointer==pointer,'provider context drift')
        if self.blocked:raise Cooldown('synthetic cooldown')
    def reserve(self,count):
        self.calls.append(('reserve',count))
        ids=[]
        for _ in range(count):
            self.counter+=1;fid=f'sim_allocated_{self.counter:020d}'
            self.allocated.add(fid);ids.append(fid)
        if self.allocate_fault=='lost':raise LostAck('reservation response lost')
        if self.allocate_fault=='duplicate' and ids:ids[-1]=ids[0]
        if self.allocate_fault=='short':ids=ids[:-1]
        if self.allocate_fault=='invalid' and ids:ids[0]='external-id'
        if self.allocate_fault=='collision' and ids and self.objects:ids[0]=next(iter(self.objects))
        return ids
    def create(self,meta,raw):
        fid=meta['id'];self.calls.append(('create',fid))
        require(fid in self.allocated and valid_id(fid),'synthetic reserved ID')
        mode=self.create_fault;self.create_fault=None
        if mode=='lost_before':raise LostAck('create outcome unknown')
        if mode=='cooldown':self.blocked=True;raise Cooldown('create outcome unknown')
        if fid in self.objects:raise Conflict('409')
        stored=dict(meta);payload=raw
        if mode=='wrong_bytes':payload=b'wrong'
        if mode=='wrong_parent':stored['parents']=['sim_wrong_fixture_folder']
        self.objects[fid]=(stored,payload)
        if mode=='lost_after':raise LostAck('create acknowledgment lost')
        if mode in ('conflict','wrong_bytes','wrong_parent'):raise Conflict('409')
    def read(self,fid):
        self.calls.append(('read',fid))
        if self.read_fault in ('missing','inaccessible','timeout'):raise Unavailable('exact ID unavailable')
        if fid not in self.objects:raise Unavailable('exact ID unavailable')
        m,b=self.objects[fid]
        return dict(m),b

def _save(path,state):
    raw=encode({'state':state,'sha256':digest(encode(state))})
    require(len(raw)<=CAP,'intent journal cap')
    _put(path,raw,replace=True)

def _load(path):
    try:raw=_read(path)
    except FileNotFoundError:return None
    o=parse(raw)
    require(isinstance(o,dict) and set(o)=={'state','sha256'} and isinstance(o['state'],dict)
            and o['sha256']==digest(encode(o['state'])),'intent checksum')
    s=o['state']
    require(set(s)=={'plan','phase','ids','next'} and hash_ok(s['plan']) and
            s['phase'] in ('RESERVING','READY','PENDING','COMPLETE') and isinstance(s['ids'],dict)
            and type(s['next']) is int,'intent shape')
    return s

def stage_remote(manifest_raw,manifest_sha,revision,trusted,read_local,provider,store,key,
                 *,account,folder,pointer_sha,base=None,fault=None):
    """Synthetic-only execution. base is prior detached wrapper + independent pins.

    A lost reservation response stops (unused allocated IDs are harmless);
    a PENDING create is read-only on every restart. No retry policy is enabled.
    """
    require(type(provider) is SyntheticProvider and type(store) is LocalStore,'synthetic fixture only')
    require(isinstance(account,str) and ACCOUNT.fullmatch(account) and valid_id(folder)
            and hash_ok(pointer_sha),'synthetic context pins')
    trip=fault or (lambda point,name:None)
    def guard():provider.guard(account,folder,pointer_sha)
    def exact(fid,name,n):
        guard();meta,raw=provider.read(fid);guard()
        require(meta==metadata(account,folder,fid,name,n),'exact metadata mismatch')
        return check_bytes(raw,name,n)
    with store.locked():
        guard()
        m=shape(manifest_raw,manifest_sha,revision,trusted)
        path=store.journal(key)
        reused={};old={};base_pin=None
        if base is not None:
            w,base_pin,old_raw,old_sha,old_revision,old_trusted=base
            require(revision>old_revision or (revision==old_revision and manifest_sha==old_sha),'base revision conflict')
            om=shape(old_raw,old_sha,old_revision,old_trusted)
            # Bind all prior IDs to the same synthetic private folder and account.
            ow=parse(w);omapping=ow.get('drive_ids',{}) if isinstance(ow,dict) else {}
            require(isinstance(omapping,dict) and set(omapping)==set(om['objects'])
                    and all(valid_id(v) for v in omapping.values()),'complete synthetic base')
            inverse={v:k for k,v in omapping.items()}
            old=verified_mapping(w,base_pin,old_raw,old_sha,old_revision,old_trusted,
                                 lambda fid,n:exact(fid,inverse[fid],n))
            reused={f:fid for f,fid in old.items() if f in m['objects']}
        inverse={fid:f for f,fid in reused.items()}
        plan=prepare(manifest_raw,manifest_sha,revision,trusted,read_local,reused,
                     lambda fid,n:exact(fid,inverse[fid],n))
        missing=[e['object'] for e in plan['missing']]
        fingerprint=digest(encode(['bf-synthetic-remote-intent-v1',account,folder,pointer_sha,
                                   manifest_sha,revision,trusted,base_pin,plan]))
        s=_load(path)
        if s is None:
            s={'plan':fingerprint,'phase':'RESERVING','ids':{},'next':0}
            _save(path,s);trip('before_reserve',None)
            guard();ids=provider.reserve(len(missing)) if missing else [];guard()
            trip('after_reserve',None)
            require(isinstance(ids,list) and len(ids)==len(missing) and all(valid_id(x) for x in ids)
                    and len(set(ids))==len(ids) and not set(ids)&set(old.values())
                    and folder not in ids,'allocated ID set')
            s=dict(s,phase='READY',ids=dict(zip(missing,ids)))
            _save(path,s);trip('after_reservation_checkpoint',None)
        require(s['plan']==fingerprint,'intent plan/context mismatch')
        require(s['phase']!='RESERVING','reservation outcome unresolved; no automatic allocation')
        ids=s['ids'];n=s['next']
        require(set(ids)==set(missing) and all(valid_id(v) for v in ids.values())
                and len(set(ids.values()))==len(ids) and not set(ids.values())&set(old.values())
                and folder not in ids.values(),'reserved ID mapping')
        require(0<=n<=len(missing) and (s['phase']!='PENDING' or n<len(missing))
                and (s['phase']!='COMPLETE' or n==len(missing)),'intent progress')
        for name in missing[:n]:exact(ids[name],name,m['objects'][name])
        resumed=s['phase']=='PENDING';created=recovered=0
        if resumed:
            name=missing[n]
            exact(ids[name],name,m['objects'][name])
            n+=1;recovered+=1;s=dict(s,next=n,phase='READY');_save(path,s)
        while n<len(missing):
            name=missing[n];fid=ids[name];size=m['objects'][name]
            raw=check_bytes(read_local(name,size),name,size)
            guard();s=dict(s,next=n,phase='PENDING');_save(path,s)
            trip('after_intent',name);guard()
            try:provider.create(metadata(account,folder,fid,name,size),raw);created+=1
            except Conflict:pass # same-ID readback only
            trip('after_create',name)
            exact(fid,name,size);trip('after_readback',name)
            n+=1;s=dict(s,next=n,phase='READY');_save(path,s);trip('after_checkpoint',name)
        mapping=dict(reused,**ids);inverse={fid:f for f,fid in mapping.items()}
        trip('before_finish',None)
        wrapper=finish(manifest_raw,manifest_sha,revision,trusted,mapping,
                       lambda fid,n:exact(fid,inverse[fid],n))
        guard();_save(path,dict(s,phase='COMPLETE'))
        return wrapper,dict(schema='bf-synthetic-remote-receipt-v1',scope='SYNTHETIC_ONLY',
                            plan_sha256=fingerprint,wrapper_sha256=digest(wrapper),
                            objects=len(mapping),reused=len(reused),created_this_run=created,
                            recovered_pending=recovered,freshness_verified=False,write_authorized=False)

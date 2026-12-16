"""Offline incremental JSON shadow-sync candidate; POSIX local fixtures only.

No Drive client, account access, pointer update, deletion of stored objects, or
live/freshness authority. Reuse the grouped-v3 verifier and detached wrapper.
A local immutable create can be recovered by exact bytes under an exclusive
lock; this is NOT permission to retry ambiguous remote POST requests.
"""
import fcntl
import os
import re
import stat
import tempfile
from pathlib import Path
from contextlib import contextmanager
from grouped_verify import shape, parse, CAP, FILE
from shadow_stage import prepare, finish, verified_mapping, check_bytes
from staged import encode, digest, require, Refused

def local_id(name):
    require(isinstance(name,str) and FILE.fullmatch(name), 'object address')
    return 'offline_' + name[:-5]

def _read(path, cap=CAP):
    fd=os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
    with os.fdopen(fd,'rb') as stream:
        require(stat.S_ISREG(os.fstat(stream.fileno()).st_mode), 'regular file required')
        raw=stream.read(cap+1)
    require(len(raw)<=cap,'local byte bound')
    return raw

def _fsync_dir(path):
    fd=os.open(path,os.O_RDONLY | os.O_DIRECTORY)
    try: os.fsync(fd)
    finally: os.close(fd)

def _put(path, raw, replace=False):
    """Atomic durable publication on a trusted local fixture filesystem."""
    fd,tmp=tempfile.mkstemp(prefix='.shadow-',dir=path.parent)
    try:
        with os.fdopen(fd,'wb') as stream:
            stream.write(raw);stream.flush();os.fsync(stream.fileno())
        if replace: os.replace(tmp,path)
        else: os.link(tmp,path)  # never overwrite an immutable object
        _fsync_dir(path.parent)
    finally:
        if os.path.exists(tmp):os.unlink(tmp)

class LocalStore:
    """Synthetic local namespace. Never accepts external provider IDs."""
    def __init__(self,root):
        self.root=Path(root).resolve(strict=True)
        require(self.root.is_dir(),'fixture directory')
        self.objects=self.root/'objects'
        self.journals=self.root/'journals'
        for path in (self.objects,self.journals):
            path.mkdir(mode=0o700,exist_ok=True)
            require(path.is_dir() and not path.is_symlink(),'fixture subdirectory')
        _fsync_dir(self.root)
    @contextmanager
    def locked(self):
        fd=os.open(self.root/'lock',os.O_CREAT|os.O_RDWR|os.O_NOFOLLOW|os.O_NONBLOCK,0o600)
        try:
            require(stat.S_ISREG(os.fstat(fd).st_mode),'fixture lock')
            try:fcntl.flock(fd,fcntl.LOCK_EX|fcntl.LOCK_NB)
            except BlockingIOError as e:raise Refused('local writer already active') from e
            yield
        finally:os.close(fd)
    def read(self, fid,n):
        require(isinstance(fid,str) and re.fullmatch(r'offline_[0-9a-f]{64}',fid),'local ID only')
        name=fid[8:]+'.json'
        try:raw=_read(self.objects/name)
        except FileNotFoundError:raise Refused('local object unavailable')
        return check_bytes(raw,name,n)
    def ensure(self,name,raw):
        check_bytes(raw,name,len(raw))
        require(0<len(raw)<=CAP and FILE.fullmatch(name),'object bounds')
        path=self.objects/name
        try:
            old=_read(path)
        except FileNotFoundError:
            _put(path,raw)
            return True
        require(old==raw,'immutable object conflict')
        # An interrupted link may not yet have had its directory entry synced.
        fd=os.open(path,os.O_RDONLY|os.O_NOFOLLOW|os.O_NONBLOCK)
        try:os.fsync(fd)
        finally:os.close(fd)
        _fsync_dir(self.objects)
        return False
    def journal(self,key):
        require(isinstance(key,str) and re.fullmatch(r'[a-zA-Z0-9_-]{1,64}',key),'journal key')
        return self.journals/(key+'.json')

def _load(path):
    try:raw=_read(path,4096)
    except FileNotFoundError:return None
    outer=parse(raw)
    require(isinstance(outer,dict) and set(outer)=={'state','sha256'},'journal shape')
    state=outer['state']
    require(isinstance(state,dict) and set(state)=={'plan','next','pending'} and outer['sha256']==digest(encode(state)),'journal checksum')
    return state

def _save(path,state):
    raw=encode({'state':state,'sha256':digest(encode(state))})
    require(len(raw)<=4096,'journal bound')
    _put(path,raw,replace=True)

def stage(manifest_raw, manifest_sha, revision, trusted, read_local, store, key,
          base=None, fault=None):
    """Return a detached wrapper and local execution receipt.

    base = (prior wrapper bytes, independently pinned wrapper SHA,
            prior manifest bytes, prior manifest SHA, revision, trusted table hashes).
    Caller pins source and prior evidence independently; this does not prove a
    complete live capture. Only the concrete local store is supported.
    fault(point, object) is an optional synthetic failure-injection hook.
    """
    require(type(store) is LocalStore,'offline local fixture store only')
    trip=fault or (lambda point,name:None)
    with store.locked():
        path=store.journal(key)
        m=shape(manifest_raw,manifest_sha,revision,trusted)
        reused={};base_pin=None
        if base is not None:
            w,base_pin,old_raw,old_sha,old_revision,old_trusted=base
            require(revision>old_revision or (revision==old_revision and manifest_sha==old_sha),'base revision conflict')
            old=verified_mapping(w,base_pin,old_raw,old_sha,old_revision,old_trusted,store.read)
            require(set(old)==set(shape(old_raw,old_sha,old_revision,old_trusted)['objects']),'complete prior mapping required')
            require(all(fid==local_id(f) for f,fid in old.items()),'local base IDs')
            reused={f:fid for f,fid in old.items() if f in m['objects']}
        p=prepare(manifest_raw,manifest_sha,revision,trusted,read_local,reused,store.read)
        missing=[entry['object'] for entry in p['missing']]
        fp=digest(encode(['bf-offline-shadow-sync-v1',manifest_sha,revision,trusted,base_pin,p]))
        state=_load(path)
        if state is None:
            state={'plan':fp,'next':0,'pending':False}
            _save(path,state)
        require(state['plan']==fp and type(state['next']) is int and 0<=state['next']<=len(missing)
                and type(state['pending']) is bool and not(state['pending'] and state['next']==len(missing)),'journal plan/progress')
        start=state['next'];recovered_pending=state['pending']
        for name in missing[:start]:
            store.read(local_id(name),m['objects'][name])
        created=existing=0
        for i in range(start,len(missing)):
            name=missing[i]
            raw=check_bytes(read_local(name,m['objects'][name]),name,m['objects'][name])
            _save(path,{'plan':fp,'next':i,'pending':True})
            trip('after_intent',name)
            if store.ensure(name,raw):created+=1
            else:existing+=1
            trip('after_create',name)
            store.read(local_id(name),m['objects'][name])
            trip('after_readback',name)
            _save(path,{'plan':fp,'next':i+1,'pending':False})
            trip('after_checkpoint',name)
        mapping=dict(reused)
        mapping.update((name,local_id(name)) for name in missing)
        trip('before_finish',None)
        wrapper=finish(manifest_raw,manifest_sha,revision,trusted,mapping,store.read)
        return wrapper,{'schema':'bf-offline-shadow-sync-receipt-v1','scope':'OFFLINE_LOCAL_ONLY',
                        'plan_sha256':fp,'wrapper_sha256':digest(wrapper),'revision':revision,
                        'reused':len(reused),'planned_new':len(missing),'created_this_run':created,
                        'existing_this_run':existing,'resumed_verified':start,'resumed_pending':recovered_pending,
                        'objects':len(mapping),'freshness_verified':False,'write_authorized':False}

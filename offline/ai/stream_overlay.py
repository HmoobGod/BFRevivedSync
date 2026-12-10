"""Offline flattened immutable detail references. No Google writer or migration.

Physical JSONL files stand in for immutable grids. Per-group direct references
avoid recursive restoration. Only metadata and one bounded group stay resident.
External receipt and stable context are mandatory; never infer native ownership.
"""
import hashlib
import json
import re
from array import array
from pathlib import Path
from staged import require, encode, digest, hash_ok, string_ok, BOOK_CELLS, EXPORT_BYTES, EXPORT_CELLS
from detail_overlay import HEADER

MAX_GROUPS = 20000
MAX_GROUP_ROWS = 1024
MAX_GROUP_BYTES = 2 * 1024 * 1024
MAX_SOURCES = 64
INDEX_HEADER = ['copy_id','source','start','count','sha256']

class RowHash:
    def __init__(self):
        self.h=hashlib.sha256(b'['); self.n=0; self.size=2
    def add(self,b):
        self.size+=len(b)+bool(self.n)
        require(self.size<=EXPORT_BYTES and (self.n+1)*6<=EXPORT_CELLS,'logical table cap')
        if self.n: self.h.update(b',')
        self.h.update(b); self.n+=1
    def finish(self):
        h=self.h.copy();h.update(b']');return h.hexdigest()

def literal(b):
    require(b.endswith(b'\n') and len(b)<=MAX_GROUP_BYTES,'row bytes')
    r=json.loads(b)
    require(isinstance(r,list) and len(r)==6 and all(string_ok(v) for v in r) and encode(r)+b'\n'==b,'literal row')
    return r

def bounded_lines(f):
    while True:
        b=f.readline(MAX_GROUP_BYTES+1)
        if not b:break
        yield b

def grouped(lines, h):
    """Yield a bounded contiguous group, with exact original row bytes."""
    seen=set(); prev=None; part=[]; size=0; start=0
    for b in lines:
        r=literal(b); k=r[0]; h.add(b[:-1])
        if h.n==1: require(r==HEADER,'header');k='HEADER'
        else: require(re.fullmatch('[1-9][0-9]{0,31}',k),'copy identity')
        if k!=prev:
            if part: yield prev,start,part
            require(k not in seen and len(seen)<MAX_GROUPS+1,'duplicate/group limit')
            seen.add(k);prev=k;part=[];size=0;start=h.n-1
        size+=len(b);require(len(part)<MAX_GROUP_ROWS and size<=MAX_GROUP_BYTES,'group cap');part.append(b)
    require(h.n>0,'empty detail')
    if part:yield prev,start,part

def span_hash(part):
    return digest(b'['+b','.join(b[:-1] for b in part)+b']')

def physical(path, expected):
    """Full physical literal digest and compact row-offset index."""
    h=RowHash(); offsets=array('Q'); pos=0
    with open(path,'rb') as f:
        for b in bounded_lines(f):
            literal(b);offsets.append(pos);pos+=len(b);h.add(b[:-1])
    require(h.n==expected['rows'] and h.finish()==expected['sha256'],'physical source changed')
    offsets.append(pos);return offsets

def context(pointer, source, revision):
    require(hash_ok(pointer) and hash_ok(source) and type(revision)is int and revision>0,'context')
    return [pointer,source,revision]

def base_state(path, sha, allocated, *, pointer, source, revision):
    require(type(allocated)is int and 0<=allocated<=BOOK_CELLS,'allocated')
    h=RowHash(); refs=[]
    with open(path,'rb') as f:
        for k,start,part in grouped(bounded_lines(f),h):refs.append([k,'base',start,len(part),span_hash(part)])
    require(h.finish()==sha and h.n*6<=allocated,'base digest or allocation')
    return dict(schema='bf-flat-details-offline-v1',context=context(pointer,source,revision),allocated=allocated,
                target_sha256=sha,rows=h.n,sources={'base':dict(rows=h.n,sha256=sha)},refs=refs)

def receipt(state):return digest(encode(state))

class VerifiedSources:
    def __init__(self,state,paths):
        sources=state['sources'];require(0<len(sources)<=MAX_SOURCES and set(sources)==set(paths),'source coverage')
        require(all(isinstance(v,dict) and type(v.get('rows')) is int and v['rows']>0 for v in sources.values()),'source row counts')
        require(sum(v['rows']*6 for v in sources.values())<=state['allocated'],'physical allocation cap')
        self.paths=paths;self.offsets={}
        for k,v in sources.items():
            require(re.fullmatch('[A-Za-z0-9_-]{1,32}',k) and type(v['rows'])is int and v['rows']>0 and hash_ok(v['sha256']),'source descriptor')
            self.offsets[k]=physical(paths[k],v)
    def read(self,ref):
        k,src,start,n,sha=ref
        require(src in self.offsets and type(start)is int and type(n)is int and 0<n<=MAX_GROUP_ROWS and 0<=start<start+n<len(self.offsets[src]) and hash_ok(sha),'reference bounds')
        a=self.offsets[src];size=a[start+n]-a[start];require(size<=MAX_GROUP_BYTES,'span bytes')
        with open(self.paths[src],'rb') as f:f.seek(a[start]); raw=f.read(size)
        part=raw.splitlines(keepends=True) # canonical JSON escapes embedded newlines
        require(len(part)==n and span_hash(part)==sha,'span changed')
        for b in part:literal(b)
        return part

def verify(state, paths, expected, *, pointer, source, revision, output=None):
    require(receipt(state)==expected and state['schema']=='bf-flat-details-offline-v1','state receipt')
    require(state['context']==context(pointer,source,revision),'context changed')
    require(type(state['allocated'])is int and 0<=state['allocated']<=BOOK_CELLS,'capacity')
    refs=state['refs'];require(0<len(refs)<=MAX_GROUPS+1,'refs')
    vs=VerifiedSources(state,paths);h=RowHash();seen=set(); used={}
    for i,ref in enumerate(refs):
        k,src,start,n,sha=ref
        require(k not in seen and (k=='HEADER' if i==0 else re.fullmatch('[1-9][0-9]{0,31}',k)),'logical group')
        seen.add(k);part=vs.read(ref)
        require((n==1 and literal(part[0])==HEADER) if i==0 else all(literal(b)[0]==k for b in part),'group identity')
        used.setdefault(src,[]).append((start,start+n))
        for b in part:
            h.add(b[:-1]);
            if output is not None:output.write(b)
    for intervals in used.values():
        intervals.sort();require(all(a[1]<=b[0] for a,b in zip(intervals,intervals[1:])),'overlapping physical ranges')
    require(h.n==state['rows'] and h.finish()==state['target_sha256'],'logical digest')
    return vs

SCHEMA='bf-compact-details-offline-v1'
MAX_SPAN_ROWS=4096


def compact_refs(refs):
    """Digest the ordered group descriptors within each physical span."""
    result=[]; part=[]; n=0
    def flush():
        if part: result.append([part[0][1],part[0][2],sum(r[3] for r in part),digest(encode(part))])
    for r in refs:
        if part and (part[-1][1]!=r[1] or part[-1][2]+part[-1][3]!=r[2] or n+r[3]>MAX_SPAN_ROWS):
            flush();part=[];n=0
        part.append(r);n+=r[3]
    flush()
    return result


def pack(flat):
    return dict(schema=SCHEMA,context=flat['context'],allocated=flat['allocated'],
                target_sha256=flat['target_sha256'],rows=flat['rows'],sources=flat['sources'],spans=compact_refs(flat['refs']))



def next_state(old, paths, old_receipt, target, target_sha, patch_path, patch_id, *, old_context, new_context, other_cells=0, _compact=False, _compact_prior=None):
    """Stage one new local patch, with capacity including all previous allocations.
    A complete result is not a published pointer. No overwrite or cleanup of old files.
    """
    require(re.fullmatch('[A-Za-z0-9_-]{1,32}',patch_id) and patch_id not in paths and len(paths)<MAX_SOURCES,'patch ID')
    require(type(other_cells)is int and other_cells>=0,'other cells')
    require(new_context[2]>old_context[2],'revision must advance')
    context(*new_context)
    vs=verify(old,paths,old_receipt,pointer=old_context[0],source=old_context[1],revision=old_context[2])
    require(type(_compact)is bool and (_compact_prior is None or _compact and _compact_prior==pack(old)),'compact prior receipt')
    metrics={}
    lookup={r[0]:r for r in old['refs']}; refs=[]; h=RowHash(); ph=RowHash(); reused=0
    import os
    fd=os.open(patch_path,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600)
    try:
        with os.fdopen(fd,'wb') as out,open(target,'rb') as f:
            for k,_,part in grouped(bounded_lines(f),h):
                prior=lookup.get(k); sha=span_hash(part)
                if prior and prior[3]==len(part) and prior[4]==sha and vs.read(prior)==part:
                    refs.append(prior.copy());reused+=1
                else:
                    refs.append([k,patch_id,ph.n,len(part),sha])
                    for b in part:ph.add(b[:-1]);out.write(b)
            require(h.finish()==target_sha,'target receipt')
            # No zero-row grid: omit unused patch entirely. Index and descriptor overhead charged.
            sources=dict(old['sources'])
            if ph.n:sources[patch_id]=dict(rows=ph.n,sha256=ph.finish())
            added=ph.n*6+(len(refs)+1)*5+(len(sources)+1)*4+1+other_cells
            if _compact:
                spans=compact_refs(refs)
                index_reused=_compact_prior is not None and spans==_compact_prior['spans']
                sources_reused=_compact_prior is not None and sources==_compact_prior['sources']
                index_cells=0 if index_reused else (len(spans)+1)*4
                descriptor_cells=0 if sources_reused else (len(sources)+1)*4
                metrics.update(spans=len(spans),index_cells=index_cells,descriptor_cells=descriptor_cells,index_reused=index_reused,sources_reused=sources_reused)
                added=ph.n*6+index_cells+descriptor_cells+1+other_cells
            require(old['allocated']+added<=BOOK_CELLS,'capacity')
            out.flush();os.fsync(out.fileno())
        if not ph.n:os.unlink(patch_path)
        state=dict(schema=old['schema'],context=list(new_context),allocated=old['allocated']+added,
                   target_sha256=target_sha,rows=h.n,sources=sources,refs=refs)
        new_paths=dict(paths)
        if ph.n:new_paths[patch_id]=patch_path
        verify(state,new_paths,receipt(state),pointer=new_context[0],source=new_context[1],revision=new_context[2])
        metrics.update(added_cells=added,patch_rows=ph.n,reused_groups=reused-1 if refs[0]==old['refs'][0] else reused,index_rows=len(refs)+1,source_count=len(sources))
        return state,new_paths,metrics
    except Exception:
        if Path(patch_path).exists():os.unlink(patch_path)
        raise


def arm_intent(path, old_receipt, state, *, expected):
    """Durable local review receipt, not a Sheets transaction or write journal."""
    import os
    require(hash_ok(old_receipt) and receipt(state)==expected,'intent receipt')
    payload=encode(dict(schema='bf-overlay-intent-v1',old_receipt=old_receipt,new_receipt=expected,context=state['context']))
    fd=os.open(path,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600)
    with os.fdopen(fd,'wb') as f:f.write(payload);f.flush();os.fsync(f.fileno())
    # fsync directory entry as well on supported local POSIX filesystems.
    fd=os.open(str(Path(path).parent),os.O_RDONLY)
    try:os.fsync(fd)
    finally:os.close(fd)
    return digest(payload)


def review_intent(path, intent_sha, state, paths, *, old_receipt, pointer, source, revision):
    """Full local readback after restart; no authority to replay a remote POST."""
    with open(path,'rb') as f:payload=f.read(4097)
    require(len(payload)<=4096 and digest(payload)==intent_sha,'intent bytes')
    expected=dict(schema='bf-overlay-intent-v1',old_receipt=old_receipt,new_receipt=receipt(state),context=context(pointer,source,revision))
    require(payload==encode(expected),'intent context changed')
    verify(state,paths,expected['new_receipt'],pointer=pointer,source=source,revision=revision)
    return 'EXACT_LOCAL_STAGE_REVIEW_ONLY'

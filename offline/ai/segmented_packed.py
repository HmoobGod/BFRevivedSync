"""Synthetic immutable segmented packed publication, using the existing RAW
journal. No native adapter or deletion. Each ordered segment is independently
literal-verified; the assembled v4 logical bundle is then verified unchanged.
"""
import hashlib,re
from staged import (Grid, Plan, require, encode, digest, hash_ok, string_ok,
                    split, publish, BOOK_CELLS, NAMES, EXPORT_CELLS, EXPORT_BYTES)
from compact_reader import grid_map,pointer_json,entry
from packed_details import pack,physical_digest
from packed_publication import VERSION, LIVE_VERSION, DETAIL, verify_packed
from reader import verify_bundle

SCHEMA='bf-ai-stage-v5-segmented-offline'
LIVE_SCHEMA='bf-ai-stage-v5-segmented'
SCOPE='OFFLINE_SYNTHETIC_ONLY'
PACKED='Packed Unit details'
PHYSICAL=(NAMES-{DETAIL})|{PACKED}
MAX_SEGMENTS=96
MAX_SEGMENT_ROWS=512
ANCHOR=256


def segments(rows):
    """Deterministic, ordered, bounded segments. Anchors use literal first-cell
    identity, not mutable values. Insertion/deletion can shift a hard-cap cut
    until the next anchor; reuse is opportunistic, never assumed.
    """
    require(isinstance(rows,list) and rows and isinstance(rows[0],list) and rows[0], 'segment input')
    width=len(rows[0]);require(width<=128 and len(rows)*width<=EXPORT_CELLS,'segment table shape')
    start=0;last=None
    for i,row in enumerate(rows):
        require(isinstance(row,list) and len(row)==width and all(string_ok(v) for v in row),'segment literal shape')
        key=row[0]
        if i>start and (i-start>=MAX_SEGMENT_ROWS or (key!=last and int.from_bytes(hashlib.sha256(key.encode()).digest()[:4],'big')%ANCHOR==0)):
            yield rows[start:i];start=i
        last=key
    yield rows[start:]


def _metadata(grids):
    m=grid_map(grids)
    require(all(type(g.id)is int and 0<=g.id<2**31 and type(g.rows)is int and g.rows>0 and type(g.cols)is int and g.cols>0 for g in m.values()),'segment grid shape')
    require(sum(g.rows*g.cols for g in m.values())<=BOOK_CELLS,'segmented workbook capacity')
    require(sum(g.owner=='pointer' and g.rows==g.cols==1 for g in m.values())==1,'segment pointer grid')
    return m


def _assemble(pointer, grids, physical, *, synthetic=True):
    p=pointer_json(pointer);m=_metadata(grids)
    require(string_ok(pointer) and isinstance(p,dict) and p.get('schema')==(SCHEMA if synthetic else LIVE_SCHEMA) and p.get('proof_scope')==(SCOPE if synthetic else 'FOREGROUND_CONFIRMED_LEDGER') and encode(p).decode()==pointer,'segmented pointer scope or canonical encoding')
    require(set(p)=={'schema','generation','proof_scope','source_revision','source_sha256','membership_sha256','roster_sha256','tables','segments'},'segmented pointer fields')
    require(isinstance(p['segments'],dict) and set(p['segments'])==PHYSICAL,'segment coverage')
    require(isinstance(p['tables'],list) and len(p['tables'])==8 and all(isinstance(t,dict) and isinstance(t.get('name'),str) for t in p['tables']) and {t['name'] for t in p['tables']}==NAMES,'segmented logical coverage')
    seen=set();out={};total_cells=total_bytes=0
    for name in sorted(PHYSICAL):
        refs=p['segments'][name];require(isinstance(refs,list) and refs,'empty segment list');rows=[];width=None
        for r in refs:
            require(isinstance(r,dict) and set(r)=={'sheetId','owner','rows','cols','sha256'},'segment descriptor')
            sid=r['sheetId'];n=r['rows'];w=r['cols'];owner=r['owner']
            require(type(sid)is int and sid not in seen and type(n)is int and 0<n<=MAX_SEGMENT_ROWS and type(w)is int and 0<w<=128 and hash_ok(r['sha256']) and isinstance(owner,str) and re.fullmatch('stage:[A-Za-z0-9_-]{1,64}',owner),'segment identity or shape')
            require(m.get(sid)==Grid(sid,n,w,owner),'segment ownership or shape')
            require(width is None or width==w,'segment width changed');width=w
            seen.add(sid);require(len(seen)<=MAX_SEGMENTS,'segment count cap')
            data=physical.get(sid)
            require(isinstance(data,list) and len(data)==n and all(isinstance(row,list) and len(row)==w and all(string_ok(v) for v in row) for row in data),'segment literal coverage')
            raw=encode(data);total_cells+=n*w;total_bytes+=len(raw)
            require(total_cells<=EXPORT_CELLS and total_bytes<=EXPORT_BYTES,'segment export budget')
            require(digest(raw)==r['sha256'],'segment digest mismatch')
            rows.extend([list(row) for row in data])
        require([len(s) for s in segments(rows)]==[r['rows'] for r in refs],'noncanonical segment boundaries')
        out[name]=rows
    # Translate only the verified ordered logical view, not a native allocation.
    # Use unused virtual IDs and the same v4 exact consumer for all eight tables.
    used=set(m);virtual=[]
    def vref(rows):
        sid=next(i for i in range(len(used)+1) if i not in used);used.add(sid)
        g=Grid(sid,len(rows),len(rows[0]),'stage:'+p['generation']);virtual.append(g);return entry(g,rows)
    legacy={k:v for k,v in p.items() if k!='segments'};legacy['schema']=VERSION if synthetic else LIVE_VERSION
    tables=[]
    for t in p['tables']:
        name=t['name']
        require(set(t)=={'name','rows','cols','sha256'} and type(t['rows'])is int and type(t['cols'])is int and hash_ok(t['sha256']),'segmented logical descriptor')
        if name==DETAIL:tables.append(dict(t,storage='packed'));continue
        r=vref(out[name]);require(all(t[k]==r[k] for k in ('rows','cols','sha256')),'segmented logical digest');tables.append(dict(name=name,**r))
    legacy['tables']=tables;legacy['packed_details']=vref(out[PACKED]);v=encode(legacy).decode()
    inv=verify_packed(v,v,tuple(g for g in m.values() if g.owner=='pointer')+tuple(virtual),{k:v for k,v in out.items() if k!=PACKED},out[PACKED],synthetic=synthetic)
    return inv,out,p


def verify_segmented(before,after,grids,physical,*,synthetic=True):
    require(before==after,'segmented observation moved')
    return _assemble(before,grids,physical,synthetic=synthetic)[0]


def plan_segmented(before,after,grids,physical,target,*,generation,source,revision,synthetic=False):
    require(synthetic and before==after,'segmented synthetic planning only')
    p=pointer_json(before);m=_metadata(grids)
    require(isinstance(generation,str) and re.fullmatch('[A-Za-z0-9_-]{1,64}',generation) and generation!=p['generation'] and hash_ok(source) and type(revision)is int and p['source_revision']<revision<2**63-10000,'segmented source context')
    require(all(g.owner!='stage:'+generation for g in m.values()),'generation already allocated')
    candidates={}
    if p['schema']==SCHEMA:
        _assemble(before,grids,physical)
        candidates=p['segments']
    elif p['schema'] in ('bf-ai-stage-v2',VERSION):
        old={t['name']:physical[t['sheetId']] for t in p['tables'] if 'sheetId' in t}
        if p['schema']==VERSION:verify_packed(before,after,grids,old,physical[p['packed_details']['sheetId']],synthetic=True)
        else:verify_bundle(before,after,grids,old,synthetic=True)
        for t in p['tables']:
            if t['name']!=DETAIL and 'sheetId' in t:candidates[t['name']]=[{k:v for k,v in t.items() if k!='name'}]
        if p['schema']==VERSION:candidates[PACKED]=[p['packed_details']]
    else:require(False,'unsupported prior schema')
    require(set(target)==NAMES,'target eight table coverage')
    packed,count,sha=pack(target[DETAIL]);data={k:v for k,v in target.items() if k!=DETAIL};data[PACKED]=packed
    occupied=sum(g.rows*g.cols for g in m.values());added=0;sid=max(m);used=set();fresh=[];staged=[];refs={};reused=0;next_physical={}
    for name in sorted(PHYSICAL):
        refs[name]=[]
        index={}
        for r in candidates.get(name,[]):index.setdefault((r['rows'],r['cols'],r['sha256']),[]).append(r)
        for part in segments(data[name]):
            n,w=len(part),len(part[0]);h=digest(encode(part));r=None
            for old in index.get((n,w,h),[]):
                if old['sheetId'] not in used and physical[old['sheetId']]==part:r=old.copy();reused+=n*w;break
            if r is None:
                require(sid<2**31-1,'sheet ID exhausted');sid+=1;g=Grid(sid,n,w,'stage:'+generation)
                added+=n*w;require(occupied+added<=BOOK_CELLS,'segmented workbook capacity')
                fresh.append(g);staged.append((g,part));r=entry(g,part)
            used.add(r['sheetId']);require(len(used)<=MAX_SEGMENTS,'segment count cap');refs[name].append(r);next_physical[r['sheetId']]=part
    meta=dict(target['Metadata'][1:]);new=dict(schema=SCHEMA,generation=generation,proof_scope=SCOPE,source_revision=revision,source_sha256=source,membership_sha256=meta.get('membership_sha256'),roster_sha256=meta.get('roster_sha256'),tables=[dict(name=k,rows=len(v),cols=len(v[0]),sha256=sha if k==DETAIL else digest(encode(v))) for k,v in sorted(target.items())],segments=refs)
    text=encode(new).decode();require(string_ok(text),'segmented pointer length');layout=tuple(sorted(tuple(m.values())+tuple(fresh)))
    verify_segmented(text,text,layout,next_physical)
    chunks=tuple(c for g,rows in staged for c in split(g.id,tuple(map(tuple,rows))));pid=next(g.id for g in m.values() if g.owner=='pointer');pointer=next(split(pid,((text,),)))
    fp=digest(encode([SCHEMA,before,text,[[g.id,g.rows,g.cols,g.owner] for g in layout],[digest(c.body) for c in chunks],digest(pointer.body)]))
    return Plan(generation,source,revision,layout,before,chunks,pointer,fp),dict(allocated=occupied,added=added,remaining=BOOK_CELLS-occupied-added,reused_cells=reused,segments=len(used),new_segments=len(fresh),pointer_chars=len(text))


def publish_segmented(plan,backend,journal):
    """Existing exclusive synthetic journal; verify all reused and new grids
    before and after the pointer write, not merely the written ranges."""
    require(getattr(backend,'synthetic_only',False) is True,'segmented synthetic backend required')
    new=plan.pointer.rows[0][0];p=pointer_json(new);old=pointer_json(plan.old_pointer)
    require(p['schema']==SCHEMA and old['source_revision']<plan.revision==p['source_revision'] and p['source_sha256']==plan.source,'segmented publication context')
    class Guard:
        def inspect(self):return backend.inspect()
        def read(self,c):return backend.read(c)
        def check(self,rev,ptr):
            require(backend.inspect()==(rev,plan.source,plan.grids) and backend.read(plan.pointer)==((ptr,),),'segmented observation moved')
            grids,physical=backend.segmented_observation(new)
            require(tuple(sorted(grids))==plan.grids,'segmented layout moved')
            verify_segmented(new,new,grids,physical)
            require(backend.inspect()==(rev,plan.source,plan.grids) and backend.read(plan.pointer)==((ptr,),),'segmented observation moved')
        def write(self,c):
            if c==plan.pointer:self.check(plan.revision+len(plan.chunks),plan.old_pointer)
            backend.write(c)
    guard=Guard();result=publish(plan,guard,journal);guard.check(result['revision'],new);return result

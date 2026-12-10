"""Synthetic changed-data v3 planning. No remote allocation or production writes.
Caller supplies an already confirmed target source and complete seven direct tables.
New physical IDs are fresh; all previous grids remain allocated and untouched.
"""
import re
from staged import Grid,Plan,BOOK_CELLS,NAMES,encode,digest,hash_ok,string_ok,require,split,EXPORT_BYTES,EXPORT_CELLS
from compact_reader import VERSION,INDEX,DESCRIPTORS,entry,grid_map,pointer_json,compact_state,verify_versioned,publish_migration
from compact_overlay import advance
from stream_overlay import receipt,literal,bounded_lines


def plan_changed(before,after,grids,tables,index,descriptors,paths,target_tables,target_path,target_sha,patch_path,*,generation,source,revision,synthetic=False):
    require(synthetic,'changed compact synthetic only')
    p=pointer_json(before)
    require(p.get('schema')==VERSION and p.get('proof_scope')=='OFFLINE_SYNTHETIC_ONLY','prior compact pointer')
    require(re.fullmatch('[A-Za-z0-9_-]{1,64}',generation) and generation!=p['generation'] and hash_ok(source) and hash_ok(target_sha) and type(revision)is int and p['source_revision']<revision<2**63-10000,'changed source context')
    verify_versioned(before,after,grids,tables,synthetic=True,index=index,descriptors=descriptors,paths=paths)
    m,_,old,logical=compact_state(p,grids,tables,index,descriptors,paths)
    require(set(target_tables)==NAMES-{'Unit details'},'target direct coverage')
    owner='stage:'+generation
    require(all(g.owner!=owner for g in m.values()),'generation already allocated')
    sid=max(m)+1; fresh=[]; staged=[]
    def add(rows):
        nonlocal sid
        require(sid<2**31,'sheet ID exhausted')
        g=Grid(sid,len(rows),len(rows[0]),owner);sid+=1;fresh.append(g);staged.append((g,rows));return entry(g,rows)
    old_tables={t['name']:t for t in logical}
    direct=[]; cells=size=0
    for name,rows in sorted(target_tables.items()):
        require(isinstance(rows,list) and rows and isinstance(rows[0],list) and 0<len(rows[0])<=128,'target shape')
        width=len(rows[0]);cells+=len(rows)*width
        require(cells<=EXPORT_CELLS and all(isinstance(r,list) and len(r)==width and all(string_ok(v) for v in r) for r in rows),'target literal')
        payload=encode(rows);size+=len(payload);require(size<=EXPORT_BYTES,'target bytes')
        prev=old_tables[name]
        ref=prev.copy() if rows==tables[name] else dict(name=name,**add(rows))
        direct.append(ref)
    other=sum(g.rows*g.cols for g in fresh)
    parent=digest(before.encode());alias='p'+str(revision)
    new,new_paths,metrics=advance(old,paths,p['overlay']['state_sha256'],target_path,target_sha,patch_path,alias,old_context=old['context'],new_context=[parent,source,revision],other_cells=other)
    # Retain original physical descriptors, including any no-longer-used sources.
    ds=[r.copy() for r in descriptors]
    if metrics['patch_rows']:
        rows=[]
        with open(patch_path,'rb') as f:
            for b in bounded_lines(f):rows.append(literal(b))
        require(len(rows)==metrics['patch_rows'],'patch shape')
        ref=add(rows);require(ref['sha256']==new['sources'][alias]['sha256'],'patch digest')
        ds.append([alias,str(ref['sheetId']),ref['owner'],ref['sha256']])
    ix=[INDEX.copy()]+[[s,str(a),str(n),h] for s,a,n,h in new['spans']]
    ix_ref=p['overlay']['index'] if ix==index else add(ix)
    ds_ref=p['overlay']['descriptors'] if ds==descriptors else add(ds)
    require(new['allocated']==old['allocated']+sum(g.rows*g.cols for g in fresh)+1<=BOOK_CELLS,'physical allocation parity')
    meta=dict(target_tables['Metadata'][1:])
    newp=dict(schema=VERSION,generation=generation,proof_scope='OFFLINE_SYNTHETIC_ONLY',source_revision=revision,source_sha256=source,membership_sha256=meta.get('membership_sha256'),roster_sha256=meta.get('roster_sha256'),tables=direct+[dict(name='Unit details',rows=new['rows'],cols=6,sha256=target_sha,storage='compact')],overlay=dict(parent_pointer_sha256=parent,state_sha256=receipt(new),allocated=new['allocated'],index=ix_ref,descriptors=ds_ref))
    text=encode(newp).decode();require(string_ok(text),'pointer length')
    all_grids=tuple(sorted(tuple(m.values())+tuple(fresh)))
    verify_versioned(text,text,all_grids,target_tables,synthetic=True,index=ix,descriptors=ds,paths=new_paths)
    chunks=tuple(c for g,rows in staged for c in split(g.id,tuple(map(tuple,rows))))
    pid=next(g.id for g in m.values() if g.owner=='pointer');pointer=next(split(pid,((text,),)))
    fp=digest(encode([VERSION,before,text,[[g.id,g.rows,g.cols,g.owner] for g in all_grids],[digest(c.body) for c in chunks],digest(pointer.body)]))
    return Plan(generation,source,revision,all_grids,before,chunks,pointer,fp),metrics


def publish_changed(plan,backend,journal):
    """Same guarded pointer-last protocol as migration; no live transport."""
    old,new=pointer_json(plan.old_pointer),pointer_json(plan.pointer.rows[0][0])
    require(old.get('schema')==new.get('schema')==VERSION and new['source_revision']==plan.revision and new['source_revision']>old['source_revision'] and new['source_sha256']==plan.source and new['overlay']['parent_pointer_sha256']==digest(plan.old_pointer.encode()),'changed plan context')
    return publish_migration(plan,backend,journal)

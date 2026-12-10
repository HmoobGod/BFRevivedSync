"""Experimental eight-table reader and same-data v2 migration, synthetic ONLY.
The compact pointer cannot be consumed by legacy readers. Nothing here accesses
Google Sheets. Observations (including ownership) are supplied by the caller.
"""
import json,re
from staged import Grid,Plan,BOOK_CELLS,NAMES,encode,digest,hash_ok,string_ok,require,split,publish
from reader import verify_bundle,_verify_bundle,_unique
from stream_overlay import base_state,receipt,verify,literal,RowHash,HEADER
from compact_overlay import SCHEMA,pack,unpack

VERSION='bf-ai-stage-v3-offline'
INDEX=['source','start','count','sha256']
DESCRIPTORS=['source','sheet_id','owner','sha256']

def pointer_json(p):
    require(string_ok(p) and p,'pointer shape')
    return json.loads(p,object_pairs_hook=_unique)

def grid_map(grids):
    grids=tuple(grids)
    require(all(isinstance(g,Grid) and type(g.id)is int and g.id>=0 and type(g.rows)is int and g.rows>0 and type(g.cols)is int and 0<g.cols<=128 for g in grids),'grid shape')
    m={g.id:g for g in grids}
    require(len(m)==len(grids) and sum(g.owner=='pointer' and g.rows==g.cols==1 for g in grids)==1,'grid identity')
    require(sum(g.rows*g.cols for g in grids)<=BOOK_CELLS,'physical capacity')
    return m

def entry(g,rows):
    return dict(sheetId=g.id,owner=g.owner,rows=g.rows,cols=g.cols,sha256=digest(encode(rows)))

def owned(g):
    return isinstance(g,Grid) and isinstance(g.owner,str) and re.fullmatch('stage:[A-Za-z0-9_-]{1,64}',g.owner)

def check_table(t,rows,grids,header):
    g=grids.get(t.get('sheetId'))
    require(owned(g) and g==Grid(t.get('sheetId'),t.get('rows'),t.get('cols'),t.get('owner')) and g.cols==len(header),'compact grid identity')
    require(isinstance(rows,list) and len(rows)==g.rows and all(isinstance(r,list) and len(r)==g.cols and all(string_ok(v) for v in r) for r in rows) and rows[0]==header and digest(encode(rows))==t.get('sha256'),'compact grid literal digest')
    return g.id

def uint(s):
    require(isinstance(s,str) and re.fullmatch('0|[1-9][0-9]{0,11}',s),'canonical integer')
    return int(s)

class DetailSink:
    """Count canonical bytes without retaining reconstructed row objects."""
    def __init__(self): self.hash=RowHash()
    def write(self,b): self.hash.add(b[:-1])

class DetailLookup:
    def __init__(self, flat, verified):
        self.refs={r[0]:tuple(r) for r in flat['refs'][1:]}
        self.verified=verified
    def __call__(self, copy_id):
        ref=self.refs.get(copy_id)
        if ref is None: return []
        return [dict(zip(HEADER,literal(b))) for b in self.verified.read(ref)]

def compact_state(p,grids,tables,index,descriptors,paths):
    """Parse physical identity and bounded compact descriptors; not content proof."""
    gmap=grid_map(grids);overlay=p['overlay'];logical=p['tables']
    require(isinstance(logical,list) and len(logical)==8 and {t['name'] for t in logical}==NAMES and set(tables)==NAMES-{'Unit details'},'logical table coverage')
    details=next(t for t in logical if t['name']=='Unit details')
    require(set(details)=={'name','rows','cols','sha256','storage'} and details['storage']=='compact' and details['cols']==6 and hash_ok(details['sha256']),'logical details descriptor')
    i=check_table(overlay['index'],index,gmap,INDEX);d=check_table(overlay['descriptors'],descriptors,gmap,DESCRIPTORS)
    direct={t['sheetId'] for t in logical if t is not details};require(len(direct)==7 and i!=d and not direct.intersection({i,d}),'grid alias')
    sources={};physical_ids=set()
    for alias,sid,owner,sha in descriptors[1:]:
        sid=uint(sid);g=gmap.get(sid)
        require(re.fullmatch('[A-Za-z0-9_-]{1,32}',alias) and alias not in sources and sid not in physical_ids and sid not in direct|{i,d} and owned(g) and g.cols==6 and g.owner==owner and hash_ok(sha),'source descriptor ownership or alias')
        physical_ids.add(sid);sources[alias]=dict(rows=g.rows,sha256=sha)
    require(isinstance(paths,dict) and set(paths)==set(sources),'source paths')
    spans=[[s,uint(a),uint(n),h] for s,a,n,h in index[1:]]
    allocated=overlay['allocated'];require(type(allocated)is int and sum(g.rows*g.cols for g in gmap.values())<=allocated<=BOOK_CELLS,'allocation receipt')
    c=[overlay['parent_pointer_sha256'],p['source_sha256'],p['source_revision']]
    state=dict(schema=SCHEMA,context=c,allocated=allocated,target_sha256=details['sha256'],rows=details['rows'],sources=sources,spans=spans)
    return gmap,details,state,logical

def verify_versioned(before,after,grids,tables,*,synthetic=False,index=None,descriptors=None,paths=None):
    """Legacy path is unchanged; v3 authenticates observed physical metadata and
    all logical tables. Detail verification streams, and lookups recheck spans.
    Never interprets a synthetic proof as live native ownership or game freshness.
    """
    require(before==after,'pointer changed');p=pointer_json(before)
    if p.get('schema') in ('bf-ai-stage-v1','bf-ai-stage-v2'):
        require(index is None and descriptors is None and paths is None,'unexpected compact data')
        return verify_bundle(before,after,grids,tables,synthetic=synthetic)
    require(p.get('schema')==VERSION and synthetic and p.get('proof_scope')=='OFFLINE_SYNTHETIC_ONLY','experimental schema requires synthetic scope')
    gmap,details,state,logical=compact_state(p,grids,tables,index,descriptors,paths)
    overlay=p['overlay'];c=state['context']
    flat=unpack(state,paths,overlay['state_sha256'],pointer=c[0],source=c[1],revision=c[2]);sink=DetailSink()
    verified=verify(flat,paths,receipt(flat),pointer=c[0],source=c[1],revision=c[2],output=sink)
    # This private, virtual descriptor is ONLY a logical shape passed to the
    # unchanged synthetic validator. All physical sources were checked above.
    virtual=max(gmap)+1;v=Grid(virtual,details['rows'],6,'stage:'+p['generation'])
    lp={k:v for k,v in p.items() if k!='overlay'};lp['schema']='bf-ai-stage-v2'
    lp['tables']=[dict(name='Unit details',sheetId=virtual,owner=v.owner,rows=v.rows,cols=6,sha256=details['sha256']) if t is details else t for t in logical]
    text=encode(lp).decode();return _verify_bundle(text,text,tuple(gmap.values())+(v,),tables,synthetic=True,detail_proof=(sink.hash.n,6,HEADER,sink.hash.size,sink.hash.finish()),detail_lookup=DetailLookup(flat,verified))

def migrate_v2(before,after,grids,tables,detail_path,*,generation,index_id,descriptor_id,synthetic=False):
    """Prepare an explicit same-source migration; no writes or implicit upgrade."""
    require(synthetic,'migration is synthetic only');p=pointer_json(before);require(p.get('schema')=='bf-ai-stage-v2' and re.fullmatch('[A-Za-z0-9_-]{1,64}',generation) and generation!=p['generation'],'migration version or generation')
    verify_bundle(before,after,grids,tables,synthetic=True);m=grid_map(grids)
    require(type(index_id)is int and type(descriptor_id)is int and min(index_id,descriptor_id)>=0 and index_id!=descriptor_id and index_id not in m and descriptor_id not in m,'new grid identity')
    detail=next(t for t in p['tables'] if t['name']=='Unit details');parent=digest(before.encode())
    state=pack(base_state(detail_path,detail['sha256'],sum(g.rows*g.cols for g in m.values()),pointer=parent,source=p['source_sha256'],revision=p['source_revision']))
    index=[INDEX.copy()]+[[s,str(a),str(n),h] for s,a,n,h in state['spans']]
    descriptors=[DESCRIPTORS.copy(),['base',str(detail['sheetId']),detail['owner'],detail['sha256']]]
    gi=Grid(index_id,len(index),4,'stage:'+generation);gd=Grid(descriptor_id,len(descriptors),4,'stage:'+generation)
    state['allocated']+=gi.rows*gi.cols+gd.rows*gd.cols+1;require(state['allocated']<=BOOK_CELLS,'migration capacity')
    p['schema']=VERSION;p['generation']=generation;p['tables']=[dict(name='Unit details',rows=detail['rows'],cols=6,sha256=detail['sha256'],storage='compact') if t is detail else t for t in p['tables']]
    p['overlay']=dict(parent_pointer_sha256=parent,state_sha256=receipt(state),allocated=state['allocated'],index=entry(gi,index),descriptors=entry(gd,descriptors));new=encode(p).decode();require(string_ok(new),'pointer length')
    new_grids=tuple(sorted(tuple(m.values())+(gi,gd)));direct={k:v for k,v in tables.items() if k!='Unit details'};paths={'base':detail_path}
    verify_versioned(new,new,new_grids,direct,synthetic=True,index=index,descriptors=descriptors,paths=paths)
    chunks=tuple(split(gi.id,tuple(map(tuple,index))))+tuple(split(gd.id,tuple(map(tuple,descriptors))))
    pid=next(g.id for g in m.values() if g.owner=='pointer');pointer=next(split(pid,((new,),)))
    fp=digest(encode([VERSION,before,new,[list((g.id,g.rows,g.cols,g.owner)) for g in new_grids],[digest(c.body) for c in chunks],digest(pointer.body)]))
    return Plan(generation,p['source_sha256'],p['source_revision'],new_grids,before,chunks,pointer,fp),state

def publish_migration(plan,backend,journal):
    """Synthetic backend only. Reuse the durable publisher and require complete
    observed v3 proof immediately before pointer write and on final readback.
    Backend.compact_observation must read all seven tables, physical source paths,
    index, descriptors and grid metadata from its simulated storage, not the plan.
    """
    require(getattr(backend,'synthetic_only',False) is True,'synthetic backend required');new=plan.pointer.rows[0][0]
    class Guard:
        def inspect(self):return backend.inspect()
        def read(self,c):return backend.read(c)
        def check(self,rev,expected_pointer):
            require(backend.inspect()==(rev,plan.source,plan.grids),'migration context moved')
            require(backend.read(plan.pointer)==((expected_pointer,),),'migration pointer moved')
            grids,tables,index,descriptors,paths=backend.compact_observation(new)
            verify_versioned(new,new,grids,tables,synthetic=True,index=index,descriptors=descriptors,paths=paths)
            require(backend.inspect()==(rev,plan.source,plan.grids) and backend.read(plan.pointer)==((expected_pointer,),),'migration observation moved')
        def write(self,c):
            if c==plan.pointer:self.check(plan.revision+len(plan.chunks),plan.old_pointer)
            backend.write(c)
    guard=Guard();result=publish(plan,guard,journal);guard.check(result['revision'],new);return result

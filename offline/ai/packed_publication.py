"""One-step synthetic packed migration from verified legacy v2, or packed v4.
Only new inactive grids are allocated. Existing pointer changes last. No live
adapter, no deletes, no change to existing Android production entry points.
"""
import json,re
from staged import Grid,Plan,encode,digest,require,split,BOOK_CELLS,NAMES,hash_ok,string_ok,publish
from compact_reader import grid_map,pointer_json,entry
from reader import verify_bundle,_verify_bundle
from packed_details import pack,unpack,physical_digest
from stream_overlay import RowHash,HEADER
VERSION='bf-ai-stage-v4-packed-offline'
LIVE_VERSION='bf-ai-stage-v4-packed'
DETAIL='Unit details'

def verify_packed(before,after,grids,tables,packed,*,synthetic=False):
    # A live-schema consumer is read-only: the writer below continues to require
    # an explicitly synthetic scope. Neither scope establishes game freshness.
    require(before==after,'packed stable observation required')
    try:
        p=pointer_json(before)
    except (ValueError, TypeError, RecursionError) as exc:
        from staged import Refused
        raise Refused('malformed packed pointer') from exc
    schema,scope=(VERSION,'OFFLINE_SYNTHETIC_ONLY') if synthetic else (LIVE_VERSION,'FOREGROUND_CONFIRMED_LEDGER')
    require(isinstance(p,dict) and p.get('schema')==schema and p.get('proof_scope')==scope,'packed schema or proof scope')
    try:
        canonical=encode(p).decode()
    except (ValueError, TypeError, RecursionError) as exc:
        from staged import Refused
        raise Refused('malformed packed pointer') from exc
    require(canonical==before,'packed canonical pointer')
    require(set(p)=={'schema','generation','proof_scope','source_revision','source_sha256','membership_sha256','roster_sha256','tables','packed_details'},'packed pointer fields')
    require(isinstance(p['generation'],str) and re.fullmatch('[A-Za-z0-9_-]{1,64}',p['generation']),'packed generation')
    require(isinstance(p['tables'],list) and len(p['tables'])==8 and all(isinstance(t,dict) and isinstance(t.get('name'),str) for t in p['tables']) and {t['name'] for t in p['tables']}==NAMES,'packed table coverage')
    m=grid_map(grids);ref=p['packed_details'];detail=next(t for t in p['tables'] if t['name']==DETAIL)
    require(set(detail)=={'name','rows','cols','sha256','storage'} and detail['storage']=='packed' and type(detail['rows']) is int and 0<detail['rows']<=2_000_000//6 and type(detail['cols']) is int and detail['cols']==6 and hash_ok(detail['sha256']),'packed logical descriptor')
    direct=[t for t in p['tables'] if t is not detail]
    require(all(set(t)=={'name','sheetId','owner','rows','cols','sha256'} and type(t['sheetId']) is int for t in direct),'packed direct descriptor')
    require(isinstance(ref,dict) and set(ref)=={'sheetId','owner','rows','cols','sha256'} and type(ref['sheetId']) is int and 0<=ref['sheetId']<2**31 and type(ref['rows']) is int and ref['rows']>0 and type(ref['cols']) is int and ref['cols']==3 and hash_ok(ref['sha256']) and isinstance(ref['owner'],str) and re.fullmatch('stage:[A-Za-z0-9_-]{1,64}',ref['owner']),'packed physical descriptor')
    g=Grid(ref['sheetId'],ref['rows'],3,ref['owner']);require(m.get(g.id)==g and g.id not in {t['sheetId'] for t in direct},'packed grid ownership or alias')
    require(isinstance(packed,list) and len(packed)==g.rows and physical_digest(packed)==ref['sha256'],'packed physical digest')
    h=RowHash()
    unpack(packed,detail['rows'],detail['sha256'],lambda row:h.add(encode(row)))
    groups={}
    for key,_,payload in packed[1:]:groups.setdefault(key,[]).append(payload)
    # Freeze exact verified strings; a later caller edit to the input rows must
    # never change an admitted inventory's detail lookup.
    groups={key:tuple(parts) for key,parts in groups.items() if key!='HEADER'}
    def lookup(key):
        parts=groups.get(key)
        return [] if parts is None else [dict(zip(HEADER,row)) for row in json.loads(''.join(parts))]
    # Private logical-only bridge; this descriptor is not a Sheets allocation.
    # Use an unused ID even if a real grid has the maximum native ID.
    virtual_id=next(i for i in range(len(m)+1) if i not in m)
    virtual=Grid(virtual_id,detail['rows'],6,'stage:'+p['generation'])
    legacy={k:v for k,v in p.items() if k!='packed_details'};legacy['schema']='bf-ai-stage-v2'
    legacy['tables']=[dict(name=DETAIL,sheetId=virtual.id,rows=virtual.rows,cols=6,owner=virtual.owner,sha256=detail['sha256']) if t is detail else t for t in p['tables']]
    return _verify_bundle(encode(legacy).decode(),encode(legacy).decode(),tuple(m.values())+(virtual,),tables,synthetic=synthetic,detail_proof=(h.n,6,HEADER,h.size,h.finish()),detail_lookup=lookup)

def plan_packed(before,after,grids,old_tables,target,*,generation,source,revision,synthetic=False,old_packed=None,archives=(),observe=None,read_grid=None):
    require(synthetic and before==after,'packed synthetic planning only')
    p=pointer_json(before);m=grid_map(grids)
    require(re.fullmatch('[A-Za-z0-9_-]{1,64}',generation) and generation!=p['generation'] and hash_ok(source) and type(revision)is int and p['source_revision']<revision<2**63-10000,'packed source context')
    require(all(g.owner!='stage:'+generation for g in m.values()),'generation already allocated')
    if p['schema']=='bf-ai-stage-v2':
        require(old_packed is None,'unexpected prior packed data');verify_bundle(before,after,grids,old_tables,synthetic=True)
    else:verify_packed(before,after,grids,old_tables,old_packed,synthetic=True)
    # Optional synthetic reuse of historical immutable grids: independently
    # verify the archived bundle AND current literal contents under a stable
    # observation. The normal writer rechecks every candidate before commit.
    candidates=[]
    if archives:
        from packed_retention import review
        require(callable(observe) and callable(read_grid),'archived reuse requires exact observation')
        def checked_observe():
            o=observe()
            require(o.pointer==before and o.revision==revision and grid_map(o.grids)==m,'archived reuse observation mismatch')
            return o
        candidates=review(checked_observe,read_grid,old_tables,packed=old_packed,archives=archives,synthetic=True)['matches']
    require(set(target)==NAMES,'target eight table coverage')
    packed,count,sha=pack(target[DETAIL]);sid=max(m)+1;fresh=[];staged=[]
    def add(rows):
        nonlocal sid
        require(sid<2**31,'sheet ID exhausted');g=Grid(sid,len(rows),len(rows[0]),'stage:'+generation);sid+=1;fresh.append(g);staged.append((g,rows));return entry(g,rows)
    prior={t['name']:t for t in p['tables']};direct={k:v for k,v in target.items() if k!=DETAIL}
    used=set();reused_cells=0
    def historical_or_add(name,rows):
        nonlocal reused_cells
        if candidates:
            sha=physical_digest(rows) if name=='Packed Unit details' else digest(encode(rows))
            for c in candidates:
                if c['name']==name and c['sheetId'] not in used and c['rows']==len(rows) and c['cols']==len(rows[0]) and c['sha256']==sha:
                    used.add(c['sheetId']);reused_cells+=c['rows']*c['cols']
                    return {k:c[k] for k in ('sheetId','owner','rows','cols','sha256')}
        return add(rows)
    refs=[prior[k].copy() if rows==old_tables[k] else dict(name=k,**historical_or_add(k,rows)) for k,rows in sorted(direct.items())]
    ref=p['packed_details'].copy() if old_packed is not None and packed==old_packed else historical_or_add('Packed Unit details',packed)
    occupied=sum(g.rows*g.cols for g in m.values());added=sum(g.rows*g.cols for g in fresh)
    require(occupied+added<=BOOK_CELLS,'packed workbook capacity')
    meta=dict(direct['Metadata'][1:]);new=dict(schema=VERSION,generation=generation,proof_scope='OFFLINE_SYNTHETIC_ONLY',source_revision=revision,source_sha256=source,membership_sha256=meta.get('membership_sha256'),roster_sha256=meta.get('roster_sha256'),tables=refs+[dict(name=DETAIL,rows=count,cols=6,sha256=sha,storage='packed')],packed_details=ref)
    text=encode(new).decode();require(string_ok(text),'pointer length');layout=tuple(sorted(tuple(m.values())+tuple(fresh)))
    verify_packed(text,text,layout,direct,packed,synthetic=True)
    chunks=tuple(c for g,rows in staged for c in split(g.id,tuple(map(tuple,rows))));pid=next(g.id for g in m.values() if g.owner=='pointer');pointer=next(split(pid,((text,),)))
    fp=digest(encode([VERSION,before,text,[[g.id,g.rows,g.cols,g.owner] for g in layout],[digest(c.body) for c in chunks],digest(pointer.body)]))
    stats=dict(allocated=occupied,added=added,remaining=BOOK_CELLS-occupied-added,detail_cells=len(packed)*3,logical_detail_cells=count*6)
    if archives:stats.update(historical_reused_grids=len(used),historical_reused_cells=reused_cells)
    return Plan(generation,source,revision,layout,before,chunks,pointer,fp),stats

def publish_packed(plan,backend,journal):
    """Use existing guarded pointer-last journal; verify actual simulated grids
    before pointer commit and again after readback. No real Sheets allocator.
    """
    require(getattr(backend,'synthetic_only',False) is True,'packed synthetic backend required')
    new=plan.pointer.rows[0][0];p=pointer_json(new);old=pointer_json(plan.old_pointer)
    require(p['schema']==VERSION and old['source_revision']<plan.revision==p['source_revision'] and p['source_sha256']==plan.source,'packed publication context')
    class Guard:
        def inspect(self):return backend.inspect()
        def read(self,c):return backend.read(c)
        def check(self,rev,ptr):
            require(backend.inspect()==(rev,plan.source,plan.grids) and backend.read(plan.pointer)==((ptr,),),'packed observation moved')
            grids,tables,packed=backend.packed_observation(new)
            verify_packed(new,new,grids,tables,packed,synthetic=True)
            require(backend.inspect()==(rev,plan.source,plan.grids) and backend.read(plan.pointer)==((ptr,),),'packed observation moved')
        def write(self,c):
            if c==plan.pointer:self.check(plan.revision+len(plan.chunks),plan.old_pointer)
            backend.write(c)
    guard=Guard();result=publish(plan,guard,journal);guard.check(result['revision'],new);return result

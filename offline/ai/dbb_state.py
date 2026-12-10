"""Read-only DBB evidence normalization and sheet refresh planning.

Pinned server f9d0b5a324ecb517e257d8d0c39413840caa851b:
Dbb.hpp (2e3ceac7...), mst/dbb.kdl (4497b719...), net/user.kdl
(8cc906c2...). Input is already decoded, independently authenticated evidence;
this module never makes requests and does not establish My Summoner exposure.
"""
import json
import re
from pathlib import Path
from reader import _unique
from roster_proof import report_roster, ID
from staged import require, digest, encode, hash_ok, string_ok

ELEMENTS = ('fire','water','earth','thunder','light','dark')
GOLEMS = {str(87002600 + e*100000 + t):(ELEMENTS[e-1], t)
          for e in range(1,7) for t in range(1,4)}
HEADER = ['Unit A','Unit A ID','Owned A','Unit B','Unit B ID','Owned B','Ownership','DBB name','Unlock evidence','Bond rank','Bonded copy IDs','Golem needs','Catalog record ID','Snapshot generation','Evidence / notes']


def identifier(x):
    require(isinstance(x,str) and ID.fullmatch(x),'DBB identifier')
    return x


def rank(x):
    require(type(x) is int and 1<=x<=6,'DBB rank')
    return x


def normalize(owned, info, levels, masters):
    """Decoded server-shaped records, NOT a live capture or negative proof.

    owned: copy ID -> exact species ID, already proven current; master records
    map real master IDs to exact species. Accept reciprocal or older one-way
    edges; reject conflicting edges, duplicate rows, ambiguous rank attribution.
    A present empty partner row is open/unbonded under pinned fillDbb semantics.
    Missing rows remain unknown. Rank attaches only via real master ID.
    """
    require(isinstance(owned,dict) and len(owned)<=5000,'owned bound')
    for a,b in owned.items(): identifier(a); identifier(b)
    for rows,cap in ((info,5000),(levels,5000),(masters,5000)):
        require(isinstance(rows,list) and len(rows)<=cap,'DBB list bound')
    by_pair={}; by_id={}
    for row in masters:
        mid=identifier(row['id']); a=identifier(row['unit_id_1']); b=identifier(row['unit_id_2']); pair=frozenset((a,b))
        require(len(pair)==2 and pair not in by_pair and mid not in by_id,'ambiguous master')
        by_pair[pair]=mid; by_id[mid]=pair
    explicit={}; edges={}
    for row in info:
        a=identifier(row['user_unit_id']); b=row['bonded_user_unit_id']
        require(a in owned and a not in explicit,'duplicate or unknown copy')
        require(b=='' or identifier(b) in owned and a!=b,'invalid partner')
        explicit[a]=b
        if b:
            require(edges.get(a,b)==b and edges.get(b,a)==a,'conflicting partners')
            edges[a]=b; edges[b]=a
    require(all(b or a not in edges for a,b in explicit.items()),'open/bond conflict')
    actual={}
    for a,b in edges.items():
        mid=by_pair.get(frozenset((owned[a],owned[b])))
        if mid: actual.setdefault(mid,set()).add(tuple(sorted((a,b))))
    ranks={}
    for row in levels:
        mid=identifier(row['dbb_id']); species=identifier(row['main_unit_id']); r=rank(row['bond_level'])
        require(mid not in ranks and mid in by_id and species in by_id[mid],'rank master mismatch')
        ranks[mid]=r
    return {a:dict(slot='OPEN' if a in explicit or a in edges else 'UNKNOWN',
                   bond='BONDED' if a in edges else 'UNBONDED' if a in explicit else 'UNKNOWN',
                   partner=edges.get(a),master_id=(mid:=by_pair.get(frozenset((species,owned[edges[a]]))) if a in edges else None),
                   rank=ranks.get(mid) if mid and len(actual[mid])==1 else None)
            for a,species in owned.items()}


def parse_recipes(rows):
    """Validate decoded master rows; no inferred recipe costs."""
    require(isinstance(rows,list) and len(rows)<=105,'recipe bound')
    result={}; ids=set()
    for row in rows:
        rid=identifier(row['id']); pair=row['element_pair']; r=rank(row['lv'])
        require(isinstance(pair,str) and re.fullmatch('[1-6]{2}',pair) and pair[0]<=pair[1] and r>=2,'recipe key')
        require(rid not in ids and (pair,r) not in result,'duplicate recipe'); ids.add(rid)
        kinds=row['material_type'].split(':'); materials=row['material_id'].split(':'); counts=row['material_count'].split(':')
        require(0<len(kinds)==len(materials)==len(counts)<=32,'recipe alignment')
        require(all(k in ('UNIT','ITEM','ELE_SHARD') for k in kinds),'recipe kind')
        require(all(type(row[k]) is int and 0<=row[k]<=2**31-1 for k in ('zel','karma')),'recipe currencies')
        result[pair,r]=dict(materials=[(k,identifier(m),int(identifier(n))) for k,m,n in zip(kinds,materials,counts)],zel=row['zel'],karma=row['karma'])
    return result


def readiness(before, after, roster, metadata, builds, *, synthetic=False):
    """Exact three-table digest proof, then candidate prerequisite screening.
    Fields are last recorded, not an assertion the slot is locked or unlocked.
    Golem quantities are owned unit copies, not spendable stock.
    """
    report=report_roster(before,after,roster,metadata,synthetic=synthetic)
    p=json.loads(before,object_pairs_hook=_unique); ref=next(t for t in p['tables'] if t['name']=='Unit builds')
    require(len(builds)==ref['rows']<=5001 and all(len(r)==ref['cols'] and all(string_ok(v) for v in r) for r in builds),'build shape')
    require(hash_ok(ref['sha256']) and digest(encode(builds))==ref['sha256'],'build digest')
    h=builds[0]; require(len(h)==len(set(h)) and all(k in h for k in ('copy_id','unit_id','rarity','level','max_level','sbb_level','element')),'build columns')
    idx={r[0]:r[1] for r in roster[1:]}; records={}
    for row in builds[1:]:
        d=dict(zip(h,row)); a=d['copy_id']; require(a not in records and idx.get(a)==d['unit_id'] and a in idx,'build roster mismatch'); records[a]=d
    require(set(idx)==set(records),'build membership')
    covered={a for pair in report['pairs'] for a in pair['unit_ids']}
    candidates=[]; stock={g:0 for g in GOLEMS}
    for copy,d in records.items():
        species=d['unit_id'];
        if species in stock: stock[species]+=1
        if species not in covered: continue
        vals=[d[k] for k in ('rarity','level','max_level','sbb_level')]
        if any(not re.fullmatch('[0-9]{1,6}',v) for v in vals): state='UNKNOWN'
        else:
            rare,lv,maxlv,sbb=map(int,vals)
            state='UNKNOWN' if not maxlv or lv>maxlv or sbb>10 else 'MEETS_RECORDED_PREREQUISITES' if rare>=8 and lv==maxlv and sbb>=10 else 'RECORDED_PREREQUISITES_NOT_MET'
        candidates.append(dict(copy_id=copy,unit_id=species,element=d['element'],prerequisites=state,unlock='UNKNOWN'))
    return dict(generation=p['generation'],proof='THREE_LITERAL_TABLE_DIGESTS_ONLY',game_freshness_verified=False,candidates=candidates,golem_owned_counts=stock)


def refresh_plan(before, after, roster, metadata, existing, *, synthetic=False):
    """Generate exact sparse ownership-only cell edits for existing DBB rows.
    No writes, no evidence-column overwrites, no reliance on row order.
    Re-read pointer and existing target cells before applying; no atomic CAS.
    """
    report=report_roster(before,after,roster,metadata,synthetic=synthetic)
    require(len(existing)==141 and existing[0]==HEADER,'DBB sheet schema')
    by_pair={frozenset(x['unit_ids']):x for x in report['pairs']}; seen=set(); edits=[]
    catalog={r.split('\t')[0]:r.split('\t')[1:] for r in Path(__file__).with_name('dbb_bulk.tsv').read_text(encoding='utf-8').splitlines()}
    require(len(catalog)==140,'catalog coverage')
    for i,row in enumerate(existing[1:],2):
        require(len(row)==15,'DBB row shape'); a,b=row[1],row[4]; key=frozenset((a,b)); x=by_pair.get(key)
        require(x is not None and key not in seen and catalog.get(row[12])==[a,b,row[7]],'DBB identity conflict'); seen.add(key)
        counts=dict(zip(x['unit_ids'],map(len,x['copy_ids'])))
        updates={2:counts[a],5:counts[b],6:{'BOTH_OWNED':'Both owned','ONE_OWNED':'One owned','NEITHER_OWNED':'Neither owned'}[x['ownership']],13:report['generation']}
        for col,value in updates.items():
            if row[col]!=value: edits.append(dict(row=i,column=col+1,old=row[col],new=value))
    return edits

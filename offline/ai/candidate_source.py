"""Read-only bridge from verified eight-table publication to grouped candidate.
No capture completeness claim: a pinned complete projection is not live game
data. No tracker writes, manual-grid edits, game access or activation.
"""
import re
from staged import NAMES, encode, digest, require, hash_ok
from reader import verify_bundle
from grouped_encoder import build, validate_tables
from grouped_verify import parse, KEYS

RETAIN=NAMES-{'Current roster','Unit builds'}

def table_pins(tables):
    validate_tables(tables)
    return {n:digest(encode(rows)) for n,rows in tables.items()}

def keys(name,rows):
    ix=[rows[0].index(k) for k in KEYS[name]]
    return {tuple(row[i] for i in ix):row for row in rows[1:]}

def candidate(before,after,grids,tables,*,pointer_sha,account_scope,revision,
              synthetic=False,packed=None,segmented=None,previous=None):
    """Caller must obtain independent pointer/account/revision pins and exact
    observed grid metadata. Tables contain all eight logical tables, even when
    physical packing was used. Optional previous=(receipt bytes, pinned receipt
    SHA, prior logical tables), not an unverified membership list.
    """
    require(isinstance(before,str) and before==after and hash_ok(pointer_sha) and digest(before.encode('utf-8'))==pointer_sha,'independent stable pointer pin')
    require(isinstance(account_scope,str) and re.fullmatch(r'bulk-[0-9a-f]{64}',account_scope),'account scope pin')
    require(type(revision) is int and revision>0 and type(synthetic) is bool,'revision/scope')
    trusted=table_pins(tables)
    p=parse(before.encode('utf-8'))
    require(isinstance(p,dict) and p.get('source_revision')==revision,'source revision pin')
    refs=p.get('tables')
    require(isinstance(refs,list) and len(refs)==8 and all(isinstance(r,dict) and isinstance(r.get('name'),str) for r in refs),'logical descriptors')
    require({r['name']:r.get('sha256') for r in refs}==trusted,'pinned logical content')
    for r in refs:
        rows=tables[r['name']]
        require(r.get('rows')==len(rows) and r.get('cols')==len(rows[0]),'logical extent')
    require(packed is None or segmented is None,'ambiguous physical format')
    if segmented is not None:
        inv=verify_bundle(before,after,grids,None,synthetic=synthetic,segmented=segmented)
    elif packed is not None:
        inv=verify_bundle(before,after,grids,{n:rows for n,rows in tables.items() if n!='Unit details'},synthetic=synthetic,packed=packed)
    else:inv=verify_bundle(before,after,grids,tables,synthetic=synthetic)
    require(inv.source_revision==revision,'verified revision')
    meta=dict(tables['Metadata'][1:])
    require(meta.get('account_scope')==account_scope,'observed account scope')
    old_ids=set()
    current={k[0] for k in keys('Current roster',tables['Current roster'])}
    base_sha=None
    if previous is not None:
        old_raw,base_sha,old_tables=previous
        require(hash_ok(base_sha) and isinstance(old_raw,bytes) and digest(old_raw)==base_sha,'prior receipt pin')
        old=parse(old_raw)
        require(isinstance(old,dict) and old.get('schema')=='bf-offline-candidate-v1' and old.get('account_scope')==account_scope
                and old.get('proof_scope')==inv.proof_scope and old.get('write_authorized') is False and old.get('freshness_verified') is False
                and old.get('table_sha256')==table_pins(old_tables),'prior source proof')
        old_revision=old.get('revision')
        require(type(old_revision) is int and 0<old_revision<=revision and (old_revision!=revision or old.get('pointer_sha256')==pointer_sha),'prior revision conflict')
        for n in sorted(RETAIN):
            a,b=old_tables[n],tables[n]
            require(a[0]==b[0],'retained schema changed')
            ka,kb=keys(n,a),keys(n,b)
            require(set(ka)<=set(kb),'recorded row missing; preserve prior generation')
            # Never silently replace an observed field or assignment with UNKNOWN.
            if 'state' in a[0]:
                i=a[0].index('state')
                require(all(not (row[i] not in ('','UNKNOWN') and kb[k][i] in ('','UNKNOWN')) for k,row in ka.items()),'known state downgraded')
        old_ids={k[0] for k in keys('Current roster',old_tables['Current roster'])}
    raw,data=build(tables,revision,trusted)
    receipt=encode({'schema':'bf-offline-candidate-v1','scope':'VERIFIED_PROJECTION_ONLY',
        'proof_scope':inv.proof_scope,'account_scope':account_scope,'revision':revision,
        'pointer_sha256':pointer_sha,'source_sha256':inv.source_sha256,'prior_receipt_sha256':base_sha,
        'manifest_sha256':digest(raw),'table_sha256':trusted,'current_copies':len(current),
        'newly_observed_copies':len(current-old_ids) if previous is not None else None,
        'absent_from_recorded_membership':len(old_ids-current) if previous is not None else None,
        'confirmed_removals':None,'capture_completeness_verified':False,
        'freshness_verified':False,'write_authorized':False})
    return raw,data,receipt

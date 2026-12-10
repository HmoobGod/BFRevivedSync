"""Offline immutable Unit details overlay prototype. Never publish to Sheets.
Existing v2 readers cannot consume this representation; the active v2 pointer
must remain unchanged until a separately reviewed reader/writer migration.
"""
import re
from itertools import groupby
from staged import require, encode, digest, hash_ok, string_ok, BOOK_CELLS, EXPORT_CELLS, EXPORT_BYTES

HEADER = ['copy_id','field','value','state','recorded_at','source']
INDEX = ['source','start','count','sha256']


def groups(rows):
    require(isinstance(rows,list) and rows and rows[0]==HEADER and len(rows)*6<=EXPORT_CELLS,'detail shape')
    require(all(isinstance(r,list) and len(r)==6 and all(string_ok(v) for v in r) for r in rows),'literal rows')
    require(len(encode(rows))<=EXPORT_BYTES,'detail bytes')
    result={}; start=1
    for k,part in groupby(rows[1:],lambda r:r[0]):
        part=list(part)
        require(re.fullmatch('[1-9][0-9]{0,31}',k) and k not in result,'copy group identity')
        result[k]=(start,part); start+=len(part)
    return result


def plan(base, target, *, base_sha, pointer_sha, source_sha, revision, allocated, other_cells=0):
    """Use only exact contiguous groups from one immutable base, never fuzzy matching.
    Budget includes patch, index, one manifest cell and other full replacements.
    Source and pointer receipts are caller-provided; this is not live proof.
    """
    require(all(hash_ok(x) for x in (base_sha,pointer_sha,source_sha)) and type(revision) is int and revision>0,'source receipt')
    require(type(allocated) is int and type(other_cells) is int and 0<=allocated<=BOOK_CELLS and other_cells>=0,'budget')
    require(digest(encode(base))==base_sha,'base receipt')
    old,new=groups(base),groups(target)
    patch=[]; spans=[]
    def add(src,start,count):
        if spans and spans[-1][0]==src and spans[-1][1]+spans[-1][2]==start:
            spans[-1][2]+=count
        else: spans.append([src,start,count])
    add('BASE',0,1)
    reused=0
    for k,(_,rows) in new.items():
        prior=old.get(k)
        if prior is not None and prior[1]==rows:
            add('BASE',prior[0],len(rows)); reused+=1
        else:
            start=len(patch);patch.extend(rows);add('PATCH',start,len(rows))
    # Physical patch grid needs at least one row; empty patch is padded, never referenced.
    physical=patch or [['']*6]
    index=[INDEX.copy()]
    for src,start,count in spans:
        r=(base if src=='BASE' else patch)[start:start+count]
        index.append([src,str(start),str(count),digest(encode(r))])
    added=len(physical)*6+len(index)*4+1+other_cells
    require(allocated+added<=BOOK_CELLS,'overlay exceeds workbook cell budget')
    manifest=dict(schema='bf-detail-overlay-prototype-v1',base_sha256=base_sha,target_sha256=digest(encode(target)),
        pointer_sha256=pointer_sha,source_sha256=source_sha,revision=revision,rows=len(target),cols=6,
        patch_rows=len(patch),patch_sha256=digest(encode(physical)),index_sha256=digest(encode(index)),
        allocated=allocated,other_cells=other_cells,added_cells=added,reused_groups=reused,target_groups=len(new))
    return dict(manifest=manifest,index=index,patch=physical,fingerprint=digest(encode(manifest)))


def restore(base, package, *, expected_fingerprint, expected_pointer_sha, expected_source_sha, expected_revision):
    """Recheck complete literal content; compare trusted external plan receipt."""
    m=package['manifest']; index=package['index']; patch=package['patch']
    require(hash_ok(expected_fingerprint) and digest(encode(m))==expected_fingerprint==package['fingerprint'],'plan receipt')
    require(m['schema']=='bf-detail-overlay-prototype-v1' and (m['pointer_sha256'],m['source_sha256'],m['revision'])==(expected_pointer_sha,expected_source_sha,expected_revision),'source or pointer moved')
    groups(base)
    require(digest(encode(base))==m['base_sha256'],'base changed')
    require(isinstance(index,list) and index and index[0]==INDEX and len(index)*4<=EXPORT_CELLS and digest(encode(index))==m['index_sha256'],'index changed')
    require(type(m['patch_rows']) is int and m['patch_rows']>=0 and len(patch)==max(1,m['patch_rows']) and len(patch)*6<=EXPORT_CELLS and all(isinstance(r,list) and len(r)==6 and all(string_ok(v) for v in r) for r in patch) and digest(encode(patch))==m['patch_sha256'],'patch changed')
    require(m['added_cells']==len(patch)*6+len(index)*4+1+m['other_cells'] and 0<=m['allocated']<=BOOK_CELLS and m['other_cells']>=0 and m['allocated']+m['added_cells']<=BOOK_CELLS,'capacity')
    target=[]; next_patch=0; used=set()
    for row in index[1:]:
        require(isinstance(row,list) and len(row)==4 and all(string_ok(v) for v in row),'index row')
        src,start,count,sha=row
        require(src in ('BASE','PATCH') and re.fullmatch('0|[1-9][0-9]{0,8}',start) and re.fullmatch('[1-9][0-9]{0,8}',count) and hash_ok(sha),'span shape')
        start,count=int(start),int(count); data=base if src=='BASE' else patch
        require(start+count<=(len(base) if src=='BASE' else m['patch_rows']) and (len(target)+count)*6<=EXPORT_CELLS,'span bounds')
        if src=='PATCH':
            require(start==next_patch,'patch order');next_patch+=count
        else:
            positions=set(range(start,start+count));require(not used.intersection(positions),'duplicate base span');used.update(positions)
        span=data[start:start+count];require(digest(encode(span))==sha,'span changed');target.extend(span)
    require(next_patch==m['patch_rows'] and len(target)==m['rows'] and digest(encode(target))==m['target_sha256'],'reconstruction mismatch')
    groups(target)
    # Recompute the canonical plan, including cost and group boundaries.
    require(plan(base,target,base_sha=m['base_sha256'],pointer_sha=expected_pointer_sha,source_sha=expected_source_sha,revision=expected_revision,allocated=m['allocated'],other_cells=m['other_cells'])==package,'noncanonical plan')
    return target


def pending_status(expected, observed_index, observed_patch, *, pointer_matches, source_matches, ownership_matches):
    """Read-only restart classifier, not a write or journal implementation."""
    if not (pointer_matches and source_matches and ownership_matches): return 'REFUSE_CHANGED_CONTEXT'
    if observed_index==expected['index'] and observed_patch==expected['patch']: return 'EXACT_STAGED_REVIEW_ONLY'
    if observed_index is None and observed_patch is None: return 'NO_STAGED_DATA_REVIEW_ONLY'
    return 'REFUSE_PARTIAL_OR_CONFLICTING_STAGE'

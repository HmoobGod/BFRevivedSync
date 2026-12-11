"""Read-only, content-bound review of inactive v2/v4/v5 grids.

No native connector or delete path. An archive is not proof of current contents.
The observer must independently supply complete stable metadata, exact literal
rows and pending state. A supplied pointer receipt is an externally retained
receipt, not an assertion that an export proves native ownership.
"""
from dataclasses import dataclass
import hashlib
from staged import Grid, require, encode, digest, hash_ok, string_ok, EXPORT_CELLS, EXPORT_BYTES
from reader import verify_bundle
from compact_reader import grid_map, pointer_json
from packed_publication import VERSION, LIVE_VERSION, DETAIL


@dataclass(frozen=True)
class Observation:
    pointer: str
    revision: int
    grids: tuple
    pending: tuple | None


@dataclass(frozen=True)
class Archive:
    pointer: str
    receipt: str
    grids: tuple
    tables: dict
    packed: list | None = None
    segmented: dict | None = None


def refs(pointer):
    p=pointer_json(pointer)
    out={t['name']:dict(t) for t in p['tables'] if 'sheetId' in t}
    if p['schema'] in (VERSION,LIVE_VERSION):
        out['Packed Unit details']=dict(p['packed_details'])
    return out


def physical_refs(pointer):
    # Multiple segments of one logical table share the same table name;
    # identity is always the independently verified physical sheet ID.
    from segmented_packed import SCHEMA, LIVE_SCHEMA
    p=pointer_json(pointer)
    if p['schema'] in (SCHEMA,LIVE_SCHEMA):
        return [(name,dict(ref)) for name,parts in p['segments'].items() for ref in parts]
    return list(refs(pointer).items())


def exact_digest(grid, rows):
    """A bounded literal hash of an exact rectangular physical grid."""
    require(grid.rows*grid.cols<=EXPORT_CELLS,'retention physical cell cap')
    h=hashlib.sha256(b'[');n=0;size=2
    for row in rows:
        require(n<grid.rows and isinstance(row,list) and len(row)==grid.cols and all(string_ok(v) for v in row),'retention literal shape')
        b=encode(row);size+=len(b)+bool(n);require(size<=EXPORT_BYTES,'retention byte cap')
        if n:h.update(b',')
        h.update(b);n+=1
    require(n==grid.rows,'retention literal coverage');h.update(b']')
    return h.hexdigest()


def review(observe, read_grid, tables, *, packed=None, segmented=None, archives=(), synthetic=False):
    """Return exact-current-content matches, not authorization to delete or write.

    `observe()` returns independent pointer/revision/layout/pending snapshots.
    `read_grid(grid)` returns a literal row iterator from the observed workbook.
    Archived bundles are separately verified in their own proof scope. Only
    physical refs with matching identity AND current full digest are candidates.
    Unknown pending state blocks all candidates. Changed observations fail closed.
    """
    before=observe()
    require(isinstance(before,Observation) and type(before.revision) is int and before.revision>0,'retention observation')
    grids=grid_map(before.grids)
    verify_bundle(before.pointer,before.pointer,before.grids,tables,packed=packed,segmented=segmented,synthetic=synthetic)
    active={v['sheetId'] for _,v in physical_refs(before.pointer)}
    pending=before.pending
    require(pending is None or (isinstance(pending,tuple) and len(set(pending))==len(pending) and all(type(i) is int and i in grids for i in pending)),'retention pending identities')
    protected=active|{g.id for g in grids.values() if g.owner=='pointer'}|set(pending or ())
    reviewed={}
    require(len(archives)<=32,'retention archive count')
    for a in archives:
        require(isinstance(a,Archive) and string_ok(a.pointer) and hash_ok(a.receipt) and digest(a.pointer.encode('utf-8'))==a.receipt,'historical pointer receipt')
        verify_bundle(a.pointer,a.pointer,a.grids,a.tables,packed=a.packed,segmented=a.segmented,synthetic=synthetic)
        old=grid_map(a.grids)
        for name,ref in physical_refs(a.pointer):
            sid=ref['sheetId'];g=grids.get(sid)
            if pending is None or sid in protected or g is None or old.get(sid)!=g:continue
            if not g.owner.startswith('stage:'):continue
            if sid in reviewed:
                require(reviewed[sid]['sha256']==ref['sha256'] and reviewed[sid]['name']==name,'conflicting historical manifests')
                continue
            actual=exact_digest(g,read_grid(g))
            require(actual==ref['sha256'],'inactive current content differs from archive')
            reviewed[sid]=dict(name=name,sheetId=sid,owner=g.owner,rows=g.rows,cols=g.cols,sha256=actual,archive_receipt=a.receipt)
    after=observe();require(before==after,'retention observation moved')
    return dict(scope='SYNTHETIC_REVIEW_ONLY' if synthetic else 'READ_ONLY_REVIEW',pointer_sha256=digest(before.pointer.encode('utf-8')),revision=before.revision,
        pending_known=pending is not None,protected_ids=sorted(protected),matches=tuple(reviewed[i] for i in sorted(reviewed)),
        matching_cells=sum(x['rows']*x['cols'] for x in reviewed.values()),delete_authorized=False,write_authorized=False,native_ownership_independently_certified=False)

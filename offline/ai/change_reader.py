"""Read only the exact appended ledger interval of a verified publication.

The caller supplies native literal Metadata, pointer, independently observed grid
ownership/layout and workbook/revision identity (see READER.md). No API client,
write permission, current game freshness or latest-field inference. A previous
anchor must come from a trusted reviewed publication, not a guessed row number.
"""
from dataclasses import dataclass, asdict
import json
import os
from pathlib import Path
import re
import tempfile
from ledger_archive import History, MAX_ROWS, HEADER
from reader import _unique
from staged import NAMES, Grid, require, Refused, encode, digest, hash_ok, string_ok

def metadata_descriptors(p, grids, *, synthetic=False):
    """Validate all physical references, return only the ordered Metadata refs.

    This is a partial publication proof: only Metadata contents are read.
    The remaining physical and logical digests are descriptors, not readback.
    """
    from segmented_packed import SCHEMA, LIVE_SCHEMA, PHYSICAL, PACKED, MAX_SEGMENTS, MAX_SEGMENT_ROWS
    from staged import EXPORT_CELLS, BOOK_CELLS
    require(isinstance(p,dict) and p.get('proof_scope')==('OFFLINE_SYNTHETIC_ONLY' if synthetic else 'FOREGROUND_CONFIRMED_LEDGER'),'pointer scope/schema')
    require(all(hash_ok(p.get(k)) for k in ('source_sha256','membership_sha256','roster_sha256')),'pointer proof')
    refs=p.get('tables');require(isinstance(refs,list) and len(refs)==8 and all(isinstance(r,dict) for r in refs),'manifest shape')
    by_id={g.id:g for g in grids};require(len(by_id)==len(grids) and sum(g.owner=='pointer' and g.rows==g.cols==1 for g in grids)==1,'grid identity')
    require(all(type(g.id) is int and 0<=g.id<2**31 and type(g.rows) is int and g.rows>0 and type(g.cols) is int and g.cols>0 for g in grids) and sum(g.rows*g.cols for g in grids)<=BOOK_CELLS,'grid capacity')
    logical={};used=set()
    def dimensions(r):
        n,w=r.get('rows'),r.get('cols');require(type(n) is int and n>0 and type(w) is int and 0<w<=128 and hash_ok(r.get('sha256')),'manifest dimensions');return n,w
    def physical(r):
        n,w=dimensions(r);sid,owner=r.get('sheetId'),r.get('owner')
        require(type(sid) is int and sid>=0 and sid not in used and isinstance(owner,str) and re.fullmatch(r'stage:[A-Za-z0-9_-]{1,64}',owner) and by_id.get(sid)==Grid(sid,n,w,owner),'manifest grid proof')
        used.add(sid);return n,w
    segmented=p.get('schema')==(SCHEMA if synthetic else LIVE_SCHEMA)
    require(segmented or p.get('schema')=='bf-ai-stage-v2','pointer scope/schema')
    for r in refs:
        name=r.get('name');require(isinstance(name,str) and name in NAMES and name not in logical,'manifest identity');dimensions(r);logical[name]=r
        if segmented:require(set(r)=={'name','rows','cols','sha256'},'logical descriptor')
        else:physical(r)
    meta=logical['Metadata'];require(meta['rows']<=128 and meta['cols']==2,'Metadata bounds')
    if not segmented:return meta,[meta]
    require(set(p)=={'schema','generation','proof_scope','source_revision','source_sha256','membership_sha256','roster_sha256','tables','segments'},'segmented pointer fields')
    parts=p.get('segments');require(isinstance(parts,dict) and set(parts)==PHYSICAL,'segment coverage')
    cells=0
    for name in sorted(PHYSICAL):
        entries=parts[name];require(isinstance(entries,list) and 0<len(entries)<=MAX_SEGMENTS,'segment list');total=0;width=None
        for r in entries:
            require(isinstance(r,dict) and set(r)=={'sheetId','owner','rows','cols','sha256'},'segment descriptor')
            n,w=physical(r);require(n<=MAX_SEGMENT_ROWS and len(used)<=MAX_SEGMENTS and (width is None or w==width),'segment bounds')
            total+=n;width=w;cells+=n*w;require(cells<=EXPORT_CELLS,'segment cell budget')
        if name==PACKED:require(width==3 and logical['Unit details']['cols']==6,'packed dimensions')
        else:require((total,width)==(logical[name]['rows'],logical[name]['cols']),'segment aggregate shape')
    return meta,parts['Metadata']


MAX_SUFFIX = 100_000
MAX_BYTES = 16 * 1024 * 1024
PAGE_ROWS = 500

@dataclass(frozen=True)
class Anchor:
    tracker: str
    proof_scope: str
    scope: str
    ledger_id: int
    source_revision: int
    observed_revision: int
    generation: str
    pointer_sha256: str
    rows: int
    history_sha256: str
    layout_sha256: str


def _valid(a):
    return (isinstance(a, Anchor) and isinstance(a.tracker, str) and
            re.fullmatch(r'[A-Za-z0-9_-]{15,200}', a.tracker) and
            a.proof_scope in ('FOREGROUND_CONFIRMED_LEDGER','OFFLINE_SYNTHETIC_ONLY') and
            isinstance(a.scope, str) and re.fullmatch(r'bulk-[0-9a-f]{64}', a.scope) and
            type(a.ledger_id) is int and 0 <= a.ledger_id < 2**31 and
            type(a.source_revision) is int and type(a.observed_revision) is int and
            0 < a.source_revision <= a.observed_revision and
            isinstance(a.generation,str) and re.fullmatch(r'[A-Za-z0-9_-]{1,64}',a.generation) and
            type(a.rows) is int and 1 <= a.rows <= MAX_ROWS and
            all(hash_ok(h) for h in (a.pointer_sha256,a.history_sha256,a.layout_sha256)) and
            (a.rows != 1 or a.history_sha256 == '0'*64))


def observe_anchor(approved_tracker, observed_tracker, ledger_id, revision, pointer, grids, metadata, *, synthetic=False):
    """Validate the small Metadata table against the pointer and all grid identities.

    `ledger_id` must identify the uniquely observed BF Sync Observations v1 tab;
    `grids` must come from native metadata, including non-managed grids. Caller
    verifies workbook owner marker and literal ranges; do not construct grids
    from pointer claims. No claim that the other seven table contents were read.
    """
    require(approved_tracker == observed_tracker and string_ok(pointer) and pointer,'tracker or pointer identity')
    try: p=json.loads(pointer,object_pairs_hook=_unique)
    except (ValueError,TypeError,RecursionError) as e: raise Refused('malformed pointer') from e
    grids=tuple(grids);require(all(isinstance(g,Grid) for g in grids),'grid metadata')
    meta_ref,meta_parts=metadata_descriptors(p,grids,synthetic=synthetic)
    by_id={g.id:g for g in grids};ledger=by_id.get(ledger_id)
    require(ledger is not None and ledger.owner=='manual' and ledger.cols>=12,'ledger grid identity')
    segmented=p.get('schema')!='bf-ai-stage-v2'
    if segmented:require(encode(p).decode()==pointer,'segmented pointer canonical encoding')
    require(isinstance(metadata,list) and len(metadata)==meta_ref['rows']<=128 and meta_ref['cols']==2 and all(isinstance(r,list) and len(r)==2 and all(string_ok(v) for v in r) for r in metadata),'literal metadata shape')
    require(metadata[0]==['key','value'] and len({r[0] for r in metadata[1:]})==len(metadata)-1 and digest(encode(metadata))==meta_ref['sha256'],'metadata digest')
    if segmented:
        from segmented_packed import segments
        require([len(part) for part in segments(metadata)]==[r['rows'] for r in meta_parts],'Metadata segment boundaries')
        offset=0
        for r in meta_parts:
            require(digest(encode(metadata[offset:offset+r['rows']]))==r['sha256'],'Metadata segment digest');offset+=r['rows']
    m=dict(metadata[1:]); sr=p.get('source_revision')
    require(type(sr) is int and m.get('ledger_revision')==m.get('final_revision')==str(sr) and m.get('comparison_status')=='OFFLINE_FINAL_COMPARISON_MATCH' and all(m.get(k)==p[k] for k in ('membership_sha256','roster_sha256')),'metadata proof')
    n=m.get('ledger_row_count',''); require(m.get('ledger_anchor_schema')=='bf-ordered-history-v1' and re.fullmatch(r'[1-9][0-9]{0,6}',n),'ledger anchor missing')
    a=Anchor(approved_tracker,p['proof_scope'],m.get('account_scope'),ledger_id,sr,revision,p.get('generation'),digest(pointer.encode('utf-8')),int(n),m.get('ledger_history_sha256'),digest(encode([asdict(g) for g in sorted(grids)])))
    require(_valid(a) and a.rows<=ledger.rows,'ledger anchor proof')
    return a


def verify_suffix(reviewed, before, after, rows):
    """Read exactly reviewed.rows+1 .. before.rows, as (physical row, 12 literals).

    Returns all matching-scope observations, not a claim that every appended
    value became the latest confirmed field. Other scopes are hashed, not exposed.
    No implicit acknowledgment; no output escapes a failed chain comparison.
    """
    return _verify_suffix(reviewed,before,lambda: after,rows)


def _verify_suffix(reviewed,before,observe_after,rows,*,_consume=None,_collect=True):
    require(_valid(reviewed) and _valid(before),'invalid anchor')
    require((reviewed.tracker,reviewed.proof_scope,reviewed.scope,reviewed.ledger_id)==(before.tracker,before.proof_scope,before.scope,before.ledger_id),'reviewed scope or tracker mismatch')
    require(reviewed.source_revision<=before.source_revision and reviewed.observed_revision<=before.observed_revision and 0<=before.rows-reviewed.rows<=MAX_SUFFIX,'reviewed interval unavailable')
    require(reviewed.source_revision<before.source_revision or (reviewed.rows,reviewed.history_sha256)==(before.rows,before.history_sha256),'source revision reused')
    h=History(); h.count=reviewed.rows; h.chain=bytes.fromhex(reviewed.history_sha256)
    observations=[]; size=0
    for physical,row in rows:
        require(type(physical) is int and physical==h.count+1<=before.rows,'suffix row order or length')
        require(isinstance(row,list) and len(row)==len(HEADER) and all(string_ok(v) for v in row),'suffix literal shape')
        size+=sum(len(v.encode('utf-8'))+4 for v in row)
        require(size<=MAX_BYTES,'suffix byte cap')
        h.observe(row)
        # Private replay must see every row, including interruption boundaries.
        # The consumer is isolated local state; no report escapes a failed proof.
        if _consume is not None: _consume(physical,row)
        if _collect and row[1]==before.scope:
            observations.append(dict(ledger_row=physical,observation=dict(zip(HEADER,row))))
    require(h.count==before.rows and h.chain.hex()==before.history_sha256,'suffix chain mismatch')
    after=observe_after()
    require(_valid(after) and before==after,'unstable anchor')
    return {'proof':'EXACT_PUBLISHED_LEDGER_INTERVAL_NOT_GAME_FRESHNESS','status':'NO_LEDGER_APPEND' if before.rows==reviewed.rows else 'APPENDED_OBSERVATIONS','from':asdict(reviewed),'to':asdict(before),'rows_read':h.count-reviewed.rows,'decoded_cell_bytes':size,'observations':observations,'review_status':'NOT_ACKNOWLEDGED'}


def read_interval(reviewed, observe, read_page):
    """Connector-facing orchestration; observe twice, read only bounded suffix pages.

    `observe()` independently verifies native identity, revision, pointer, ownership
    and literal Metadata via observe_anchor. `read_page(first,count)` returns
    validated (one-based physical row, list of 12 literal strings) pairs from
    the exact ledger sheet. It must reject wrong range identity and truncation.
    Neither callback can write or acknowledge review. A failed proof returns no
    observations; caller reconciles or reports unavailable instead.
    """
    return _read_interval(reviewed,observe,read_page)

def _read_interval(reviewed,observe,read_page,*,_consume=None,_collect=True):
    before=observe()
    def pages():
        for first in range(reviewed.rows+1,before.rows+1,PAGE_ROWS):
            count=min(PAGE_ROWS,before.rows-first+1)
            block=read_page(first,count)
            require(isinstance(block,(list,tuple)) and len(block)==count,'suffix page length')
            yield from block
    return _verify_suffix(reviewed,before,observe,pages(),_consume=_consume,_collect=_collect)


class ReviewCursor:
    """Explicit, private, atomic acknowledgment. Caller serializes readers/writers.
    Never called by sync or by verify_suffix. Local checksum is not remote proof.
    """
    def __init__(self,path): self.path=Path(path)
    def load(self):
        if not self.path.exists(): return None
        with self.path.open('rb') as f: raw=f.read(4097)
        require(len(raw)<=4096,'review cursor size')
        try:
            outer=json.loads(raw,object_pairs_hook=_unique); state=outer['state']
            require(set(outer)=={'state','sha256'} and outer['sha256']==digest(encode(state)),'review cursor checksum')
            a=Anchor(**state);require(_valid(a),'review cursor shape');return a
        except (ValueError,TypeError,KeyError,RecursionError) as e: raise Refused('review cursor malformed') from e
    def acknowledge(self, expected, anchor, *, explicit=False):
        require(explicit is True and _valid(anchor) and self.load()==expected,'review acknowledgment or cursor changed')
        if expected is not None:
            require(_valid(expected) and (expected.tracker,expected.proof_scope,expected.scope,expected.ledger_id)==(anchor.tracker,anchor.proof_scope,anchor.scope,anchor.ledger_id) and expected.rows<=anchor.rows and expected.source_revision<=anchor.source_revision and expected.observed_revision<=anchor.observed_revision,'review cursor regression')
            require(expected.rows!=anchor.rows or expected.history_sha256==anchor.history_sha256,'review cursor prefix changed')
        # Caller must have actually verified and reviewed the interval. This
        # method records that decision, not proof of the human's review.
        state=asdict(anchor);data=encode({'state':state,'sha256':digest(encode(state))});require(len(data)<=4096,'review cursor size')
        fd,tmp=tempfile.mkstemp(prefix='.review-',dir=self.path.parent)
        try:
            with os.fdopen(fd,'wb') as f: f.write(data);f.flush();os.fsync(f.fileno())
            os.replace(tmp,self.path)
            d=os.open(self.path.parent,os.O_RDONLY)
            try: os.fsync(d)
            finally: os.close(d)
        finally:
            if os.path.exists(tmp): os.unlink(tmp)

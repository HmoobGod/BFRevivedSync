"""Private export-derived literal grid recovery. Never certifies native ownership.

A separately retained XLSX receipt and audit receipt are required. No Google
client, deletion, write-back, or claim of original publication provenance.
"""
import hashlib
import json
import os
import re
import zipfile
from pathlib import Path
from reader import _unique
from staged import encode, digest, require, hash_ok, string_ok, EXPORT_CELLS, EXPORT_BYTES, BOOK_CELLS
from xlsx_audit import _sheet_paths, _shared, _rows

MAX_GRIDS = 128
MAX_AUDIT = 1_000_000
MAX_PACKAGE = 128 * 1024 * 1024


def file_digest(path):
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        for block in iter(lambda: f.read(1024 * 1024), b''):
            h.update(block)
    return h.hexdigest()


def load_audit(path, receipt):
    require(hash_ok(receipt), 'audit receipt')
    with open(path, 'rb') as f:
        body = f.read(MAX_AUDIT + 1)
    require(len(body) <= MAX_AUDIT and digest(body) == receipt, 'audit digest mismatch')
    return json.loads(body, object_pairs_hook=_unique)


def entries(audit):
    rows = audit.get('grids')
    require(isinstance(rows, list) and 0 < len(rows) <= MAX_GRIDS, 'grid inventory')
    ids, titles, cells = set(), set(), 0
    for g in rows:
        require(isinstance(g, dict) and set(g) == {'sheet_id','title','rows','cols','sha256','active','published_digest_verified'}, 'grid entry')
        sid, title, h, w = (g[k] for k in ('sheet_id','title','rows','cols'))
        require(type(sid) is int and 0 <= sid < 2**31 and sid not in ids and isinstance(title,str) and title not in titles and re.fullmatch(r'BF AI '+str(sid)+r' [A-Za-z0-9_-]{1,64}',title), 'grid identity')
        require(type(h) is int and type(w) is int and h > 0 and 0 < w <= 128 and h*w <= EXPORT_CELLS and hash_ok(g['sha256']), 'grid dimensions or digest')
        require(type(g['active']) is bool and type(g['published_digest_verified']) is bool and g['active']==g['published_digest_verified'], 'audit scope')
        cells += h*w
        require(cells <= BOOK_CELLS, 'grid cell budget')
        ids.add(sid); titles.add(title)
    return rows


def manifest(audit, xlsx_sha, audit_sha):
    require(hash_ok(xlsx_sha) and hash_ok(audit_sha), 'source receipts')
    return dict(schema='bf-export-grid-recovery-v1', xlsx_sha256=xlsx_sha, audit_sha256=audit_sha,
                native_ownership_verified=False, pending_state_verified=False,
                historical_manifests_verified=False, delete_authorized=False,
                grids=entries(audit))


def member(g): return 'grid-'+str(g['sheet_id'])+'.jsonl'


def write_rows(out, rows, g):
    h=hashlib.sha256(); h.update(b'['); count=total=0
    for row in rows:
        require(count < g['rows'] and isinstance(row,list) and len(row)==g['cols'] and all(string_ok(v) for v in row),'recovery row shape')
        b=encode(row); total+=len(b)+1
        require(total<=EXPORT_BYTES,'grid byte cap')
        if count: h.update(b',')
        h.update(b); out.write(b+b'\n'); count+=1
    h.update(b']')
    require(count==g['rows'] and h.hexdigest()==g['sha256'],'grid content mismatch')


def build(xlsx, xlsx_sha, audit_path, audit_sha, output):
    require(file_digest(xlsx)==xlsx_sha, 'XLSX receipt mismatch')
    m=manifest(load_audit(audit_path,audit_sha),xlsx_sha,audit_sha)
    fd=os.open(output,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600)
    try:
        with os.fdopen(fd,'wb') as dst, zipfile.ZipFile(dst,'w',compression=zipfile.ZIP_DEFLATED,compresslevel=3) as out, zipfile.ZipFile(xlsx) as src:
            paths=_sheet_paths(src); strings=_shared(src)
            out.writestr('manifest.json',encode(m))
            for g in m['grids']:
                require(g['title'] in paths,'export grid missing')
                with out.open(member(g),'w') as f:
                    write_rows(f,_rows(src,paths[g['title']],strings,g['rows'],g['cols']),g)
        receipt=file_digest(output)
        verify(output,receipt,audit_path,audit_sha,xlsx_sha)
        return receipt
    except Exception:
        # Only remove the newly created, unverified local output, never a source.
        os.unlink(output)
        raise


def _read_rows(z,g):
    with z.open(member(g)) as f:
        total=0
        while True:
            b=f.readline(EXPORT_BYTES+1)
            if not b: break
            total+=len(b)
            require(total<=EXPORT_BYTES and b.endswith(b'\n'),'recovery row byte cap')
            row=json.loads(b)
            require(encode(row)+b'\n'==b,'noncanonical recovery row')
            yield row


class _Discard:
    def write(self,b): pass


def verify(path, receipt, audit_path, audit_sha, xlsx_sha):
    require(hash_ok(receipt) and Path(path).stat().st_size<=MAX_PACKAGE and file_digest(path)==receipt,'package receipt mismatch')
    m=manifest(load_audit(audit_path,audit_sha),xlsx_sha,audit_sha)
    with zipfile.ZipFile(path) as z:
        names=z.namelist()
        expected={'manifest.json'}|{member(g) for g in m['grids']}
        require(len(names)==len(expected) and set(names)==expected,'package member coverage')
        require(z.getinfo('manifest.json').file_size<=MAX_AUDIT and z.read('manifest.json')==encode(m),'package manifest mismatch')
        for g in m['grids']:
            require(z.getinfo(member(g)).file_size<=EXPORT_BYTES,'grid byte cap')
            write_rows(_Discard(),_read_rows(z,g),g)
    return m


def restore_grid(path, receipt, audit_path, audit_sha, xlsx_sha, sid, output):
    m=verify(path,receipt,audit_path,audit_sha,xlsx_sha)
    g=next((g for g in m['grids'] if g['sheet_id']==sid),None)
    require(g is not None,'unknown archived grid')
    fd=os.open(output,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600)
    try:
        with os.fdopen(fd,'wb') as f, zipfile.ZipFile(path) as z:
            write_rows(f,_read_rows(z,g),g); f.flush(); os.fsync(f.fileno())
    except Exception:
        os.unlink(output); raise
    return dict(sheet_id=sid,rows=g['rows'],cols=g['cols'],literal_sha256=g['sha256'],file_sha256=file_digest(output),native_restore_verified=False)


def capacity_scenarios(audit, allocated):
    """Same-size forecasts only. Never claims current or future fit from a backup."""
    grids=entries(audit)
    require(type(allocated) is int and 0<=allocated<=BOOK_CELLS and sum(g['rows']*g['cols'] for g in grids)<=allocated,'allocated cells')
    active=[g for g in grids if g['active']]
    require(len(active)==8,'active grid coverage')
    def cost(g): return g['rows']*g['cols']
    by_hash={(g['rows'],g['cols'],g['sha256']) for g in grids if not g['active']}
    return dict(allocated=allocated,remaining=BOOK_CELLS-allocated,
        active_cells=sum(map(cost,active)),inactive_cells=sum(cost(g) for g in grids if not g['active']),
        full_generation_projected=allocated+sum(map(cost,active)),
        single_table=[dict(sheet_id=g['sheet_id'],additional=cost(g),projected=allocated+cost(g),fits=allocated+cost(g)<=BOOK_CELLS,
            exact_inactive_digest_match=(g['rows'],g['cols'],g['sha256']) in by_hash) for g in active],
        scope='SAME_SIZE_SNAPSHOT_FORECAST_ONLY',delete_authorized=False)

"""Read-only literal ledger archive with the Java R80 ordered-history digest.

Requires an independently observed source receipt. No connector, deletion,
compaction, replacement, or permission to resume from an archived prefix.
Archives can support a later explicitly authorized migration; this module
never treats an archive as proof of current workbook identity or pending state.
"""
import hashlib
import json
import os
import re
import zipfile
from pathlib import Path
from grid_recovery import file_digest
from reader import _unique
from staged import encode, require, hash_ok

HEADER = ['snapshot_id','account_scope','category','snapshot_at','coverage','record_id','last_seen_at','field','value','field_observed_at','source','status']
MAX_ROWS = 10_000_000 // 12
MAX_ROW_BYTES = 4 * 1024 * 1024
MAX_ARCHIVE_BYTES = 512 * 1024 * 1024
MAX_MANIFEST_BYTES = 4096

class History:
    """Same length-prefixed SHA-256 chain as R80BulkIndex.hashRow; header excluded."""
    def __init__(self):
        self.count = 0
        self.chain = bytes(32)

    def observe(self, row):
        require(isinstance(row,list) and len(row)==len(HEADER) and all(isinstance(v,str) for v in row), 'ledger literal shape')
        require(self.count < MAX_ROWS, 'ledger row cap')
        if self.count==0:
            require(row==HEADER,'ledger header mismatch')
        else:
            require(bool(row[0]), 'ledger gap')
            h=hashlib.sha256(self.chain)
            for cell in row:
                b=cell.encode('utf-8', errors='strict')
                require(len(b)<=MAX_ROW_BYTES, 'ledger cell byte cap')
                h.update(len(b).to_bytes(4,'big'));h.update(b)
            self.chain=h.digest()
        self.count+=1

    def matches(self, receipt):
        return self.count==receipt['rows'] and self.chain.hex()==receipt['history_sha256']


def validate_receipt(receipt):
    require(isinstance(receipt,dict) and set(receipt)=={'tracker','sheet_id','revision','rows','history_sha256'}, 'ledger source receipt shape')
    require(isinstance(receipt['tracker'],str) and re.fullmatch(r'[A-Za-z0-9_-]{15,200}',receipt['tracker']) is not None, 'ledger tracker identity')
    require(type(receipt['sheet_id']) is int and 0<=receipt['sheet_id']<2**31 and type(receipt['revision']) is int and receipt['revision']>0, 'ledger source identity')
    require(type(receipt['rows']) is int and 1<=receipt['rows']<=MAX_ROWS and hash_ok(receipt['history_sha256']), 'ledger source digest')
    return dict(receipt)


def manifest(receipt):
    return dict(schema='bf-literal-ledger-archive-v1', source=validate_receipt(receipt), native_ownership_verified=False,
                pending_state_verified=False, delete_authorized=False, write_authorized=False)


def _rows(stream):
    size=0
    while True:
        raw=stream.readline(MAX_ROW_BYTES+1)
        if not raw: break
        size+=len(raw)
        require(len(raw)<=MAX_ROW_BYTES and size<=MAX_ARCHIVE_BYTES and raw.endswith(b'\n'), 'ledger archive byte cap')
        row=json.loads(raw)
        require(encode(row)+b'\n'==raw, 'noncanonical ledger row')
        yield row


def save(path, rows, before, after):
    """Build an exclusive archive from a supplied complete stable observation.
    Before/after are separately observed source receipts, not inferred metadata.
    """
    m=manifest(before)
    require(validate_receipt(after)==m['source'], 'ledger observation changed')
    fd=os.open(path,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600)
    try:
        with os.fdopen(fd,'wb') as output:
            with zipfile.ZipFile(output,'w',compression=zipfile.ZIP_DEFLATED,compresslevel=3) as z:
                z.writestr('manifest.json',encode(m))
                h=History();size=0
                with z.open('ledger.jsonl','w') as member:
                    for row in rows:
                        h.observe(row);b=encode(row)+b'\n';size+=len(b)
                        require(len(b)<=MAX_ROW_BYTES and size<=MAX_ARCHIVE_BYTES,'ledger archive byte cap')
                        member.write(b)
                require(h.matches(m['source']),'ledger source receipt mismatch')
            output.flush();os.fsync(output.fileno())
        receipt=file_digest(path)
        verify(path,receipt,before)
        return receipt
    except Exception:
        os.unlink(path)
        raise


def verify(path, receipt, source, *, tail=None, target=None):
    """Read every literal row and verify the independent archived source receipt.
    Optionally prove exact archived-prefix + supplied tail against an independently
    observed full target history receipt, never write it back to Sheets.
    """
    m=manifest(source)
    require(hash_ok(receipt) and Path(path).stat().st_size<=MAX_ARCHIVE_BYTES and file_digest(path)==receipt,'ledger archive file receipt mismatch')
    require((tail is None)==(target is None),'ledger tail proof input')
    with zipfile.ZipFile(path) as z:
        require(len(z.namelist())==2 and set(z.namelist())=={'manifest.json','ledger.jsonl'},'ledger archive coverage')
        require(z.getinfo('manifest.json').file_size<=MAX_MANIFEST_BYTES and z.read('manifest.json')==encode(m),'ledger archive manifest mismatch')
        require(z.getinfo('ledger.jsonl').file_size<=MAX_ARCHIVE_BYTES,'ledger archive byte cap')
        h=History()
        with z.open('ledger.jsonl') as f:
            for row in _rows(f): h.observe(row)
        require(h.matches(m['source']),'ledger source receipt mismatch')
    if tail is not None:
        target=validate_receipt(target)
        require(target['tracker']==source['tracker'] and target['sheet_id']==source['sheet_id'] and target['revision']>=source['revision'] and target['rows']>=source['rows'],'ledger tail identity mismatch')
        for row in tail: h.observe(row)
        require(h.matches(target),'ledger tail digest mismatch')
    return dict(m, verified_rows=h.count, verified_history_sha256=h.chain.hex())

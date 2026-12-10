"""Private offline archive and restore; never writes to Google Sheets."""
import json
from dataclasses import asdict
from reader import verify_bundle, _unique
from staged import Grid, require, encode, digest, hash_ok, EXPORT_BYTES

MAX_ARCHIVE = EXPORT_BYTES + 2_000_000


def archive_bytes(before, after, grids, tables, *, synthetic=False):
    grids = tuple(grids)
    verify_bundle(before, after, grids, tables, synthetic=synthetic)
    refs = {t['sheetId'] for t in json.loads(before)['tables']}
    selected = [asdict(g) for g in grids if g.id in refs or g.owner == 'pointer']
    body = encode(dict(schema='bf-private-archive-v1', pointer=before,
                       grids=selected, tables=tables))
    require(len(body) <= MAX_ARCHIVE, 'archive byte cap')
    return body


def restore_bytes(body, expected_sha256, *, synthetic=False):
    """Requires independently retained receipt; verifies all eight table hashes."""
    require(isinstance(body, bytes) and len(body) <= MAX_ARCHIVE and
            hash_ok(expected_sha256) and digest(body) == expected_sha256, 'archive receipt mismatch')
    data = json.loads(body, object_pairs_hook=_unique)
    require(isinstance(data, dict) and set(data) == {'schema','pointer','grids','tables'} and
            data['schema'] == 'bf-private-archive-v1', 'archive schema')
    require(isinstance(data['grids'], list) and len(data['grids']) == 9 and
            all(isinstance(g, dict) and set(g) == {'id','rows','cols','owner'} for g in data['grids']), 'archive grids')
    grids = tuple(Grid(**g) for g in data['grids'])
    require(all(type(g.id) is int and g.id >= 0 and type(g.rows) is int and g.rows > 0 and
                type(g.cols) is int and g.cols > 0 for g in grids), 'archive grid shape')
    p, tables = data['pointer'], data['tables']
    inventory = verify_bundle(p, p, grids, tables, synthetic=synthetic)
    return p, grids, tables, inventory


def save_private(path, before, after, grids, tables, *, synthetic=False):
    body = archive_bytes(before, after, grids, tables, synthetic=synthetic)
    receipt = digest(body)
    # Exclusive creation; a failed write cannot silently replace an old backup.
    import os
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(fd, 'wb') as f:
        f.write(body); f.flush(); os.fsync(f.fileno())
    restore_private(path, receipt, synthetic=synthetic)
    return receipt


def restore_private(path, receipt, *, synthetic=False):
    with open(path, 'rb') as f:
        body = f.read(MAX_ARCHIVE + 1)
    return restore_bytes(body, receipt, synthetic=synthetic)

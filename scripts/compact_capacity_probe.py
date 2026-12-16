#!/usr/bin/env python3
"""Offline v2 export -> v5 capacity and reader compatibility probe.
Usage: python scripts/compact_capacity_probe.py EXPORT.xlsx OBSERVATION.json
Observation contains independently obtained layout [[id,title,rows,cols], ...],
complete pointer object, and modification timestamp. Does not contact Sheets,
prove ownership, create a publishable intent, or authorize a write or cleanup.
"""
import hashlib
import json
import sys
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'offline' / 'ai'))
from staged import Grid, BOOK_CELLS, EXPORT_CELLS, EXPORT_BYTES, encode, digest, require
from xlsx_audit import _rows, _shared, _sheet_paths
from reader import verify_bundle
from packed_details import pack, physical_digest
from segmented_packed import segments, verify_segmented, MAX_SEGMENTS, SCHEMA, SCOPE, PACKED


def probe(path, observation):
    layout, pointer = observation['layout'], observation['pointer']
    require(pointer['schema'] == 'bf-ai-stage-v2', 'legacy pointer required')
    require(len({r[0] for r in layout}) == len({r[1] for r in layout}) == len(layout), 'layout identity')
    require(all(type(r[0]) is int and type(r[2]) is int and type(r[3]) is int and r[2] > 0 and r[3] > 0 for r in layout), 'layout dimensions')
    by_id = {r[0]: r for r in layout}
    active = {t['sheetId']: t for t in pointer['tables']}
    old_grids = []
    for sid, title, rows, cols in layout:
        owner = 'other'
        if sid in active:
            ref = active[sid]
            owner = ref['owner']
            require(owner.startswith('stage:') and title == f'BF AI {sid} {owner[6:]}', 'active title')
            require((rows, cols) == (ref['rows'], ref['cols']), 'active dimensions')
        elif title == 'BF AI Pointer':
            require((rows, cols) == (1, 1), 'pointer shape')
            owner = 'pointer'
        old_grids.append(Grid(sid, rows, cols, owner))
    allocated = sum(g.rows*g.cols for g in old_grids)
    require(allocated <= BOOK_CELLS, 'existing workbook capacity')
    tables = {}
    with zipfile.ZipFile(path) as z:
        require(z.testzip() is None, 'export CRC')
        paths = _sheet_paths(z)
        require(set(paths) == {r[1] for r in layout}, 'export sheet names')
        strings = _shared(z)
        literal = next(_rows(z, paths['BF AI Pointer'], strings, 1, 1))[0]
        require(json.loads(literal) == pointer, 'export/live pointer mismatch')
        for sid, ref in active.items():
            _, title, rows, cols = by_id[sid]
            tables[ref['name']] = list(_rows(z, paths[title], strings, rows, cols))
            require(digest(encode(tables[ref['name']])) == ref['sha256'], 'active export digest')
    # Native ownership is supplied by descriptors, not independently attested.
    old = verify_bundle(literal, literal, old_grids, tables)
    packed, count, sha = pack(tables['Unit details'])
    require(count == len(tables['Unit details']) and sha == next(t['sha256'] for t in active.values() if t['name'] == 'Unit details'), 'packed logical digest')
    physical = {k:v for k,v in tables.items() if k != 'Unit details'}
    physical[PACKED] = packed
    generation = 'offline-capacity-probe'
    new_grids, new_physical, refs, per_table = [], {}, {}, {}
    next_id = max(by_id)
    for name in sorted(physical):
        refs[name] = []
        rows = physical[name]
        for part in segments(rows):
            next_id += 1
            require(next_id < 2**31, 'sheet id bound')
            g = Grid(next_id, len(part), len(part[0]), 'stage:'+generation)
            new_grids.append(g)
            new_physical[g.id] = part
            refs[name].append(dict(sheetId=g.id, owner=g.owner, rows=g.rows, cols=g.cols, sha256=digest(encode(part))))
        per_table[name] = dict(rows=len(rows), cols=len(rows[0]), segments=len(refs[name]), cells=len(rows)*len(rows[0]))
    added = sum(g.rows*g.cols for g in new_grids)
    logical = [dict(name=t['name'], rows=t['rows'], cols=t['cols'], sha256=t['sha256']) for t in pointer['tables']]
    candidate = dict(schema=SCHEMA, generation=generation, proof_scope=SCOPE,
        source_revision=pointer['source_revision'], source_sha256=pointer['source_sha256'],
        membership_sha256=pointer['membership_sha256'], roster_sha256=pointer['roster_sha256'], tables=logical, segments=refs)
    text = encode(candidate).decode()
    # All-new simulation (no reuse or deletion). Explicitly report any limit
    # refusal; do not adjust the algorithm to force a successful outcome.
    fits = allocated+added <= BOOK_CELLS and len(new_grids) <= MAX_SEGMENTS and len(text) <= 20000
    if fits:
        converted = verify_segmented(text, text, old_grids+new_grids, new_physical)
        require(converted.source_revision == old.source_revision, 'reader source revision')
    logical_bytes = sum(len(encode(v)) for v in tables.values())
    physical_bytes = sum(len(encode(part)) for part in new_physical.values())
    with open(path, 'rb') as f:
        export_sha = hashlib.file_digest(f, 'sha256').hexdigest()
    return dict(schema='bf-offline-compact-capacity-probe-v1', source_revision=pointer['source_revision'],
        modified=observation['modified'], export_sha256=export_sha, pointer_sha256=digest(literal.encode()),
        retained_grids=len(old_grids), allocated_cells=allocated, active_logical_cells=sum(t['rows']*t['cols'] for t in pointer['tables']),
        logical_bytes=logical_bytes, logical_cell_cap=EXPORT_CELLS, logical_byte_cap=EXPORT_BYTES,
        detail_logical_rows=count, detail_logical_sha256=sha, packed_rows=len(packed), packed_sha256=physical_digest(packed),
        table_digests_verified=len(tables), physical_bytes=physical_bytes, new_segments=len(new_grids), segment_cap=MAX_SEGMENTS,
        pointer_chars=len(text), all_new_cells=added, peak_cells=allocated+added, free_after=BOOK_CELLS-allocated-added,
        per_table=per_table, anchored_metadata_extra_cells=6, free_after_with_anchor_cells=BOOK_CELLS-allocated-added-6,
        all_old_grids_retained=True, capacity_and_segment_limits_fit=fits, synthetic_reader_verified=fits,
        native_ownership_verified=False, pending_state_verified=False, ledger_reverified=False,
        migration_authorized=False, write_authorized=False, delete_authorized=False)


if __name__ == '__main__':
    if len(sys.argv) != 3:
        raise SystemExit(__doc__)
    with open(sys.argv[2], encoding='utf-8') as f:
        observation = json.load(f)
    print(json.dumps(probe(sys.argv[1], observation), indent=2, sort_keys=True))

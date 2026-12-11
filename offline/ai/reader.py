"""Read-only consumer of complete, literal AI publication bundles.
No Google client, credentials, writes, or claim of live freshness. The caller
must supply bounded literal readback and metadata from the approved workbook.
"""
import json
import re
from staged import NAMES, EXPORT_CELLS, EXPORT_BYTES, Grid, require, Refused, encode, digest, hash_ok, string_ok


def _unique(pairs):
    result = {}
    for key, value in pairs:
        require(key not in result, 'duplicate pointer key')
        result[key] = value
    return result


def _index(rows, keys):
    require(all(k in rows[0] for k in keys), 'reader column missing')
    return [dict(zip(rows[0], row)) for row in rows[1:]]


def verify_bundle(before, after, grids, tables, *, synthetic=False, packed=None, segmented=None):
    """Verify pointer stability, per-grid ownership, and all eight content hashes.
    Tables must be complete padded literal rows keyed by the manifest table name.
    `grids` are exact observed Grid objects, including pointer and retained tables.
    No result asserts freshness of the game account or rechecks the source ledger.
    """
    require(packed is None or segmented is None, 'ambiguous physical format')
    if segmented is not None:
        from segmented_packed import verify_segmented
        require(tables is None, 'segmented reader requires physical grids only')
        return verify_segmented(before, after, grids, segmented, synthetic=synthetic)
    if packed is not None:
        # Deferred import avoids a cycle: packed verification reuses the same
        # eight-table logical proof and Inventory API.
        from packed_publication import verify_packed
        return verify_packed(before, after, grids, tables, packed, synthetic=synthetic)
    return _verify_bundle(before, after, grids, tables, synthetic=synthetic)


def _verify_bundle(before, after, grids, tables, *, synthetic=False, detail_proof=None, detail_lookup=None):
    # Internal bridge only: the compact reader supplies a fully streamed proof.
    require((detail_proof is None) == (detail_lookup is None), 'detail proof mode')
    require(string_ok(before) and before and before == after, 'pointer changed or missing')
    try:
        p = json.loads(before, object_pairs_hook=_unique)
    except (ValueError, TypeError, RecursionError) as exc:
        raise Refused('malformed pointer') from exc
    require(isinstance(p, dict) and p.get('schema') in ('bf-ai-stage-v1', 'bf-ai-stage-v2'), 'pointer schema')
    generation = p.get('generation')
    require(isinstance(generation, str) and re.fullmatch('[A-Za-z0-9_-]{1,64}', generation), 'generation ID')
    require(p.get('proof_scope') == ('OFFLINE_SYNTHETIC_ONLY' if synthetic else 'FOREGROUND_CONFIRMED_LEDGER'), 'proof scope')
    require(type(p.get('source_revision')) is int and p['source_revision'] > 0 and all(hash_ok(p.get(k)) for k in ('source_sha256', 'membership_sha256', 'roster_sha256')), 'source proof')
    manifest = p.get('tables')
    require(isinstance(manifest, list) and len(manifest) == 8 and all(isinstance(t, dict) for t in manifest), 'table manifest')
    require(isinstance(tables, dict) and set(tables) == (NAMES if detail_proof is None else NAMES-{'Unit details'}), 'eight table contract')
    grids = tuple(grids)
    require(all(isinstance(g, Grid) for g in grids), 'grid metadata')
    by_id = {g.id: g for g in grids}
    require(len(by_id) == len(grids) and sum(g.owner == 'pointer' and g.rows == g.cols == 1 for g in grids) == 1, 'grid identity')
    seen_names, seen_ids = set(), set()
    cells = size = 0
    for t in manifest:
        name, sid, rows, cols = (t.get(k) for k in ('name', 'sheetId', 'rows', 'cols'))
        owner = t.get('owner') if p['schema'] == 'bf-ai-stage-v2' else 'stage:' + generation
        require(isinstance(name, str) and name in NAMES and name not in seen_names and type(sid) is int and sid >= 0 and sid not in seen_ids, 'manifest identity')
        require(type(rows) is int and rows > 0 and type(cols) is int and 0 < cols <= 128 and isinstance(owner, str) and re.fullmatch('stage:[A-Za-z0-9_-]{1,64}', owner), 'manifest shape')
        require(by_id.get(sid) == Grid(sid, rows, cols, owner), 'grid ownership or shape mismatch')
        seen_names.add(name); seen_ids.add(sid)
        cells += rows * cols
        require(cells <= EXPORT_CELLS, 'export cell cap')
        if name == 'Unit details' and detail_proof is not None:
            count, width, header, byte_count, sha = detail_proof
            require((count,width,sha)==(rows,cols,t.get('sha256')) and len(header)==cols and len(set(header))==cols and all(header), 'streamed detail proof')
            size += byte_count
            require(size <= EXPORT_BYTES and hash_ok(sha), 'table digest or byte cap')
            continue
        data = tables[name]
        require(isinstance(data, (list, tuple)) and len(data) == rows and all(isinstance(r, (list, tuple)) and len(r) == cols and all(string_ok(v) for v in r) for r in data), 'literal table shape')
        require(len(set(data[0])) == cols and all(data[0]), 'header shape')
        payload = encode(data); size += len(payload)
        require(size <= EXPORT_BYTES and hash_ok(t.get('sha256')) and digest(payload) == t['sha256'], 'table digest or byte cap')
    require(seen_names == NAMES, 'manifest coverage')
    meta_rows = tables['Metadata']
    require(list(meta_rows[0]) == ['key', 'value'] and len({r[0] for r in meta_rows[1:]}) == len(meta_rows)-1, 'metadata keys')
    meta = dict(meta_rows[1:]); rev = str(p['source_revision'])
    require(meta.get('comparison_status') == 'OFFLINE_FINAL_COMPARISON_MATCH' and meta.get('ledger_revision') == meta.get('final_revision') == rev and all(meta.get(k) == p[k] for k in ('membership_sha256', 'roster_sha256')), 'metadata proof mismatch')
    roster = _index(tables['Current roster'], ('copy_id', 'unit_id', 'name', 'membership'))
    builds = _index(tables['Unit builds'], ('copy_id', 'unit_id', 'name'))
    ids = [r['copy_id'] for r in roster]
    require(0 < len(ids) <= 5000 and len(ids) == len(set(ids)) and all(re.fullmatch('[1-9][0-9]{0,31}', i) for i in ids), 'copy membership shape')
    require(len(builds) == len(ids) and {b['copy_id'] for b in builds} == set(ids) and meta.get('membership_count') == str(len(ids)), 'membership count mismatch')
    return Inventory(p, meta, tables, detail_lookup=detail_lookup)


class Inventory:
    """A verified published snapshot, not a live game query."""
    def __init__(self, pointer, metadata, tables, *, detail_lookup=None):
        self.generation = pointer['generation']
        self.source_revision = pointer['source_revision']
        self.source_sha256 = pointer['source_sha256']
        self.proof_scope = pointer['proof_scope']
        self.membership_at = metadata.get('membership_at', '')
        self._builds = _index(tables['Unit builds'], ('copy_id', 'name'))
        self._details = _index(tables['Unit details'], ('copy_id', 'field', 'state', 'recorded_at', 'source')) if detail_lookup is None else None
        self._detail_lookup = detail_lookup
        self._equipment = _index(tables['Equipment'], ('copy_id', 'slot', 'state', 'assignment_recorded_at'))
        self._squads = _index(tables['Squads'], ('copy_id', 'position', 'slot_state', 'leader_state'))
        self._spheres = _index(tables['Sphere availability'], ('sphere_id', 'available_now', 'availability_state'))
        require(all(r['available_now'] == '' and r['availability_state'] == 'UNKNOWN' for r in self._spheres), 'unsupported sphere availability claim')

    def find(self, name):
        """Current copies, exact case-insensitive name, no deduplication by unit ID."""
        return [dict(b) for b in self._builds if b['name'].casefold() == name.casefold()]

    def copy(self, copy_id):
        """Includes historical detail rows if no current build exists. Missing is not empty."""
        require(isinstance(copy_id, str) and re.fullmatch('[1-9][0-9]{0,31}', copy_id), 'literal copy ID required')
        current = next((dict(b) for b in self._builds if b['copy_id'] == copy_id), None)
        related = lambda rows: [dict(r) for r in rows if r['copy_id'] == copy_id]
        return {'generation': self.generation, 'proof_scope': self.proof_scope, 'membership_at': self.membership_at,
                'current_build': current, 'details': related(self._details) if self._detail_lookup is None else self._detail_lookup(copy_id), 'equipment_last_recorded': related(self._equipment),
                'squad_positions_last_recorded': related(self._squads), 'equipment_and_squad_coverage': 'NOT_COMPLETE'}

    def sphere(self, sphere_id):
        require(isinstance(sphere_id, str), 'literal sphere ID required')
        return [dict(r) for r in self._spheres if r['sphere_id'] == sphere_id]

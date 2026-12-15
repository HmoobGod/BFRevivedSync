"""Verify a bounded R211 local capture, without contacting the game or Sheets.

This checks internal consistency and the Java snapshot digest. Neither digest
is a signature, account ownership proof, freshness proof, or review approval.
Only an independently obtained expected SHA-256 binds the exact file bytes.
"""
import argparse
from collections import Counter
import hashlib
import json
import re
import struct
import unicodedata

from classified_changes import CATEGORIES, _valid_field, _key_ok
from ledger_archive import HEADER
from reader import _unique
from staged import Refused, require, string_ok

MAX_BYTES = 32 * 1024 * 1024
MAX_ROWS = 166666  # 2M export cells / 12 columns; metadata checked separately
MAX_RECORDS = 7601
META_HEADER = ['key', 'value']
FIXED = {'schema': 'bf-capture-only-v1',
         'capture_status': 'PROFILE_MEMBERSHIP_MATCHED_PROVISIONAL_FIELDS',
         'spreadsheet_status': 'NOT_CONTACTED_OR_VERIFIED',
         'review_status': 'NOT_ACKNOWLEDGED'}
LABELS = {'name', 'type', 'element', 'sphere_type', 'label', 'kind'}


def _utf(value):
    # Java DataOutputStream.writeUTF: modified UTF-8 encodes UTF-16 units,
    # including supplementary characters as two separately encoded surrogates.
    raw = value.encode('utf-16-be')
    data = bytearray()
    for i in range(0, len(raw), 2):
        c = (raw[i] << 8) | raw[i+1]
        if 1 <= c <= 127: data.append(c)
        elif c <= 2047: data.extend((0xc0 | c >> 6, 0x80 | (c & 63)))
        else: data.extend((0xe0 | c >> 12, 0x80 | ((c >> 6) & 63), 0x80 | (c & 63)))
    require(len(data) <= 65535, 'snapshot field byte limit')
    return struct.pack('>H', len(data)) + data


def _row(row, width):
    require(isinstance(row, list) and len(row) == width and all(string_ok(s) for s in row), 'literal row shape')


def _verify_capture(raw, expected_sha256=None, *, collect=False):
    require(isinstance(raw, bytes) and 0 < len(raw) <= MAX_BYTES, 'capture byte limit')
    sha = hashlib.sha256(raw).hexdigest()
    if expected_sha256 is not None:
        require(isinstance(expected_sha256, str) and re.fullmatch(r'[0-9a-f]{64}', expected_sha256) and sha == expected_sha256, 'file SHA-256 mismatch')
    try:
        doc = json.loads(raw.decode('utf-8'), object_pairs_hook=_unique)
    except (UnicodeError, ValueError, RecursionError) as e:
        raise Refused('invalid capture JSON') from e
    require(isinstance(doc, dict) and set(doc) == {'Metadata', 'Captured observations'}, 'capture tables')
    meta, rows = doc['Metadata'], doc['Captured observations']
    require(isinstance(meta, list) and len(meta) == 8 and meta[0] == META_HEADER, 'capture metadata')
    metadata = {}
    for row in meta[1:]:
        _row(row, 2); k, v = row
        require(k not in metadata, 'duplicate metadata key'); metadata[k] = v
    require(set(metadata) == set(FIXED) | {'observed_at', 'owned_copy_count', 'scope_status'} and all(metadata[k] == v for k, v in FIXED.items()), 'provisional capture status')
    at, count = metadata['observed_at'], metadata['owned_copy_count']
    require(re.fullmatch(r'[1-9][0-9]{0,18}', at) and int(at) <= 2**63-1 and re.fullmatch(r'[1-9][0-9]{0,3}', count) and int(count) <= 5000, 'capture time/count')
    require(isinstance(rows, list) and 3 <= len(rows) <= MAX_ROWS and len(rows)*12 + len(meta)*2 <= 2_000_000 and rows[0] == list(HEADER), 'capture observation table')
    first = rows[1]; _row(first,12); batch, scope = first[:2]
    require(re.fullmatch(r'provisional-[0-9a-f]{64}', batch), 'snapshot ID')
    scoped = bool(re.fullmatch(r'bulk-[0-9a-f]{64}', scope))
    require((scoped or scope == 'UNVERIFIED') and metadata['scope_status'] == ('INSTALLATION_LOCAL_OPAQUE_SCOPE' if scoped else 'UNVERIFIED'), 'capture scope')
    source, coverage = 'MY_SUMMONER_BULK_PROFILE', 'PROVISIONAL_PARTIAL'
    require(first == [batch,scope,'UNITS',at,coverage,'','','bulk_count_evidence',count,at,source,'PROVISIONAL_SNAPSHOT'], 'capture count evidence')
    digest = hashlib.sha256(); digest.update(_utf('bf-my-summoner-bulk-v2') + _utf(scope) + struct.pack('>qi',int(at),int(count)))
    counts, field_counts = Counter(), {c: Counter() for c in CATEGORIES}
    key = None; fields = {}; previous = ''; field_rows = 0; account_count = None
    records = {} if collect else None

    def finish():
        nonlocal account_count
        if key is None: return
        category, record = key; ident = record[5:]
        require(1 <= len(fields) <= 50, 'record field count')
        if category == 'UNITS': require('unit_id' in fields, 'unit identity')
        elif category in ('ITEMS','SPHERES'):
            require(category == ('SPHERES' if fields.get('type') in ('3','6') else 'ITEMS') and any(k in fields for k in ('owned','stock','worn')), 'item category/quantity')
        elif category == 'SQUADS': require(ident == fields.get('deck_type','?')+'-'+fields.get('number','?'), 'squad identity')
        elif category == 'ACCOUNT': account_count = fields.get('unit_box_used')
        digest.update(_utf(category) + _utf(ident) + struct.pack('>i',len(fields)))
        for k,v in fields.items(): digest.update(_utf(k) + _utf(v))
        counts[category] += 1; field_counts[category].update(fields.keys())
        if collect: records[key] = fields

    for row in rows[2:]:
        _row(row,12); category, record, field, value, status = row[2],row[5],row[7],row[8],row[11]
        require(category in CATEGORIES and row[:2] == [batch,scope] and row[3:5] == [at,coverage] and row[6] == at and row[10] == source, 'observation envelope')
        require(_key_ok((category,record,field or 'record')), 'record identity')
        if status == 'PROVISIONAL_RECORD':
            finish(); order = category+':'+record[5:]
            require(order > previous and sum(counts.values()) < MAX_RECORDS and row[7:10] == ['','',''], 'record ordering/boundary')
            previous=order; key=(category,record); fields={}
        else:
            require(status == 'PROVISIONAL_FIELD' and key == (category,record) and row[9] == at and (not fields or field > next(reversed(fields))) and len(fields)<50, 'field ordering/boundary')
            require(_valid_field(category,field,value), 'unsupported capture field')
            if (category in ('UNITS','ITEMS','SPHERES','SQUADS') and field in LABELS and not (category in ('ITEMS','SPHERES') and field=='type')):
                require(len(value.encode('utf-16-le')) <= 512 and not any(unicodedata.category(c)=='Cc' for c in value), 'capture label bounds')
            fields[field]=value; field_rows+=1
    finish()
    require(counts['UNITS'] == int(count) and counts['ACCOUNT']==1 and account_count == count, 'inventory count mismatch')
    require(batch == 'provisional-'+digest.hexdigest(), 'snapshot digest mismatch')
    report = {'schema':'bf-local-capture-verification-v1', 'file_sha256':sha, 'file_bytes':len(raw),
            'expected_file_sha256_matched':expected_sha256 is not None,
            'snapshot_digest_matched':True, 'observed_at':at, 'scope_status':metadata['scope_status'],
            'record_counts':{c:counts[c] for c in sorted(CATEGORIES)}, 'observation_rows':len(rows)-1,
            'field_rows':field_rows, 'known_field_counts':{c:dict(sorted(field_counts[c].items())) for c in sorted(CATEGORIES)},
            'capture_status':FIXED['capture_status'], 'spreadsheet_status':FIXED['spreadsheet_status'],
            'review_status':FIXED['review_status'], 'live_freshness_verified':False, 'account_ownership_verified':False}

    return report, scope, records


def verify_bytes(raw, expected_sha256=None):
    return _verify_capture(raw, expected_sha256)[0]


def verify(path, expected_sha256=None):
    with open(path, 'rb') as f: raw = f.read(MAX_BYTES+1)
    return verify_bytes(raw, expected_sha256)


if __name__ == '__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('capture'); parser.add_argument('--sha256',help='Independently obtained exact file SHA-256')
    args=parser.parse_args()
    try: print(json.dumps(verify(args.capture,args.sha256),sort_keys=True,indent=2))
    except (Refused,OSError,ValueError,UnicodeError) as e:
        # Do not print raw rejected observation values or private paths.
        parser.exit(1,'Capture verification refused. Check file and expected checksum.\n')

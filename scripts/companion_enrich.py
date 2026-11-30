#!/usr/bin/env python3
"""Private, offline BF Companion catalog join. Never writes the tracker or APK."""
import argparse
import csv
import hashlib
import json
import re
import zipfile
from collections import defaultdict
from pathlib import Path

PIN = '2d790319c8c165ca5abe183f18cefa7d467787407a272e996e90a47f2e5e9dab'
HEADER = 'snapshot_id account_scope category snapshot_at coverage record_id last_seen_at field value field_observed_at source status'.split()
OUT = 'snapshot_id account_scope category record_id match catalog_id catalog_name catalog_type catalog_rarity catalog_version catalog_sha256'.split()

def digest(path):
    with open(path, 'rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()

def catalog(path, pin=PIN):
    if not re.fullmatch('[0-9a-f]{64}', pin) or digest(path) != pin:
        raise ValueError('APK hash mismatch')
    with zipfile.ZipFile(path) as z:
        def read(name):
            key = 'assets/www/data/' + name + '.json'
            entries = [i for i in z.infolist() if i.filename == key]
            if len(entries) != 1 or entries[0].file_size > 8_000_000:
                raise ValueError('catalog member invalid')
            return json.loads(z.read(entries[0]))
        version = read('version')['version']
        if version != '5.6.110':
            raise ValueError('unsupported catalog version')
        units, items = read('units'), read('items')
    index = {'UNITS': {}, 'SPHERES': {}, 'ITEMS': {}}
    for key, row in units.items():
        if not key.isdecimal() or not isinstance(row, list) or len(row) < 3:
            raise ValueError('unit shape')
        index['UNITS'][key] = (row[0], row[2], str(row[1]))
    for key, row in items.items():
        if not key.isdecimal() or row['id'] != key:
            raise ValueError('item identity')
        category = 'SPHERES' if row['type'] else 'ITEMS'
        index[category][key] = (row['name'], row['type'] or '', str(row['rarity']))
    return version, index

def enrich(rows, index, version, pin=PIN):
    records = defaultdict(dict)
    for row in rows:
        if set(row) != set(HEADER) or any(not isinstance(v, str) for v in row.values()):
            raise ValueError('observation shape')
        if row['category'] not in index or not row['record_id']:
            continue
        if (row['status'] != 'PROVISIONAL_FIELD' or
                row['source'] != 'MY_SUMMONER_RENDERED_PROVISIONAL' or
                row['coverage'] != 'PROVISIONAL_PARTIAL' or
                row['account_scope'] != 'UNVERIFIED'):
            continue
        key = tuple(row[k] for k in OUT[:4])
        field = row['field']
        if field not in ('catalog_unit_id', 'catalog_item_id', 'name'):
            continue
        records[key].setdefault(field, set()).add(row['value'])
    names = defaultdict(list)
    for category, entries in index.items():
        for ident, (name, _, _) in entries.items():
            names[category, name].append(ident)
    for key, fields in records.items():
        category = key[2]
        ident, match = '', 'UNMATCHED'
        idfield = 'catalog_unit_id' if category == 'UNITS' else 'catalog_item_id'
        ids, observed = fields.get(idfield, set()), fields.get('name', set())
        if len(ids) > 1 or len(observed) > 1:
            match = 'CONFLICT'
        elif ids:
            candidate = next(iter(ids))
            data = index[category].get(candidate)
            if data and (not observed or data[0] in observed):
                ident, match = candidate, 'EXPLICIT_CATALOG_ID'
            elif data:
                match = 'CONFLICT'
        elif observed and category != 'UNITS':
            candidates = names[category, next(iter(observed))]
            if len(candidates) == 1:
                ident, match = candidates[0], 'UNIQUE_NAME_CANDIDATE'
            elif candidates:
                match = 'AMBIGUOUS_NAME'
        yield (*key, match, ident, *index[category].get(ident, ('', '', '')), version, pin)

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('apk', type=Path)
    p.add_argument('observations', type=Path)
    p.add_argument('output', type=Path)
    args = p.parse_args()
    version, index = catalog(args.apk)
    with args.observations.open(encoding='utf-8-sig', newline='') as f:
        reader = csv.DictReader(f)
        if reader.fieldnames != HEADER:
            raise ValueError('exact observation header required')
        result = list(enrich(reader, index, version))
    with args.output.open('x', encoding='utf-8', newline='') as f:
        json.dump([dict(zip(OUT, row)) for row in result], f, ensure_ascii=False, indent=2)
        f.write('\n')
    print(f'{len(result)} private reference rows; no tracker writes')

if __name__ == '__main__':
    main()

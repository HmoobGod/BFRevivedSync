"""Pinned factual DBB name/ID crosswalk, not Revived availability evidence.
No imported skill descriptions, art, executable third-party code or account data.
"""
import json
import re
import unicodedata
from pathlib import Path
from staged import require

ORIGINAL = 'https://github.com/kresnasatya/bravefrontier/blob/9747d0ec877ac6295b2e86b1c533f74c0955ba14/data/dbbs/raw.json'
REVIVED = 'https://github.com/joppe2001/bf-private-server-data/blob/480a8e4f78e13b1501ca77adc5b50090a8405983/archive/unit.json'


def join_sources(original, revived):
    """Return exact-name Omni matches and excluded original record IDs."""
    def norm(s):
        return unicodedata.normalize('NFC', s).strip().casefold()
    require(isinstance(original, list) and len(original)<=5000 and isinstance(revived,list) and len(revived)<=50000,'source shape')
    index, ids = {}, set()
    for u in revived:
        require(type(u['id']) is int and u['id']>0 and u['id'] not in ids,'server unit ID')
        ids.add(u['id'])
        if u['rarity']==8:
            index.setdefault(norm(u['name']),[]).append(u['id'])
    matched, excluded, seen, pairs = [], [], set(), set()
    for d in original:
        i=d['dbbId']; name=d['dbbName']
        require(type(i) is int and i>0 and i not in seen,'source DBB ID'); seen.add(i)
        require(isinstance(name,str) and 0<len(name.strip())<=200 and not any(c in name for c in '\t\r\n'),'DBB name')
        options=[index.get(norm(u['name']),[]) for u in d['units']]
        if len(options)!=2 or any(len(o)!=1 for o in options) or options[0]==options[1]:
            excluded.append(i); continue
        a,b=options[0][0],options[1][0]; key=frozenset((a,b))
        require(key not in pairs,'duplicate source pair'); pairs.add(key)
        matched.append((i,a,b,name))
    return matched,excluded


def merged_catalog(seed):
    """Keep specific seed evidence (including missing assets) over generic joins."""
    entries=list(seed); known={frozenset(x[:2]) for x in entries}; seen=set(); pair_ids=set()
    for row in Path(__file__).with_name('dbb_bulk.tsv').read_text(encoding='utf-8').splitlines():
        record,a,b,name=row.split('\t')
        require(record.isdecimal() and record not in seen,'bulk DBB record'); seen.add(record)
        key=frozenset((a,b)); require(len(key)==2 and key not in pair_ids,'bulk duplicate pair'); pair_ids.add(key)
        if key not in known:
            entries.append((a,b,name,'ORIGINAL_PAIR_REVIVED_IDS',(ORIGINAL,REVIVED)))
    require(len(seen)==140 and len(entries)==140,'pinned bulk coverage')
    return tuple(entries)


if __name__=='__main__':
    import argparse
    p=argparse.ArgumentParser(description=__doc__); p.add_argument('original'); p.add_argument('revived'); args=p.parse_args()
    def read(path):
        with open(path,'rb') as f: raw=f.read(16_000_001)
        require(len(raw)<=16_000_000,'source byte cap'); return json.loads(raw)
    matched,excluded=join_sources(read(args.original),read(args.revived))
    import sys
    for r in matched: print('\t'.join(map(str,r)))
    print('Excluded source records: '+str(excluded),file=sys.stderr)

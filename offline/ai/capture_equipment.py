"""Local, read-only field evidence from verified My Summoner captures.

Run python capture_equipment.py latest.json [--previous older.json].
Only aggregate counts leave the reader. Missing observations are unknown.
"""
import argparse
from collections import Counter, defaultdict
import json
from capture_reader import _verify_capture, MAX_BYTES
from dbb_state import normalize
from staged import require

FIELDS = ('dual_bb','dbb_unlocked','dbb_partner_copy_id','elgif_id')


# joppe2001/bf-private-server f9d0b5a324ecb517e257d8d0c39413840caa851b
# server/gimuserver/gme/common/ExtraSkills.hpp. These are unit IDs.
# A tablet's carried skill and a recipient's equipped skill are separate.
TABLETS = {'imbued_elgif':'50792', 'void_emgif':'60812'}


def tablet_inventory(rows, previous=None):
    """Count only observed unit copies. Never infer skill, consumption or deletion."""
    result = {}
    for kind, species in TABLETS.items():
        copies = {key for key,u in rows.items() if u['unit_id']==species}
        counts = {'observed':len(copies)}
        if previous is not None:
            prior = {key for key,u in previous.items() if u['unit_id']==species}
            counts.update(matched=len(copies & prior), earlier_only=len(prior-copies),
                          later_only=len(copies-prior))
        result[kind] = counts
    return result


def units(capture):
    report, scope, records = capture
    require(report['scope_status']=='INSTALLATION_LOCAL_OPAQUE_SCOPE', 'unverified scope')
    result = {key[5:]:row for (category,key),row in records.items() if category=='UNITS'}
    require(all(u.get('unit_id') for u in result.values()), 'missing species ID')
    return result


def summarize(current, previous=None):
    rows = units(current)
    owned = {copy:u['unit_id'] for copy,u in rows.items()}
    flags = defaultdict(set)
    edges = []
    for copy,u in rows.items():
        if 'dual_bb' in u:
            flags[owned[copy]].add(u['dual_bb'])
        if 'dbb_partner_copy_id' in u:
            partner = u['dbb_partner_copy_id']
            require(u.get('dbb_unlocked')=='true' and partner in rows and
                    rows[partner].get('dbb_unlocked')!='false' and owned[copy]!=owned[partner],
                    'inconsistent bond evidence')
            edges.append(dict(user_unit_id=copy,bonded_user_unit_id=partner))
    states = normalize(owned,edges,[],[])
    report = dict(copies=len(rows), mixed_flag_species=sum(len(v)>1 for v in flags.values()),
                  flag_counts=dict(Counter(u.get('dual_bb','unknown') for u in rows.values())),
                  unlock_counts=dict(Counter(u.get('dbb_unlocked','unknown') for u in rows.values())),
                  explicit_bond_pairs=sum(s['bond']=='BONDED' for s in states.values())//2,
                  copies_with_elgif_id=sum('elgif_id' in u for u in rows.values()),
                  distinct_elgif_ids=len({u['elgif_id'] for u in rows.values() if 'elgif_id' in u}),
                  limitation='Flags do not establish unlocks. Missing bonds and equipment remain unknown.')
    old = None
    if previous is not None:
        old = units(previous)
        require(current[1]==previous[1] and
                int(current[0]['observed_at'])>int(previous[0]['observed_at']), 'scope or chronology')
        common = old.keys() & rows.keys()
        stable = [c for c in common if old[c]['unit_id']==owned[c]]
        delta = dict(shared=len(common), same_species=len(stable),
                     only_in_earlier=len(old)-len(common), only_in_later=len(rows)-len(common))
        for field in FIELDS:
            counts = Counter()
            for c in stable:
                a,b = old[c].get(field), rows[c].get(field)
                if a is None or b is None:
                    key = 'unknown_both' if a==b else 'missing_later' if b is None else 'first_observed'
                elif field in ('dual_bb','dbb_unlocked'):
                    key = a+'_to_'+b
                else:
                    key = 'same' if a==b else 'changed'
                counts[key]+=1
            delta[field]=dict(counts)
        report['comparison']=delta
    report['tablet_inventory'] = tablet_inventory(rows,old)
    return report


def read(path):
    with open(path,'rb') as stream:
        return _verify_capture(stream.read(MAX_BYTES+1),collect=True)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('current')
    parser.add_argument('--previous')
    args=parser.parse_args()
    print(json.dumps(summarize(read(args.current),read(args.previous) if args.previous else None),
                     sort_keys=True, indent=2))

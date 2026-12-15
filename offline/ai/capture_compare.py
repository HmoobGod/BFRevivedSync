"""Compare two separately verified local captures, never contact game or Sheets.

Default output is counts only. Detailed output is private inventory data, and
must be explicitly requested. Matching opaque scope is not proof of ownership.
"""
import argparse
from collections import Counter
import json

from capture_reader import _verify_capture, MAX_BYTES
from classified_changes import CATEGORIES, _marker, MAX_EVENTS, MAX_EVENT_BYTES
from staged import Refused, require, encode


def compare_bytes(earlier, later, *, earlier_sha256=None, later_sha256=None, details=False):
    a, scope_a, before = _verify_capture(earlier, earlier_sha256, collect=True)
    b, scope_b, after = _verify_capture(later, later_sha256, collect=True)
    require(scope_a != 'UNVERIFIED' and scope_a == scope_b, 'capture scope mismatch')
    require(int(b['observed_at']) > int(a['observed_at']), 'capture time order')
    counters = {category: Counter() for category in CATEGORIES}
    by_field = {category: Counter() for category in CATEGORIES}
    events = []; event_bytes = 0

    def event(key, marker, field=None, old=None, new=None):
        nonlocal event_bytes
        category, record = key
        counters[category][marker] += 1
        if field is not None and old is not None and new is not None:
            by_field[category][field] += 1
        if details:
            item = {'category':category, 'record_id':record, 'marker':marker,
                    'field':field, 'earlier_observed_value':old, 'later_observed_value':new}
            event_bytes += len(encode(item))+1
            require(len(events)<MAX_EVENTS and event_bytes<=MAX_EVENT_BYTES, 'capture comparison event limit')
            events.append(item)

    for key in sorted(before.keys() | after.keys()):
        category, _ = key
        old = before.get(key); new = after.get(key)
        if old is None or new is None:
            marker = ('UNIT' if category == 'UNITS' else 'PARTIAL_RECORD') + ('_ONLY_IN_LATER_CAPTURE' if old is None else '_ONLY_IN_EARLIER_CAPTURE')
            event(key, marker)
            continue
        counters[category]['RECORD_PRESENT_IN_BOTH'] += 1
        for field in sorted(old.keys() | new.keys()):
            if field not in old:
                event(key,'FIELD_ONLY_OBSERVED_LATER',field,None,new[field])
            elif field not in new:
                event(key,'FIELD_NOT_OBSERVED_LATER',field,old[field],None)
            elif old[field] != new[field]:
                event(key,_marker(category,field,'CHANGED'),field,old[field],new[field])
            else:
                counters[category]['MATCHING_OBSERVED_FIELD'] += 1
    report = {'schema':'bf-local-capture-comparison-v1',
              'comparison_status':'PROVISIONAL_OBSERVATIONS_ONLY',
              'scope_status':'MATCHING_INSTALLATION_LOCAL_OPAQUE_SCOPE',
              'earlier':a,'later':b,
              'category_counts':{c:dict(sorted(counters[c].items())) for c in sorted(CATEGORIES)},
              'changed_observed_fields':{c:dict(sorted(by_field[c].items())) for c in sorted(CATEGORIES)},
              'detail_status':'PRIVATE_DETAILS_INCLUDED' if details else 'COUNTS_ONLY',
              'deletions_confirmed':False,'acquisitions_confirmed':False,
              'spreadsheet_status':'NOT_CONTACTED_OR_VERIFIED','review_status':'NOT_ACKNOWLEDGED',
              'account_ownership_verified':False,'live_freshness_verified':False}
    if details: report['events']=events
    return report


def compare(earlier_path, later_path, **kwargs):
    with open(earlier_path,'rb') as f: earlier=f.read(MAX_BYTES+1)
    require(len(earlier)<=MAX_BYTES,'capture byte limit')
    with open(later_path,'rb') as f: later=f.read(MAX_BYTES+1)
    return compare_bytes(earlier,later,**kwargs)


if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('earlier'); parser.add_argument('later')
    parser.add_argument('--earlier-sha256'); parser.add_argument('--later-sha256')
    parser.add_argument('--details',action='store_true',help='Include private record IDs and observed field values; do not share publicly')
    args=parser.parse_args()
    try:
        print(json.dumps(compare(args.earlier,args.later,earlier_sha256=args.earlier_sha256,later_sha256=args.later_sha256,details=args.details),sort_keys=True,separators=(',',':')))
    except (Refused,OSError,ValueError,UnicodeError):
        parser.exit(1,'Capture comparison refused. Check captures, scope, time order and checksums.\n')

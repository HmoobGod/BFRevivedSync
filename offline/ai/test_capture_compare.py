import hashlib
import json
import unittest
from unittest.mock import patch
from capture_compare import compare_bytes
from test_capture_reader import fixture, raw
from staged import Refused

EARLY='1796710000000'; LATE='1796710000001'

def records(changed=False):
    return [('ACCOUNT','current',{'unit_box_used':'2','energy_now':'4' if changed else '3'}),
            ('ITEMS','7',{'owned':'2','type':'1'}),
            ('SPHERES','8' if not changed else '9',{'stock':'1','type':'3'}),
            ('SQUADS','1-2',{'deck_type':'1','number':'2','slot_1_copy_id':'1'}),
            ('UNITS','1',{'unit_id':'100' if not changed else '101','level':'150','name':'Private fixture','dual_bb':'true'} if not changed else {'unit_id':'101','level':'149','name':'Private fixture','locked':'false'}),
            ('UNITS','2' if not changed else '3',{'unit_id':'100'})]

def pair(): return raw(fixture(at=EARLY,records=records())),raw(fixture(at=LATE,records=records(True)))

class CaptureComparisonTest(unittest.TestCase):
    def test_delta_summary_and_privacy(self):
        a,b=pair();r=compare_bytes(a,b,earlier_sha256=hashlib.sha256(a).hexdigest(),later_sha256=hashlib.sha256(b).hexdigest()); c=r['category_counts'];u=c['UNITS']
        self.assertEqual(u['UNIT_ONLY_IN_LATER_CAPTURE'],1);self.assertEqual(u['UNIT_ONLY_IN_EARLIER_CAPTURE'],1)
        self.assertEqual(u['IDENTITY_OR_EVOLUTION_FIELD_CHANGED'],1);self.assertEqual(u['PROGRESSION_FIELD_CHANGED'],1)
        self.assertEqual(u['FIELD_NOT_OBSERVED_LATER'],1);self.assertEqual(u['FIELD_ONLY_OBSERVED_LATER'],1)
        self.assertEqual(c['SPHERES']['PARTIAL_RECORD_ONLY_IN_EARLIER_CAPTURE'],1);self.assertEqual(c['SPHERES']['PARTIAL_RECORD_ONLY_IN_LATER_CAPTURE'],1)
        self.assertEqual(r['changed_observed_fields']['UNITS'],{'level':1,'unit_id':1})
        self.assertEqual(c['ACCOUNT']['ACCOUNT_FIELD_CHANGED'],1)
        self.assertFalse(r['deletions_confirmed']);self.assertFalse(r['acquisitions_confirmed']);self.assertFalse(r['live_freshness_verified'])
        self.assertTrue(r['earlier']['expected_file_sha256_matched']);self.assertTrue(r['later']['expected_file_sha256_matched'])
        output=json.dumps(r);self.assertNotIn('Private fixture',output);self.assertNotIn('bulk-1',output);self.assertNotIn('bulk-'+'a'*64,output);self.assertNotIn('events',r)
    def test_explicit_details_and_missing_values(self):
        r=compare_bytes(*pair(),details=True);e=r['events'];self.assertEqual(r['detail_status'],'PRIVATE_DETAILS_INCLUDED')
        loss=next(x for x in e if x['marker']=='FIELD_NOT_OBSERVED_LATER');self.assertEqual(loss['field'],'dual_bb');self.assertEqual(loss['earlier_observed_value'],'true');self.assertIsNone(loss['later_observed_value'])
        changed=next(x for x in e if x['field']=='level');self.assertEqual((changed['earlier_observed_value'],changed['later_observed_value']),('150','149'))
    def test_unchanged_observations(self):
        a=raw(fixture(at=EARLY));b=raw(fixture(at=LATE));r=compare_bytes(a,b,details=True)
        self.assertEqual(r['events'],[]);self.assertTrue(all(not fields for fields in r['changed_observed_fields'].values()))
        self.assertFalse(r['later']['expected_file_sha256_matched'])
    def test_same_timestamp_or_reverse_refused(self):
        a,b=pair()
        for x,y in [(a,a),(b,a)]:
            with self.assertRaisesRegex(Refused,'time order'):compare_bytes(x,y)
    def test_scope_refused(self):
        a=raw(fixture(at=EARLY))
        for scope in ['UNVERIFIED','bulk-'+'b'*64]:
            with self.assertRaisesRegex(Refused,'scope mismatch'):compare_bytes(a,raw(fixture(scope,at=LATE)))
        with self.assertRaisesRegex(Refused,'scope mismatch'):compare_bytes(raw(fixture('UNVERIFIED',at=EARLY)),raw(fixture('UNVERIFIED',at=LATE)))
    def test_corrupt_or_wrong_hash_refused(self):
        a,b=pair();d=json.loads(b);d['Captured observations'][-1][8]='999'
        with self.assertRaises(Refused):compare_bytes(a,raw(d))
        with self.assertRaisesRegex(Refused,'file SHA-256 mismatch'):compare_bytes(a,b,later_sha256='0'*64)
    def test_details_bound_and_summary_fallback(self):
        with patch('capture_compare.MAX_EVENTS',1):
            with self.assertRaisesRegex(Refused,'event limit'):compare_bytes(*pair(),details=True)
            self.assertEqual(compare_bytes(*pair())['detail_status'],'COUNTS_ONLY')
        with patch('capture_compare.MAX_EVENT_BYTES',1):
            with self.assertRaisesRegex(Refused,'event limit'):compare_bytes(*pair(),details=True)
    def test_category_classification_is_not_removal(self):
        r1=records();r2=[('SPHERES','7',{'owned':'2','type':'3'}) if c=='ITEMS' else (c,i,f) for c,i,f in r1]
        r=compare_bytes(raw(fixture(at=EARLY,records=r1)),raw(fixture(at=LATE,records=r2)))
        self.assertEqual(r['category_counts']['ITEMS']['PARTIAL_RECORD_ONLY_IN_EARLIER_CAPTURE'],1)
        self.assertEqual(r['category_counts']['SPHERES']['PARTIAL_RECORD_ONLY_IN_LATER_CAPTURE'],1)
        self.assertFalse(r['deletions_confirmed'])

if __name__=='__main__':unittest.main()

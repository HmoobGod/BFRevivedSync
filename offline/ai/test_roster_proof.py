import copy
import unittest
from test_reader import fixture, manifest
from roster_proof import HEADER, literal_page, report_roster
from staged import Refused

class RosterProofTests(unittest.TestCase):
    def setUp(self):
        t=fixture(); t['Current roster']=[HEADER.copy(),['1','820938','Hilda','8','water','150','Anima','3','Current at complete capture','100'],['2','820948','René','8','water','150','Lord','3','Current at complete capture','100']]; t['Metadata'].append(['membership_at','100']); self.t=t; self.p,_=manifest(t)
    def report(self): return report_roster(self.p,self.p,self.t['Current roster'],self.t['Metadata'],synthetic=True)
    def test_all_pairs_and_scope(self):
        r=self.report(); self.assertEqual(len(r['pairs']),140); self.assertFalse(r['full_bundle_verified']); self.assertFalse(r['grid_ownership_verified']); self.assertEqual(sum(p['ownership']=='BOTH_OWNED' for p in r['pairs']),1); self.assertTrue(all(p['unlock']=='UNKNOWN' and p['bond_level'] is None for p in r['pairs']))
    def test_digest_and_pointer(self):
        with self.assertRaises(Refused): report_roster(self.p,self.p+' ',self.t['Current roster'],self.t['Metadata'],synthetic=True)
        self.t['Current roster'][1][1]='123'
        with self.assertRaises(Refused): self.report()
    def test_membership_conflict_even_with_digest(self):
        self.t['Current roster'][2][0]='1'; self.p,_=manifest(self.t)
        with self.assertRaises(Refused): self.report()
    def test_literal_page(self):
        x={'spreadsheetId':'fixture','sheets':[{'properties':{'sheetId':7,'title':'R','gridProperties':{'rowCount':4,'columnCount':2}},'data':[{'startRow':1,'rowData':[{'values':[{'userEnteredValue':{'stringValue':'x'}}]}]}]}]}
        def read(v): return literal_page(v,'fixture',7,'R',4,2,1,2)
        self.assertEqual(read(x),[['x',''],['','']])
        for v in ({'formulaValue':'=1'},{'numberValue':1}, {'stringValue':'x','numberValue':1}):
            y=copy.deepcopy(x); y['sheets'][0]['data'][0]['rowData'][0]['values'][0]['userEnteredValue']=v
            with self.assertRaises(Refused): read(y)
        y=copy.deepcopy(x);y['sheets'][0]['data'][0]['rowData'][0]['values'][0]['note']=''
        with self.assertRaises(Refused): read(y)
        y=copy.deepcopy(x);y['sheets'][0]['data'][0]['startRow']=0
        with self.assertRaises(Refused): read(y)

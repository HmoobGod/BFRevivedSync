import csv
import tempfile
import unittest
from pathlib import Path
import companion_enrich as c

class Tests(unittest.TestCase):
    def setUp(self):
        self.index = {'UNITS': {'1': ('Unit', 'Fire', '8')}, 'SPHERES': {'2': ('One', 'Status Boost', '5'), '3': ('Twin', 'Special', '5'), '4': ('Twin', 'Special', '5')}, 'ITEMS': {'5': ('One', '', '0')}}
    def row(self, cat, field, val, rec='observation-1', snap='s1', status='PROVISIONAL_FIELD'):
        return dict(zip(c.HEADER,[snap,'UNVERIFIED',cat,'1','PROVISIONAL_PARTIAL',rec,'1',field,val,'1','MY_SUMMONER_RENDERED_PROVISIONAL',status]))
    def run_rows(self,*rows):
        return list(c.enrich(rows,self.index,'5.6.110'))
    def test_id(self):
        self.assertEqual(self.run_rows(self.row('UNITS','catalog_unit_id','1'))[0][4:9],('EXPLICIT_CATALOG_ID','1','Unit','Fire','8'))
    def test_unique_name(self):
        self.assertEqual(self.run_rows(self.row('SPHERES','name','One'))[0][4:6],('UNIQUE_NAME_CANDIDATE','2'))
    def test_category(self):
        self.assertEqual(self.run_rows(self.row('ITEMS','name','One'))[0][5],'5')
    def test_ambiguous(self):
        self.assertEqual(self.run_rows(self.row('SPHERES','name','Twin'))[0][4:6],('AMBIGUOUS_NAME',''))
    def test_unknown_id_no_name_fallback(self):
        self.assertEqual(self.run_rows(self.row('SPHERES','catalog_item_id','99'),self.row('SPHERES','name','One'))[0][4:6],('UNMATCHED',''))
    def test_id_name_conflict(self):
        self.assertEqual(self.run_rows(self.row('SPHERES','catalog_item_id','2'),self.row('SPHERES','name','Twin'))[0][4:6],('CONFLICT',''))
    def test_duplicate_ids(self):
        self.assertEqual(self.run_rows(self.row('SPHERES','catalog_item_id','2'),self.row('SPHERES','catalog_item_id','3'))[0][4],'CONFLICT')
    def test_distinct_snapshots(self):
        self.assertEqual(len(self.run_rows(self.row('SPHERES','name','One'),self.row('SPHERES','name','One',snap='s2'))),2)
    def test_distinct_copies(self):
        self.assertEqual(len(self.run_rows(self.row('UNITS','catalog_unit_id','1'),self.row('UNITS','catalog_unit_id','1',rec='observation-2'))),2)
    def test_quantity_ignored(self):
        self.assertEqual(self.run_rows(self.row('SPHERES','quantity','3')),[])
    def test_label_ignored(self):
        self.assertEqual(self.run_rows(self.row('UNITS','rendered_entry_label','Unit',status='PROVISIONAL_LIST_LABEL')),[])
    def test_invalid_shape(self):
        with self.assertRaises(ValueError): self.run_rows({'category':'SPHERES'})
    def test_wrong_hash(self):
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)/'test.apk';p.write_bytes(b'not apk')
            with self.assertRaisesRegex(ValueError,'hash mismatch'): c.catalog(p)
    def test_nonprovisional_ignored(self):
        self.assertEqual(self.run_rows(self.row('SPHERES','name','One',status='HISTORICAL_FIELD')),[])

if __name__=='__main__': unittest.main()

import unittest
from dbb import CATALOG, validate_catalog, match_bundle
from dbb_bulk import join_sources, merged_catalog
from staged import Refused
from test_reader import fixture, manifest

class BulkTests(unittest.TestCase):
    def test_pinned_catalog(self):
        c=validate_catalog(merged_catalog(CATALOG))
        self.assertEqual(len(c),140)
        self.assertEqual(len({u for row in c for u in row[:2]}),180)
        self.assertEqual(sum(row[3]=='REVIVED_MISSING_EFFECTS_REPORTED' for row in c),2)

    def test_exact_omni_join(self):
        a=[dict(dbbId=1,dbbName='Pair',units=[dict(name='René'),dict(name='Hilda')])]
        b=[dict(id=1,name='Rene\u0301',rarity=8),dict(id=2,name='Hilda',rarity=8),dict(id=3,name='Hilda',rarity=7)]
        self.assertEqual(join_sources(a,b), ([(1,1,2,'Pair')],[]))
        b.append(dict(id=4,name='Hilda',rarity=8))
        self.assertEqual(join_sources(a,b),([], [1]))
        with self.assertRaises(Refused): join_sources(a+a,b)

    def test_new_pair_default(self):
        t=fixture()
        for name in ('Current roster','Unit builds'):
            t[name][1][1]='850858';t[name][2][1]='850808'
        p,g=manifest(t); report=match_bundle(p,p,g,t,synthetic=True)
        pair=next(x for x in report['pairs'] if x['dbb']=='Grandiose Finish')
        self.assertEqual(pair['ownership'],'BOTH_OWNED')
        self.assertEqual(pair['unlock'],'UNKNOWN')
        self.assertIsNone(pair['bond_level'])

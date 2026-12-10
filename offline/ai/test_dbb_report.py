import unittest
from dbb import CATALOG, validate_catalog, match_bundle
from dbb_report import capacity
from staged import Grid, Refused
from test_reader import fixture, manifest

class ReportTests(unittest.TestCase):
    def test_catalog(self):
        self.assertEqual(len(validate_catalog(CATALOG)),5)
        a,b,n,t,s=CATALOG[0]
        for bad in ([(a,a,n,t,s)],[(a,b,n,'UNLOCKED',s)],[(a,b,n,t,['http://example.org','https://example.org'])],[CATALOG[0],(b,a,n,t,s)]):
            with self.assertRaises(Refused): validate_catalog(bad)

    def test_blank_id_unknown(self):
        t=fixture()
        for name in ('Current roster','Unit builds'): t[name][1][1]=''
        p,g=manifest(t)
        self.assertEqual(match_bundle(p,p,g,t,synthetic=True)['unknown_unit_id_copies'],1)

    def test_large_duplicate_groups(self):
        t=fixture()
        for name in ('Current roster','Unit builds'):
            first,second=t[name][1:3]
            first[1]='820938';second[1]='820948'
            for i in range(3,2001):
                row=(first if i%2 else second).copy();row[0]=str(i);t[name].append(row)
        next(r for r in t['Metadata'] if r[0]=='membership_count')[1]='2000'
        p,g=manifest(t);r=match_bundle(p,p,g,t,synthetic=True)['pairs'][0]
        self.assertEqual(r['candidate_combinations'],1000000)
        self.assertEqual(sum(map(len,r['copy_ids'])),2000)

    def test_capacity(self):
        grids=[Grid(1,1000,9000,'other')]
        self.assertEqual(capacity(grids,[(1000,1001)])['decision'],'STOP_AND_REVIEW')
        self.assertEqual(capacity(grids,[(1000,1000)])['remaining'],0)
        with self.assertRaises(Refused):capacity(grids*2,[])
        with self.assertRaises(Refused):capacity(grids,[(1,-1)])

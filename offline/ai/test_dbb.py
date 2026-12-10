import unittest
from dbb import match_bundle
from staged import Refused
from test_reader import fixture, manifest, LONG

class DbbTests(unittest.TestCase):
    def setUp(self):
        self.t = fixture()
        self.set_units('820938', '820948')

    def set_units(self, a, b):
        for name in ('Current roster', 'Unit builds'):
            self.t[name][1][1] = a
            self.t[name][2][1] = b

    def report(self):
        p,g = manifest(self.t)
        return match_bundle(p,p,g,self.t,synthetic=True)

    def test_owned_pair_unknown_state(self):
        r = self.report(); p = r['pairs'][0]
        self.assertEqual(p['copy_ids'], [[LONG],['2']])
        self.assertEqual(p['ownership'], 'BOTH_OWNED')
        self.assertEqual(p['unlock'], 'UNKNOWN')
        self.assertIsNone(p['bond_level'])
        self.assertEqual(p['candidate_combinations'], 1)
        self.assertEqual(r['catalog_coverage'], 'PARTIAL')

    def test_duplicate_copies(self):
        for name in ('Current roster','Unit builds'):
            row = self.t[name][2].copy(); row[0] = '4'; self.t[name].append(row)
        next(r for r in self.t['Metadata'] if r[0]=='membership_count')[1]='3'
        p = self.report()['pairs'][0]
        self.assertEqual(p['copy_ids'][1], ['2','4'])
        self.assertEqual(p['candidate_combinations'], 2)

    def test_uncovered_not_ineligible(self):
        self.set_units('820937','820947')
        r=self.report(); self.assertEqual(r['pairs'],[]); self.assertEqual(r['uncovered_current_copies'],2)

    def test_missing_partner(self):
        self.set_units('820938','123')
        p=self.report()['pairs'][0]
        self.assertEqual(p['ownership'],'PARTNER_NOT_IN_CURRENT_SNAPSHOT')
        self.assertEqual(p['candidate_combinations'],0)

    def test_missing_effects(self):
        self.set_units('860798','810908')
        p=self.report()['pairs'][0]
        self.assertEqual(p['evidence'],'REVIVED_MISSING_EFFECTS_REPORTED')
        self.assertEqual(p['recommendation'],'CHECK_SOURCE_AND_AVAILABILITY')

    def test_mismatch(self):
        self.t['Unit builds'][1][1]='820948'
        with self.assertRaises(Refused): self.report()

    def test_digest(self):
        p,g=manifest(self.t); self.t['Unit builds'][1][1]='820947'
        with self.assertRaises(Refused): match_bundle(p,p,g,self.t,synthetic=True)

    def test_historical_not_matched(self):
        self.set_units('820938','123')
        self.t['Unit details'].append(['3','unit_id','820948','HISTORICAL_LAST_RECORDED','8','fixture'])
        self.assertEqual(self.report()['pairs'][0]['copy_ids'][1],[])

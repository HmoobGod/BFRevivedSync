import json
import unittest
from capture_equipment import summarize
from capture_reader import _verify_capture
from staged import Refused
from test_capture_reader import fixture, raw


def sample(*units, at='1796710000000', scope='bulk-'+'a'*64):
    records=[('ACCOUNT','current',{'unit_box_used':str(len(units))})]
    records.extend(('UNITS',str(i),dict({'unit_id':str(i+100)},**u))
                   for i,u in enumerate(units,1))
    return _verify_capture(raw(fixture(scope,at,records)),collect=True)


def bond(n):
    return dict(dbb_unlocked='true',dbb_partner_copy_id=str(n))


class EquipmentTest(unittest.TestCase):
    def test_flags_are_not_unlocks(self):
        result=summarize(sample(dict(dual_bb='true'),dict(unit_id='101',dual_bb='false')))
        self.assertEqual(result['mixed_flag_species'],1)
        self.assertEqual(result['unlock_counts'],{'unknown':2})
        self.assertEqual(result['explicit_bond_pairs'],0)

    def test_bonds(self):
        for b in ({},bond(1)):
            self.assertEqual(summarize(sample(bond(2),b))['explicit_bond_pairs'],1)

    def test_reject_conflicts(self):
        for rows in [(bond(3),{}),(bond(2),dict(dbb_unlocked='false')),
                     (bond(2),bond(3),{}),(bond(1),{}),(bond(2),dict(unit_id='101'))]:
            with self.assertRaises(Refused): summarize(sample(*rows))

    def test_privacy_and_partial(self):
        prior=sample(dict(name='Private',elgif_id='7654321'),dict(dual_bb='false'))
        result=summarize(sample({},dict(unit_id='999',dual_bb='true'),at='1796710000001'),prior)
        delta=result['comparison']
        self.assertEqual(delta['elgif_id'],{'missing_later':1})
        self.assertEqual(delta['same_species'],1)
        self.assertNotRegex(json.dumps(result),'Private|7654321|bulk-')

    def test_guard(self):
        now=sample({})
        for old in (now,sample({},scope='bulk-'+'b'*64,at='1796700000000')):
            with self.assertRaises(Refused): summarize(now,old)
        with self.assertRaises(Refused): summarize(sample({},scope='UNVERIFIED'))

    def test_count_equipment(self):
        r=summarize(sample(dict(elgif_id='7'),dict(elgif_id='7'),{}))
        self.assertEqual((r['copies_with_elgif_id'],r['distinct_elgif_ids']),(2,1))

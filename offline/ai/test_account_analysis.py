from copy import deepcopy
import unittest

from account_analysis import brief, equipment
from hybrid_audit import audit
from hybrid_sheet import plan
from staged import Refused


class Analysis(unittest.TestCase):
    def setUp(self):
        self.records={
            ('ACCOUNT','bulk-current'):{'active_squad':'1','gems':'4'},
            ('UNITS','bulk-1'):{'unit_id':'9','name':'A','sphere_by_slot':'2,3'},
            ('SPHERES','bulk-2'):{'owned':'2','stock':'1','worn':'1','name':'B'},
            ('ITEMS','bulk-3'):{'owned':'1','stock':'0','worn':'1'},
            ('SQUADS','bulk-1-1'):{'deck_type':'1','number':'1','slot_1_copy_id':'1'}}
        self.a=({'file_sha256':'a','observed_at':'1'},'same',deepcopy(self.records))
        _,rows=plan(None,self.a,[],100)
        _,self.old=audit(self.a,rows,'latest','one',(1,1,1),200)

    def compare(self):
        b=({'file_sha256':'b','observed_at':'2'},'same',self.records)
        _,rows=plan(self.a,b,self.old.rows,200)
        _,new=audit(b,rows,'latest','two',(2,2,2),300,self.old)
        return brief(self.old,new)

    def test_duplicate_and_squad(self):
        for copy in ('bulk-4','bulk-5'):
            self.records['UNITS',copy]={'unit_id':'9','name':'A','sphere_by_slot':'empty'}
        self.records['ACCOUNT','bulk-current'].update(active_squad='8',gems='6')
        v=self.compare()
        self.assertEqual(v['newly_observed'][0]['copies'],['bulk-4','bulk-5'])
        self.assertEqual(v['squad_switch'],('1','8'))
        self.assertEqual(v['account_delta'],{'gems':2})
        self.assertEqual(v['spheres']['bulk-2']['unassigned'],1)
        m=v['squads']['bulk-1-1']['members'][0]
        self.assertEqual(m['copy'],'bulk-1')
        self.assertEqual(m['spheres'][1]['source'],'ITEMS')
        self.assertIsNone(m['spheres'][1]['name'])
        self.assertEqual(v['unresolved_spheres'][0]['item_worn'],'1')

    def test_incomplete(self):
        self.records['SQUADS','bulk-1-1']['slot_1_copy_id']='999'
        with self.assertRaises(Refused):
            self.compare()
        self.records['UNITS','bulk-1'].pop('sphere_by_slot')
        self.assertIsNone(equipment(self.records)[0]['bulk-2']['unassigned'])

    def test_equipment_mismatch(self):
        self.records['SPHERES','bulk-2']['worn']='2'
        self.assertIsNone(self.compare()['spheres']['bulk-2']['unassigned'])

    def test_unchanged(self):
        v=brief(self.old,self.old)
        self.assertEqual(v['newly_observed'],[])
        self.assertEqual(v['inventory_changes'],[])
        self.assertIsNone(v['squad_switch'])

    def test_revived_sphere(self):
        key='bulk-99000010'
        item=self.records['ITEMS',key]=dict(owned='1',stock='0',worn='1')
        self.records['UNITS','bulk-1']['sphere_by_slot']='2,99000010'
        inventory,slots,unknown=equipment(self.records)
        self.assertFalse(unknown)
        self.assertEqual(slots['bulk-1'][1]['name'],'iJoppe 30 Pro Max')
        self.assertEqual(inventory[key]['unassigned'],0)
        self.assertNotIn('name',item)
        item['name']='different'
        self.assertNotIn(key,equipment(self.records)[0])
        self.records['SPHERES',key]=dict(item,name='native')
        self.assertEqual(equipment(self.records)[1]['bulk-1'][1]['name'],'native')

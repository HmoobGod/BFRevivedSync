import unittest
from dbb_state import normalize, parse_recipes, GOLEMS, readiness, refresh_plan, HEADER
from staged import Refused
import test_roster_proof
from test_reader import manifest
from pathlib import Path

class DbbStateTests(unittest.TestCase):
    def setUp(self):
        self.owned={'1':'820938','2':'820948','3':'820948','4':'820938','5':'820948'}
        self.master=[dict(id='190501',unit_id_1='820938',unit_id_2='820948')]
        self.level=[dict(dbb_id='190501',main_unit_id='820938',bond_level=4)]
    def test_open_bond_and_unknown(self):
        r=normalize(self.owned,[dict(user_unit_id='1',bonded_user_unit_id='2'),dict(user_unit_id='2',bonded_user_unit_id='1'),dict(user_unit_id='3',bonded_user_unit_id='')],self.level,self.master)
        self.assertEqual((r['1']['rank'],r['2']['partner'],r['3']['bond'],r['4']['slot']),(4,'1','UNBONDED','UNKNOWN'))
        self.assertEqual(normalize(self.owned,[],[],[])['1']['slot'],'UNKNOWN')
    def test_conflicts_and_duplicate_pair_rank(self):
        def e(a,b): return dict(user_unit_id=a,bonded_user_unit_id=b)
        for rows in ([e('1','2'),e('2','3')],[e('1','2'),e('2','')],[e('1','9')],[e('1','2'),e('1','2')]):
            with self.assertRaises(Refused): normalize(self.owned,rows,self.level,self.master)
        r=normalize(self.owned,[e('1','2'),e('4','5')],self.level,self.master)
        self.assertIsNone(r['1']['rank']); self.assertIsNone(r['4']['rank'])
    def test_recipe_and_golems(self):
        self.assertEqual(len(GOLEMS),18); self.assertEqual(GOLEMS['87202601'],('water',1))
        x=dict(id='2',element_pair='22',lv=2,zel=1500000,karma=500000,material_type='UNIT:ITEM',material_id='87202601:800908',material_count='1:25')
        self.assertEqual(parse_recipes([x])['22',2]['materials'][1],('ITEM','800908',25))
        with self.assertRaises(Refused): parse_recipes([dict(x,material_count='1')])
    def test_refresh_preserves_manual_evidence(self):
        f=test_roster_proof.RosterProofTests(); f.setUp(); rows=[HEADER]
        for line in Path(__file__).with_name('dbb_bulk.tsv').read_text().splitlines():
            k,a,b,name=line.split('\t'); rows.append(['A',a,0,'B',b,0,'Neither owned',name,'Owner report','Unknown','Unknown','Unknown',k,'old','manual'])
        edits=refresh_plan(f.p,f.p,f.t['Current roster'],f.t['Metadata'],rows,synthetic=True)
        self.assertTrue(edits); self.assertTrue(all(x['column'] in (3,6,7,14) for x in edits))
        rows[1][12]='wrong'
        with self.assertRaises(Refused): refresh_plan(f.p,f.p,f.t['Current roster'],f.t['Metadata'],rows,synthetic=True)

    def test_readiness_exact_build_proof(self):
        f=test_roster_proof.RosterProofTests(); f.setUp()
        f.t['Unit builds']=[['copy_id','unit_id','rarity','level','max_level','sbb_level','element'],['1','820938','8','150','150','10','water'],['2','820948','8','149','150','10','water']]
        f.p,_=manifest(f.t)
        result=readiness(f.p,f.p,f.t['Current roster'],f.t['Metadata'],f.t['Unit builds'],synthetic=True)
        self.assertEqual([r['prerequisites'] for r in result['candidates']],['MEETS_RECORDED_PREREQUISITES','RECORDED_PREREQUISITES_NOT_MET'])
        f.t['Unit builds'][1][3]='149'
        with self.assertRaises(Refused): readiness(f.p,f.p,f.t['Current roster'],f.t['Metadata'],f.t['Unit builds'],synthetic=True)

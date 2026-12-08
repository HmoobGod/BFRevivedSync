import unittest
from staged import Grid, Refused, digest, encode
from reader import verify_bundle

LONG = '12345678901234567890123456789012'


def fixture():
    tables = {
        'Current roster': [['copy_id','unit_id','name','membership'], [LONG,'123','Example','Current'], ['2','123','Example','Current']],
        'Unit builds': [['copy_id','unit_id','name'], [LONG,'123','Example'], ['2','123','Example']],
        'Unit details': [['copy_id','field','value','state','recorded_at','source'], [LONG,'level','150','LAST_RECORDED','10','fixture'], ['3','level','149','HISTORICAL_LAST_RECORDED','8','fixture']],
        'Equipment': [['copy_id','slot','state','assignment_recorded_at'], [LONG,'1','UNKNOWN','']],
        'Squads': [['copy_id','position','slot_state','leader_state'], [LONG,'1','LAST_RECORDED','UNKNOWN']],
        'Sphere availability': [['sphere_id','available_now','availability_state'], ['4','','UNKNOWN']],
        'Sphere catalog': [['sphere_id','field','value']],
        'Metadata': [['key','value'], ['comparison_status','OFFLINE_FINAL_COMPARISON_MATCH'], ['ledger_revision','221'], ['final_revision','221'], ['membership_count','2'], ['membership_sha256','b'*64], ['roster_sha256','c'*64]],
    }
    return tables


def manifest(tables, scope='OFFLINE_SYNTHETIC_ONLY'):
    grids = [Grid(99,1,1,'pointer')]
    entries = []
    for i,(name,rows) in enumerate(sorted(tables.items())):
        # Incremental v2 manifests may retain a grid from an older generation.
        g = Grid(100+i,len(rows),len(rows[0]),'stage:old' if i==0 else 'stage:new')
        grids.append(g)
        entries.append(dict(name=name,sheetId=g.id,rows=g.rows,cols=g.cols,owner=g.owner,sha256=digest(encode(rows))))
    p = dict(schema='bf-ai-stage-v2',generation='new',source_revision=221,source_sha256='a'*64,membership_sha256='b'*64,roster_sha256='c'*64,proof_scope=scope,tables=entries)
    return encode(p).decode(), grids


class ReaderTests(unittest.TestCase):
    def setUp(self):
        self.tables=fixture(); self.p,self.grids=manifest(self.tables)
    def verify(self): return verify_bundle(self.p,self.p,self.grids,self.tables,synthetic=True)
    def test_duplicates_and_history(self):
        inventory=self.verify()
        self.assertEqual({x['copy_id'] for x in inventory.find('example')},{LONG,'2'})
        self.assertEqual(inventory.copy(LONG)['details'][0]['value'],'150')
        self.assertIsNone(inventory.copy('3')['current_build'])
        self.assertEqual(inventory.copy('3')['details'][0]['state'],'HISTORICAL_LAST_RECORDED')
        self.assertEqual(inventory.copy('2')['equipment_and_squad_coverage'],'NOT_COMPLETE')
        self.assertEqual(inventory.sphere('4')[0]['availability_state'],'UNKNOWN')
        with self.assertRaises(Refused): inventory.copy(int(LONG))
    def test_scope(self):
        with self.assertRaises(Refused): verify_bundle(self.p,self.p,self.grids,self.tables)
    def test_pointer_moved(self):
        with self.assertRaises(Refused): verify_bundle(self.p,self.p+' ',self.grids,self.tables,synthetic=True)
    def test_data_changed(self):
        self.tables['Unit details'][1][2]='151'
        with self.assertRaises(Refused): self.verify()
    def test_bad_owner(self):
        g=self.grids[1]; self.grids[1]=Grid(g.id,g.rows,g.cols,'manual')
        with self.assertRaises(Refused): self.verify()
    def test_membership_conflict(self):
        self.tables['Unit builds'][2][0]=LONG; self.p,self.grids=manifest(self.tables)
        with self.assertRaises(Refused): self.verify()
    def test_unjustified_availability(self):
        self.tables['Sphere availability'][1][1:] = ['3','AVAILABLE']; self.p,self.grids=manifest(self.tables)
        with self.assertRaises(Refused): self.verify()
    def test_duplicate_pointer_key(self):
        self.p=self.p.replace('"generation":"new"','"generation":"old","generation":"new"')
        with self.assertRaises(Refused): self.verify()
    def test_nonliteral(self):
        self.tables['Unit builds'][1][0]=1; self.p,self.grids=manifest(self.tables)
        with self.assertRaises(Refused): self.verify()

if __name__=='__main__': unittest.main()

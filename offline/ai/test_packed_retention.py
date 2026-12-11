"""Fictional multi-generation reuse; no live Sheets access."""
import copy,json,unittest
from staged import Refused,Grid,digest,encode
from test_reader import fixture,manifest,LONG
from test_packed_publication import advance,PackedRowBook,Journal
from packed_publication import plan_packed,publish_packed
from packed_retention import Archive,Observation,review

class RetentionReuseTests(unittest.TestCase):
    def setUp(self):
        old=fixture();ptr,g=manifest(old)
        a=advance(old,330);a['Unit details'][1][2]='151'
        p,_=plan_packed(ptr,ptr,g,old,a,generation='first',source='d'*64,revision=330,synthetic=True)
        b=PackedRowBook(p,ptr,old);publish_packed(p,b,Journal());first=p.pointer.rows[0][0]
        grids,tables,physical=b.packed_observation(first)
        self.archive=Archive(first,digest(first.encode()),tuple(grids),copy.deepcopy(tables),copy.deepcopy(physical))
        self.first_physical=json.loads(first)['packed_details']['sheetId']
        target=advance(a,340);target['Unit details'][1][2]='152'
        q,_=plan_packed(first,first,grids,tables,target,generation='second',source='e'*64,revision=340,synthetic=True,old_packed=physical)
        b.p=q;b.rev=q.revision;b.grids=q.grids;b.old_ids=set(b.data)-{q.pointer.sheet};publish_packed(q,b,Journal())
        self.ptr=q.pointer.rows[0][0];self.grids,self.direct,self.physical=b.packed_observation(self.ptr);self.b=b
        self.target=advance(a,350);self.pending=();self.obs_calls=0;self.reads=[]
    def observe(self):
        self.obs_calls+=1;return Observation(self.ptr,350,tuple(self.grids),self.pending)
    def read(self,g):
        self.reads.append(g.id);return iter(self.b.data[g.id])
    def review(self,**kwargs):
        return review(self.observe,self.read,self.direct,packed=self.physical,archives=(self.archive,),synthetic=True,**kwargs)
    def plan(self,archives=True):
        return plan_packed(self.ptr,self.ptr,self.grids,self.direct,self.target,generation='third',source='f'*64,revision=350,synthetic=True,old_packed=self.physical,archives=(self.archive,) if archives else (),observe=self.observe,read_grid=self.read)
    def test_reuses_exact_inactive_data_without_deletion(self):
        baseline,bs=self.plan(False);p,stats=self.plan();self.assertLess(stats['added'],bs['added']);self.assertEqual(stats['historical_reused_grids'],1);self.assertGreater(stats['historical_reused_cells'],0)
        self.assertEqual(json.loads(p.pointer.rows[0][0])['packed_details']['sheetId'],self.first_physical)
        self.assertTrue(set(self.grids)<=set(p.grids));self.assertNotIn(self.first_physical,{c.sheet for c in p.chunks})
        self.b.p=p;self.b.rev=p.revision;self.b.grids=p.grids;self.b.old_ids=set(self.b.data)-{p.pointer.sheet};publish_packed(p,self.b,Journal())
        print('R153 exact inactive reuse cells saved:',bs['added']-stats['added'])
    def test_current_mutation_or_partial_read_refuses(self):
        self.b.data[self.first_physical][1][2]+='x'
        with self.assertRaisesRegex(Refused,'inactive current content differs'):self.plan()
        self.b.data[self.first_physical][1][2]=self.archive.packed[1][2]
        with self.assertRaisesRegex(Refused,'literal coverage'):review(self.observe,lambda g:iter(self.b.data[g.id][:-1]),self.direct,packed=self.physical,archives=(self.archive,),synthetic=True)
    def test_pending_unknown_and_pending_grid_protected(self):
        self.pending=None;r=self.review();self.assertFalse(r['pending_known']);self.assertFalse(r['matches']);self.assertFalse(r['delete_authorized']);self.assertEqual(self.reads,[])
        self.pending=(self.first_physical,);r=self.review();self.assertIn(self.first_physical,r['protected_ids']);self.assertNotIn(self.first_physical,{x['sheetId'] for x in r['matches']})
        self.assertEqual(self.plan()[1]['historical_reused_grids'],0)
    def test_pointer_and_layout_observation_must_stay_stable(self):
        def moved():
            a=self.observe();return Observation(a.pointer,a.revision+(self.obs_calls>1),a.grids,a.pending)
        with self.assertRaisesRegex(Refused,'observation moved'):review(moved,self.read,self.direct,packed=self.physical,archives=(self.archive,),synthetic=True)
    def test_archive_receipt_and_scope(self):
        a=self.archive;bad=Archive(a.pointer,'f'*64,a.grids,a.tables,a.packed)
        with self.assertRaisesRegex(Refused,'historical pointer receipt'):review(self.observe,self.read,self.direct,packed=self.physical,archives=(bad,),synthetic=True)
        with self.assertRaises(Refused):review(self.observe,self.read,self.direct,packed=self.physical,archives=(a,))
    def test_changed_owner_excludes_grid(self):
        self.grids=tuple(Grid(g.id,g.rows,g.cols,'manual') if g.id==self.first_physical else g for g in self.grids)
        r=self.review();self.assertNotIn(self.first_physical,{x['sheetId'] for x in r['matches']});self.assertFalse(r['write_authorized'])
    def test_reuse_is_rechecked_before_pointer(self):
        p,_=self.plan();self.b.p=p;self.b.rev=p.revision;self.b.grids=p.grids;self.b.old_ids=set(self.b.data)-{p.pointer.sheet}
        self.b.data[self.first_physical][1][2]+='x'
        with self.assertRaises(Refused):publish_packed(p,self.b,Journal())
        self.assertEqual(self.b.data[p.pointer.sheet],[[self.ptr]])

if __name__=='__main__':unittest.main()

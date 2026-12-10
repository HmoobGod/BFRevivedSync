import copy
import unittest
from staged import Refused, encode, digest, BOOK_CELLS
from detail_overlay import HEADER,plan,restore,pending_status

def row(i,v): return [str(i),'level',v,'LAST_RECORDED','123','fixture']

class OverlayTests(unittest.TestCase):
    def setUp(self):
        self.base=[HEADER.copy(),row(1,'10'),row(2,'20'),row(3,'30')]
        self.target=[HEADER.copy(),row(3,'30'),row(1,'11'),row(4,'40')]
        self.kw=dict(base_sha=digest(encode(self.base)),pointer_sha='a'*64,source_sha='b'*64,revision=12,allocated=1000)
    def make(self): return plan(self.base,self.target,**self.kw)
    def restore(self,p,**kw):
        args=dict(expected_fingerprint=p['fingerprint'],expected_pointer_sha='a'*64,expected_source_sha='b'*64,expected_revision=12);args.update(kw)
        return restore(self.base,p,**args)
    def test_exact_order_insert_remove_update(self):
        p=self.make();self.assertEqual(self.restore(p),self.target);self.assertEqual(p['manifest']['reused_groups'],1)
    def test_unchanged_and_empty_patch(self):
        p=plan(self.base,self.base,**self.kw);self.assertEqual(p['manifest']['patch_rows'],0);self.assertEqual(self.restore(p),self.base)
    def test_budget(self):
        self.kw['allocated']=BOOK_CELLS-1
        with self.assertRaises(Refused): self.make()
    def test_changed_source_pointer_base(self):
        p=self.make()
        for k,v in [('expected_source_sha','c'*64),('expected_pointer_sha','c'*64),('expected_revision',13)]:
            with self.assertRaises(Refused): self.restore(p,**{k:v})
        self.base[1][2]='changed'
        with self.assertRaises(Refused): self.restore(p)
    def test_index_patch_and_manifest_tamper(self):
        p=self.make()
        for key in ('index','patch','manifest'):
            q=copy.deepcopy(p)
            if key=='manifest':q[key]['rows']+=1
            else:q[key][1][0]='changed'
            with self.assertRaises(Refused):self.restore(q)
    def test_duplicate_noncontiguous_copy_group(self):
        self.target.append(row(3,'30'))
        with self.assertRaises(Refused): self.make()
    def test_pending_read_only(self):
        p=self.make(); opts=dict(pointer_matches=True,source_matches=True,ownership_matches=True)
        self.assertEqual(pending_status(p,p['index'],p['patch'],**opts),'EXACT_STAGED_REVIEW_ONLY')
        self.assertEqual(pending_status(p,None,None,**opts),'NO_STAGED_DATA_REVIEW_ONLY')
        self.assertEqual(pending_status(p,p['index'],None,**opts),'REFUSE_PARTIAL_OR_CONFLICTING_STAGE')
        opts['pointer_matches']=False
        self.assertEqual(pending_status(p,p['index'],p['patch'],**opts),'REFUSE_CHANGED_CONTEXT')

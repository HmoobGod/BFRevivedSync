import copy
import unittest
import test_stream_overlay
from stream_overlay import receipt
from compact_overlay import advance,unpack
from staged import digest,encode,Refused

class CompactTests(unittest.TestCase):
    def setUp(self):
        self.f=test_stream_overlay.StreamingTests();self.f.setUp();self.addCleanup(self.f.doCleanups)
    def step(self,old,paths,rows,name,a,b):
        f=self.f;return advance(old,paths,receipt(old),f.write(name+'target',rows),digest(encode(rows)),f.dir/name,name,old_context=a,new_context=b)
    def test_roundtrip_reuse(self):
        f=self.f;s,p,m=self.step(f.old,f.paths,f.a,'p1',f.c1,f.c2)
        self.assertEqual(len(s['spans']),1);self.assertEqual(m['added_cells'],17)
        t,q,n=self.step(s,p,f.a,'p2',f.c2,f.c3)
        self.assertEqual(n['added_cells'],1);self.assertTrue(n['index_reused']);self.assertTrue(n['sources_reused'])
        self.assertEqual(unpack(t,q,receipt(t),pointer=f.c3[0],source=f.c3[1],revision=3)['refs'],f.old['refs'])
    def test_changed_and_tamper(self):
        f=self.f;a=copy.deepcopy(f.a);a[1][2]='9';s,p,m=self.step(f.old,f.paths,a,'p1',f.c1,f.c2)
        self.assertEqual(m['patch_rows'],1);self.assertEqual(len(s['spans']),3)
        for key in ('receipt','span','context'):
            t=copy.deepcopy(s);r=receipt(t);c=f.c2.copy()
            if key=='receipt':r='f'*64
            elif key=='span':t['spans'][0][3]='f'*64;r=receipt(t)
            else:c[0]='f'*64
            with self.assertRaises(Refused):unpack(t,p,r,pointer=c[0],source=c[1],revision=c[2])
    def test_chain(self):
        f=self.f;a=copy.deepcopy(f.a);a[1][2]='9';s,p,m=self.step(f.old,f.paths,a,'p1',f.c1,f.c2)
        a[2][2]='8';t,q,n=self.step(s,p,a,'p2',f.c2,f.c3)
        flat=unpack(t,q,receipt(t),pointer=f.c3[0],source=f.c3[1],revision=3)
        self.assertEqual({r[1] for r in flat['refs']},{'base','p1','p2'})
        self.assertEqual(flat['target_sha256'],digest(encode(a)))

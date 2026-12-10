import tempfile, unittest, copy, io
from pathlib import Path
from staged import Refused, digest, encode, BOOK_CELLS
from stream_overlay import HEADER, base_state, next_state, verify, receipt, arm_intent, review_intent

class StreamingTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup);self.dir=Path(self.tmp.name)
        self.a=[HEADER,['1','level','1','LAST','1','x'],['2','level','2','LAST','1','x']]
        self.c1=['a'*64,'b'*64,1];self.c2=['c'*64,'d'*64,2];self.c3=['e'*64,'f'*64,3]
        self.base=self.write('base',self.a);self.old=base_state(self.base,digest(encode(self.a)),1000,pointer=self.c1[0],source=self.c1[1],revision=1);self.paths={'base':self.base}
    def write(self,name,rows):
        p=self.dir/name;p.write_bytes(b''.join(encode(r)+b'\n' for r in rows));return p
    def step(self,old,paths,rows,name,c1,c2,**kw):
        return next_state(old,paths,receipt(old),self.write(name+'target',rows),digest(encode(rows)),self.dir/name,name,old_context=c1,new_context=c2,**kw)
    def test_chain_flatten_and_exact(self):
        a=copy.deepcopy(self.a);a[1][2]='9';s,p,m=self.step(self.old,self.paths,a,'p1',self.c1,self.c2)
        b=copy.deepcopy(a);b[2][2]='8';b[1],b[2]=b[2],b[1];t,q,n=self.step(s,p,b,'p2',self.c2,self.c3)
        out=io.BytesIO();verify(t,q,receipt(t),pointer=self.c3[0],source=self.c3[1],revision=3,output=out)
        self.assertEqual(out.getvalue(),b''.join(encode(r)+b'\n' for r in b));self.assertEqual({r[1] for r in t['refs']},{'base','p1','p2'});self.assertEqual(t['allocated'],s['allocated']+n['added_cells'])
    def test_unchanged_no_patch(self):
        s,p,m=self.step(self.old,self.paths,self.a,'p1',self.c1,self.c2);self.assertEqual(m['patch_rows'],0);self.assertFalse((self.dir/'p1').exists());self.assertEqual(p,self.paths)
    def test_cap_and_no_overwrite(self):
        self.old['allocated']=BOOK_CELLS-1
        with self.assertRaises(Refused):self.step(self.old,self.paths,self.a,'p1',self.c1,self.c2)
        self.assertFalse((self.dir/'p1').exists());self.old['allocated']=1000;(self.dir/'p1').write_bytes(b'old')
        with self.assertRaises(FileExistsError):self.step(self.old,self.paths,self.a,'p1',self.c1,self.c2)
        self.assertEqual((self.dir/'p1').read_bytes(),b'old')
    def test_context_and_tamper(self):
        with self.assertRaises(Refused):verify(self.old,self.paths,receipt(self.old),pointer=self.c2[0],source=self.c1[1],revision=1)
        self.base.write_bytes(b'[]\n')
        with self.assertRaises(Refused):verify(self.old,self.paths,receipt(self.old),pointer=self.c1[0],source=self.c1[1],revision=1)
    def test_bad_target_duplicate(self):
        with self.assertRaises(Refused):self.step(self.old,self.paths,self.a+[self.a[1]],'p1',self.c1,self.c2)
    def test_durable_intent(self):
        a=copy.deepcopy(self.a);a[1][2]='9';s,p,m=self.step(self.old,self.paths,a,'p1',self.c1,self.c2)
        j=self.dir/'intent';sha=arm_intent(j,receipt(self.old),s,expected=receipt(s));kw=dict(old_receipt=receipt(self.old),pointer=self.c2[0],source=self.c2[1],revision=2)
        self.assertEqual(review_intent(j,sha,s,p,**kw),'EXACT_LOCAL_STAGE_REVIEW_ONLY')
        with self.assertRaises(FileExistsError):arm_intent(j,receipt(self.old),s,expected=receipt(s))
        with self.assertRaises(Refused):review_intent(j,sha,s,{'base':self.base},**kw)
        j.write_bytes(b'{')
        with self.assertRaises(Refused):review_intent(j,sha,s,p,**kw)

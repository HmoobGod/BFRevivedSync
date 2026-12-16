"""Portable shadow stage tests; no private account data or network."""
import unittest
from test_grouped_verify import fixture
from staged import encode,digest,Refused
from shadow_stage import prepare,finish,verified_mapping

class ShadowStage(unittest.TestCase):
    def setUp(self):
        self.m,self.data,tables=fixture();self.raw=encode(self.m);self.sha=digest(self.raw);self.trusted={k:digest(encode(v)) for k,v in tables.items()}
        self.ids={f:f'fixture_object_{i:05d}' for i,f in enumerate(sorted(self.data))};self.remote={self.ids[f]:b for f,b in self.data.items()}
        self.prefix=dict(list(self.ids.items())[:2])
    def local(self,f,n):return self.data.get(f,b'')
    def read(self,f,n):return self.remote.get(f,b'')
    def plan(self,mapping):return prepare(self.raw,self.sha,1,self.trusted,self.local,mapping,self.read)
    def complete(self,mapping):return finish(self.raw,self.sha,1,self.trusted,mapping,self.read)
    def test_resume_exact(self):
        p=self.plan(self.prefix);self.assertEqual(len(p['missing']),len(self.data)-2);self.assertFalse(p['write_authorized']);self.assertEqual(p,self.plan(self.prefix));self.assertEqual(self.plan(self.ids)['missing'],[])
        w=self.complete(self.ids);self.assertEqual(w,self.complete(self.ids));self.assertEqual(verified_mapping(w,digest(w),self.raw,self.sha,1,self.trusted,self.read),self.ids)
    def test_incomplete(self):
        with self.assertRaises(Refused):self.complete(self.prefix)
    def test_corrupt_reuse(self):
        f=next(iter(self.prefix.values()));self.remote[f]=b'wrong'
        with self.assertRaises(Refused):self.plan(self.prefix)
        with self.assertRaises(Refused):self.complete(self.ids)
    def test_duplicate_ids(self):
        d=dict(self.ids);keys=list(d);d[keys[0]]=d[keys[1]]
        with self.assertRaises(Refused):self.plan(d)
    def test_unexpected_key(self):
        d=dict(self.prefix);d['../wrong']='fixture_object_extra'
        with self.assertRaises(Refused):self.plan(d)
    def test_source_corruption(self):
        f=next(iter(self.data));self.data[f]=b'wrong'
        with self.assertRaises(Refused):self.plan({})
    def test_wrong_pin(self):
        w=self.complete(self.ids)
        with self.assertRaises(Refused):verified_mapping(w,'0'*64,self.raw,self.sha,1,self.trusted,self.read)
    def test_remote_lost(self):
        del self.remote[next(iter(self.remote))]
        with self.assertRaises(Refused):self.complete(self.ids)
    def test_unknown_live_scope(self):
        import json
        w=json.loads(self.complete(self.ids));w['freshness_verified']=True;b=encode(w)
        with self.assertRaises(Refused):verified_mapping(b,digest(b),self.raw,self.sha,1,self.trusted,self.read)

if __name__=='__main__':unittest.main()

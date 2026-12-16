import json, unittest
from test_classified_changes import fields,members,observe,HEADER,seed_reviewed
from category_extension import build,verify
from staged import digest,Refused

class CategoryTests(unittest.TestCase):
    def setUp(self):
        self.rows=fields(100,'ACCOUNT','current',{'gems':'42','zel':'1000','energy_now':'24'})+fields(100,'ITEMS','2',{'owned':'4','name':'Fixture'})+members(100,['1'])
    def make(self,extra=(),revision=10):
        rows=self.rows+list(extra)
        c=seed_reviewed(observe(rows,revision),[HEADER]+rows)
        m,o=build(c,c.sha256,'a'*64)
        return c,m,o
    def observations(self,m,o):
        return {k:json.loads(o[v])['observation'] for k,v in json.loads(m)['refs'].items()}
    def test_literal_parity(self):
        c,m,o=self.make()
        expected={'ACCOUNT/bulk-current/gems':'42','ACCOUNT/bulk-current/zel':'1000','ACCOUNT/bulk-current/energy_now':'24','ITEMS/bulk-2/owned':'4','ITEMS/bulk-2/name':'Fixture'}
        self.assertEqual(self.observations(m,o),{k:dict(value=v,recorded_at='100',state='LAST_RECORDED') for k,v in expected.items()})
        self.assertEqual(verify(m,digest(m),o,c,c.sha256,'a'*64)['fields'],5)
    def test_incremental(self):
        _,m,o=self.make()
        _,m2,o2=self.make(fields(101,'ITEMS','2',{'owned':'8'}),11)
        self.assertEqual(len(set(o2)-set(o)),1)
        self.assertEqual(len(set(o2)&set(o)),4)
        self.assertEqual(self.observations(m2,o2)['ACCOUNT/bulk-current/gems']['value'],'42')
        self.assertIsNone(json.loads(m2)['confirmed_removals'])
    def test_unknown(self):
        _,m,o=self.make(fields(101,'ITEMS','2',{'owned':'bad'}),11)
        self.assertEqual(self.observations(m,o)['ITEMS/bulk-2/owned'],dict(value=None,recorded_at='101',state='UNVERIFIED'))
    def test_corruption(self):
        c,m,o=self.make()
        with self.assertRaises(Refused):verify(m,'0'*64,o,c,c.sha256,'a'*64)
        bad=dict(o);bad[next(iter(bad))]=b'wrong'
        with self.assertRaises(Refused):verify(m,digest(m),bad,c,c.sha256,'a'*64)
    def test_determinism(self):
        self.assertEqual(self.make()[1:],self.make()[1:])

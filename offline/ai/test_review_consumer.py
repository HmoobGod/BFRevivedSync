import tempfile,unittest
from pathlib import Path
from unittest.mock import patch
from review_consumer import GoogleReadOnly,ReviewConsumer,CELL_FIELDS,MAX_RESPONSE
from test_classified_changes import fields,members
from test_native_change_reader import Fixture,LEDGER
from test_change_reader import T
from ledger_archive import HEADER
from staged import Refused

class ConsumerTest(unittest.TestCase):
    def setUp(self):
        self.base=fields(100,'UNITS','1',{'level':'150'})+members(100,['1']);self.f=Fixture(self.base,10)
        self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup);self.path=Path(self.tmp.name)/'cursor'
    def bootstrap(self):
        c=ReviewConsumer(self.f.reader(),self.path);a=c.reader.observe();c.bootstrap(a,[HEADER]+self.base,explicit=True);return c
    def test_preview_ack_and_restart(self):
        c=self.bootstrap();before=self.path.read_bytes();f=Fixture(self.base+fields(101,'UNITS','1',{'level':'151'}),11);c=ReviewConsumer(f.reader(),self.path)
        p=c.preview();self.assertEqual(p['report']['changes'][0]['new']['value'],'151');self.assertEqual(self.path.read_bytes(),before);self.assertEqual(sum(LEDGER in x for x in f.calls),1)
        with self.assertRaises(Refused):c.acknowledge(p['review_sha256'])
        with self.assertRaises(Refused):c.acknowledge('wrong',explicit=True)
        c.acknowledge(p['review_sha256'],explicit=True);self.assertNotEqual(self.path.read_bytes(),before)
        f.calls.clear();c=ReviewConsumer(f.reader(),self.path);self.assertEqual(c.preview()['report']['changes'],[]);self.assertFalse(any(LEDGER in x for x in f.calls))
    def test_failed_preview_invalidates_pending(self):
        c=self.bootstrap();p=c.preview();self.f.rev='bad'
        with self.assertRaises(Refused):c.preview()
        with self.assertRaises(Refused):c.acknowledge(p['review_sha256'],explicit=True)
    def test_bootstrap_explicit_and_stable(self):
        c=ReviewConsumer(self.f.reader(),self.path);a=c.reader.observe()
        with self.assertRaises(Refused):c.bootstrap(a,[HEADER]+self.base)
        self.f.rev+=1
        with self.assertRaises(Refused):c.bootstrap(a,[HEADER]+self.base,explicit=True)
        self.assertFalse(self.path.exists())
    def test_concurrent_stale_review(self):
        c=self.bootstrap();f=Fixture(self.base+fields(101,'UNITS','1',{'level':'151'}),11);a=ReviewConsumer(f.reader(),self.path);b=ReviewConsumer(f.reader(),self.path);x=a.preview();y=b.preview();a.acknowledge(x['review_sha256'],explicit=True)
        with self.assertRaises(Refused):b.acknowledge(y['review_sha256'],explicit=True)
    def test_rest_contract(self):
        g=GoogleReadOnly(T,lambda:'fixture-token');self.assertEqual(CELL_FIELDS.count('('),CELL_FIELDS.count(')'))
        with patch.object(g,'_get',return_value={'id':T,'version':'12'}) as get:
            self.assertEqual(g.revision(),12);self.assertEqual(get.call_args.args[1],{'fields':'id,version'})
        with patch.object(g,'_get',return_value={'id':T,'version':12}):
            with self.assertRaises(Refused):g.revision()
        with patch.object(g,'_get',return_value={}) as get:
            g.cells("'Ledger'!A2:L3");self.assertEqual(get.call_args.args[1]['fields'],CELL_FIELDS);self.assertIn('sheets.googleapis.com',get.call_args.args[0])
    def test_get_only_and_response_cap(self):
        g=GoogleReadOnly(T,lambda:'fixture-token')
        class Response:
            status=200
            def __enter__(self):return self
            def __exit__(self,*args):pass
            def read(self,n):return b'{}'
        with patch.object(g._opener,'open',return_value=Response()) as op:
            g.metadata();r=op.call_args.args[0];self.assertEqual(r.get_method(),'GET');self.assertEqual(r.get_header('Authorization'),'Bearer fixture-token')
        with patch('review_consumer.MAX_RESPONSE',1),patch.object(g._opener,'open',return_value=Response()):
            with self.assertRaises(Refused):g.metadata()

if __name__=='__main__':unittest.main()

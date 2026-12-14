import copy
from dataclasses import replace
from pathlib import Path
import tempfile
import unittest
from change_reader import observe_anchor,verify_suffix,read_interval,ReviewCursor
from ledger_archive import HEADER,History
from staged import Grid,Refused
from test_reader import fixture,manifest

T='fictional-tracker-193'; S='bulk-'+'a'*64

def row(category='ACCOUNT',field='energy',value='25',scope=S):
    return ['observation',scope,category,'101','PROVISIONAL_PARTIAL','bulk-1','101',field,value,'101','MY_SUMMONER_BULK_PROFILE','PROVISIONAL_FIELD']

def snapshot(rows,revision):
    h=History();h.observe(HEADER)
    for r in rows: h.observe(r)
    t=fixture();m=t['Metadata'];m[2][1]=m[3][1]=str(revision)
    m.extend([['account_scope',S],['ledger_anchor_schema','bf-ordered-history-v1'],['ledger_row_count',str(h.count)],['ledger_history_sha256',h.chain.hex()]])
    p,g=manifest(t);import json
    from staged import encode
    p=json.loads(p);p['source_revision']=revision;p['generation']='fixture-'+str(revision);p=encode(p).decode()
    g.append(Grid(1,200000,12,'manual'))
    return p,g,m

def observe(rows,rev):
    p,g,m=snapshot(rows,rev);return observe_anchor(T,T,1,rev+1,p,g,m,synthetic=True)

class ChangeReaderTests(unittest.TestCase):
    def setUp(self):
        self.base=[row(value='24')];self.prior=observe(self.base,10)
        self.suffix=[row(value='25'),row('UNITS','sphere_by_slot','12,0'),row('ITEMS','quantity','8'),row('UNITS','level','150','bulk-'+'b'*64)]
        self.end=observe(self.base+self.suffix,11);self.positioned=list(enumerate(self.suffix,self.prior.rows+1))
    def test_account_equipment_quantity_exact(self):
        r=verify_suffix(self.prior,self.end,self.end,self.positioned)
        self.assertEqual(r['rows_read'],4);self.assertEqual([x['observation']['value'] for x in r['observations']],['25','12,0','8']);self.assertEqual(r['review_status'],'NOT_ACKNOWLEDGED')
    def test_no_append(self):
        r=verify_suffix(self.prior,self.prior,self.prior,[]);self.assertEqual(r['status'],'NO_LEDGER_APPEND');self.assertEqual(r['rows_read'],0)
    def test_suffix_refusals(self):
        for bad in (self.positioned[:-1],self.positioned[::-1],self.positioned+[(99,row())],[(i, row(value='999')) for i,_ in self.positioned]):
            with self.assertRaises(Refused): verify_suffix(self.prior,self.end,self.end,bad)
    def test_moving_endpoint(self):
        with self.assertRaises(Refused): verify_suffix(self.prior,self.end,replace(self.end,observed_revision=13),self.positioned)
    def test_earlier_edit(self):
        modified=observe([row(value='999')]+self.suffix,11)
        with self.assertRaises(Refused): verify_suffix(self.prior,modified,modified,self.positioned)
    def test_wrong_scope_tracker_and_regression(self):
        for bad in (replace(self.end,scope='bulk-'+'b'*64),replace(self.end,tracker='fictional-tracker-999'),replace(self.end,source_revision=9),replace(self.end,source_revision=10),replace(self.end,ledger_id=2),replace(self.end,proof_scope='FOREGROUND_CONFIRMED_LEDGER')):
            with self.assertRaises(Refused): verify_suffix(self.prior,bad,bad,self.positioned)
    def test_metadata_tamper_and_owner(self):
        p,g,m=snapshot(self.base,10);changed=copy.deepcopy(m);changed[-1][1]='0'*64
        with self.assertRaises(Refused): observe_anchor(T,T,1,11,p,g,changed,synthetic=True)
        bad=[replace(x,owner='manual') if x.owner.startswith('stage:') else x for x in g]
        with self.assertRaises(Refused): observe_anchor(T,T,1,11,p,bad,m,synthetic=True)
        with self.assertRaises(Refused): observe_anchor(T,T,1,11,p,g,m)
        with self.assertRaises(Refused): observe_anchor(T,'other',1,11,p,g,m,synthetic=True)
    def test_review_cursor(self):
        with tempfile.TemporaryDirectory() as tmp:
            path=Path(tmp)/'review.json';c=ReviewCursor(path)
            self.assertIsNone(c.load())
            with self.assertRaises(Refused): c.acknowledge(None,self.prior)
            c.acknowledge(None,self.prior,explicit=True)
            verify_suffix(c.load(),self.end,self.end,self.positioned)
            self.assertEqual(ReviewCursor(path).load(),self.prior)
            c.acknowledge(self.prior,self.end,explicit=True)
            self.assertEqual(ReviewCursor(path).load(),self.end)
            with self.assertRaises(Refused): c.acknowledge(self.prior,self.end,explicit=True)
            path.write_bytes(path.read_bytes().replace(b'fixture-11',b'fixture-12'))
            with self.assertRaises(Refused): c.load()
    def test_large_prefix_small_suffix(self):
        base=[row(value=str(i)) for i in range(177445)]
        prior=observe(base,20);end=observe(base+self.suffix,21)
        r=verify_suffix(prior,end,end,list(enumerate(self.suffix,prior.rows+1)))
        self.assertEqual(prior.rows,177446);self.assertEqual(r['rows_read'],4)
    def test_connector_order_and_bounds(self):
        suffix=[row(value=str(i)) for i in range(1201)]
        end=observe(self.base+suffix,11);calls=[]
        def obs(): calls.append('anchor');return end
        def page(first,count):
            calls.append((first,count));i=first-self.prior.rows-1
            return list(enumerate(suffix[i:i+count],first))
        r=read_interval(self.prior,obs,page)
        self.assertEqual(r['rows_read'],1201)
        self.assertEqual(calls,['anchor',(3,500),(503,500),(1003,201),'anchor'])
        calls.clear();r=read_interval(end,obs,page)
        self.assertEqual(calls,['anchor','anchor']);self.assertEqual(r['rows_read'],0)
    def test_connector_moving_after_read_and_short_page(self):
        seq=iter([self.end,replace(self.end,observed_revision=99)])
        with self.assertRaises(Refused): read_interval(self.prior,lambda:next(seq),lambda first,count:self.positioned)
        with self.assertRaises(Refused): read_interval(self.prior,lambda:self.end,lambda first,count:self.positioned[:-1])
    def test_legacy_no_anchor(self):
        t=fixture();p,g=manifest(t);g.append(Grid(1,200000,12,'manual'))
        with self.assertRaises(Refused): observe_anchor(T,T,1,222,p,g,t['Metadata'],synthetic=True)

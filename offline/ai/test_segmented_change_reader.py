import copy,json,hashlib,unittest
from dataclasses import replace
from test_change_reader import snapshot,row,T
from test_reader import fixture
from test_native_change_reader import Fixture
from staged import Grid,Refused,encode,digest
from change_reader import observe_anchor,verify_suffix
from native_change_reader import NativeChangeReader,OWNER,WORKBOOK,LEDGER,POINTER
from segmented_packed import plan_segmented,SCHEMA,LIVE_SCHEMA,PACKED


def migrated(base,suffix,live=False):
    old,grids,meta=snapshot(base,10)
    tables=fixture();tables['Metadata']=meta
    physical={r['sheetId']:tables[r['name']] for r in json.loads(old)['tables']}
    _,_,newmeta=snapshot(base+suffix,11)
    target=copy.deepcopy(tables);target['Metadata']=newmeta
    # Force a canonical boundary inside the small Metadata table.
    key=next('padding'+str(i) for i in range(10000) if hashlib.sha256(('padding'+str(i)).encode()).digest()[3]==0)
    newmeta.insert(2,[key,''])
    p,_=plan_segmented(old,old,grids,physical,target,generation='seg11',source='d'*64,revision=11,synthetic=True)
    text=p.pointer.rows[0][0];manifest=json.loads(text)
    for c in p.chunks:
        g=next(g for g in p.grids if g.id==c.sheet)
        physical.setdefault(g.id,[None]*g.rows)[c.start:c.end]=[list(r) for r in c.rows]
    if live:
        manifest['schema']=LIVE_SCHEMA;manifest['proof_scope']='FOREGROUND_CONFIRMED_LEDGER';text=encode(manifest).decode()
        x=json.loads(old);x['proof_scope']='FOREGROUND_CONFIRMED_LEDGER';old=encode(x).decode()
    prior=observe_anchor(T,T,1,11,old,grids,meta,synthetic=not live)
    f=Fixture(base+suffix,11);f.book['sheets']=[];f.titles={};f.values={**physical,99:[[text]],1:[__import__('ledger_archive').HEADER]+base+suffix}
    for g in p.grids:
        title=POINTER if g.owner=='pointer' else LEDGER if g.id==1 else f'BF AI {g.id} {g.owner[6:]}'
        f.titles[title]=g.id
        s={'properties':{'sheetId':g.id,'title':title,'sheetType':'GRID','hidden':g.owner.startswith('stage:'),'gridProperties':{'rowCount':g.rows,'columnCount':g.cols}}}
        if g.owner!='manual':s['developerMetadata']=[{'metadataKey':OWNER,'metadataValue':g.owner,'location':{'sheetId':g.id}}]
        f.book['sheets'].append(s)
    return prior,f,manifest,newmeta

class SegmentedChangeReaderTests(unittest.TestCase):
    def setUp(self):
        self.base=[row(value='24')];self.suffix=[row(value='25'),row('ITEMS','quantity','8')]
        self.prior,self.f,self.p,self.meta=migrated(self.base,self.suffix)
    def read(self):return self.f.reader().read(self.prior)
    def install(self,p):self.f.values[99]=[[encode(p).decode()]]
    def test_migration_suffix_only(self):
        r=self.read();self.assertEqual(r['rows_read'],2);self.assertEqual(len(self.p['segments']['Metadata']),2)
        self.assertEqual([x['observation']['value'] for x in r['observations']],['25','8'])
        data_calls=[x for x in self.f.calls if '!A' in x];self.assertEqual(len(data_calls),7)
        for refs in self.p['segments'].values():
            for ref in refs:
                if ref in self.p['segments']['Metadata']:continue
                self.assertFalse(any(next(t for t,i in self.f.titles.items() if i==ref['sheetId']) in x for x in data_calls))
    def test_live_schema_and_scope(self):
        prior,f,_,_=migrated(self.base,self.suffix,True)
        self.assertEqual(NativeChangeReader(T,f.revision,f.metadata,f.cells).read(prior)['rows_read'],2)
        with self.assertRaises(Refused):f.reader().read(prior)
    def test_unchanged_segmented(self):
        a=self.f.reader().observe();self.f.calls.clear();self.assertEqual(self.f.reader().read(a)['rows_read'],0);self.assertFalse(any(LEDGER in x for x in self.f.calls))
    def test_alias(self):
        self.p['segments'][PACKED].append(self.p['segments'][PACKED][0]);self.install(self.p)
        with self.assertRaises(Refused):self.read()
    def test_nonmetadata_owner(self):
        ref=self.p['segments'][PACKED][0];s=next(s for s in self.f.book['sheets'] if s['properties']['sheetId']==ref['sheetId']);s.pop('developerMetadata')
        with self.assertRaises(Refused):self.read()
    def test_segment_tamper(self):
        ref=self.p['segments']['Metadata'][0];self.f.values[ref['sheetId']][0][1]='corrupt'
        with self.assertRaises(Refused):self.read()
    def test_metadata_physical_digest(self):
        self.p['segments']['Metadata'][0]['sha256']='f'*64;self.install(self.p)
        with self.assertRaises(Refused):self.read()
    def test_metadata_order(self):
        self.p['segments']['Metadata'].reverse();self.install(self.p)
        with self.assertRaises(Refused):self.read()
    def test_aggregate_shape(self):
        next(r for r in self.p['tables'] if r['name']=='Current roster')['rows']+=1;self.install(self.p)
        with self.assertRaises(Refused):self.read()
    def test_missing_anchor(self):
        # A valid legacy metadata proof must still contain the anchor to enter this path.
        prior,f,_,_=migrated(self.base,self.suffix);self.assertEqual(prior.rows,2)
        old,grids,meta=snapshot(self.base,10);m=meta[:-3];p=json.loads(old);ref=next(r for r in p['tables'] if r['name']=='Metadata');ref['rows']=len(m);ref['sha256']=digest(encode(m));grids=[replace(g,rows=len(m)) if g.id==ref['sheetId'] else g for g in grids]
        with self.assertRaises(Refused):observe_anchor(T,T,1,11,encode(p).decode(),grids,m,synthetic=True)
    def test_suffix_tamper(self):
        self.f.values[1][-1][8]='999'
        with self.assertRaises(Refused):self.read()
    def test_pointer_move(self):
        def cells(a1):
            d=self.f.cells(a1)
            if LEDGER in a1:self.f.rev+=1
            return d
        with self.assertRaises(Refused):NativeChangeReader(T,self.f.revision,self.f.metadata,cells,synthetic=True).read(self.prior)

import copy,json,re,unittest
from native_change_reader import NativeChangeReader,native_layout,literal_rows,OWNER,WORKBOOK,LEDGER,POINTER
from test_change_reader import snapshot,row,T
from ledger_archive import HEADER
from staged import Refused

class Fixture:
    def __init__(self,rows,rev):
        p,grids,m=snapshot(rows,rev);self.rev=rev+1;self.calls=[];self.values={99:[[p]],1:[HEADER]+rows};self.book={'spreadsheetId':T,'developerMetadata':[{'metadataKey':WORKBOOK,'metadataValue':'foreground-v1','location':{'spreadsheet':True}}],'sheets':[]}
        self.titles={}
        for g in grids:
            title=POINTER if g.owner=='pointer' else LEDGER if g.id==1 else f'BF AI {g.id} {g.owner[6:]}'
            self.titles[title]=g.id
            entry={'properties':{'sheetId':g.id,'title':title,'sheetType':'GRID','hidden':g.owner.startswith('stage:'),'gridProperties':{'rowCount':g.rows,'columnCount':g.cols}}}
            if g.owner!='manual':entry['developerMetadata']=[{'metadataKey':OWNER,'metadataValue':g.owner,'location':{'sheetId':g.id}}]
            self.book['sheets'].append(entry)
        self.values[next(t['sheetId'] for t in json.loads(p)['tables'] if t['name']=='Metadata')]=m
    def revision(self):self.calls.append('version');return self.rev
    def metadata(self):self.calls.append('metadata');return copy.deepcopy(self.book)
    def cells(self,a1):
        self.calls.append(a1);title,first,_,last=re.fullmatch(r"'(.+)'!A(\d+):([ABL])(\d+)",a1).groups();sid=self.titles[title];first,last=int(first),int(last)
        rows=self.values[sid][first-1:last]
        return {'spreadsheetId':T,'sheets':[{'properties':{'sheetId':sid,'title':title},'data':[{'startRow':first-1,'rowData':[{'values':[{'userEnteredValue':{'stringValue':x}} for x in r]} for r in rows]}]}]}
    def reader(self):return NativeChangeReader(T,self.revision,self.metadata,self.cells,synthetic=True)

class NativeTests(unittest.TestCase):
    def setUp(self):self.base=[row(value='24')];self.prior=Fixture(self.base,10).reader().observe();self.f=Fixture(self.base+[row(value='25'),row('ITEMS','quantity','8')],11)
    def test_read_exact(self):
        r=self.f.reader().read(self.prior);self.assertEqual(r['rows_read'],2);self.assertEqual([x['observation']['value'] for x in r['observations']],['25','8']);self.assertEqual(len(self.f.calls),11);self.assertEqual(sum(LEDGER in x for x in self.f.calls),1)
    def test_unchanged(self):
        a=self.f.reader().observe();self.f.calls.clear();r=self.f.reader().read(a);self.assertEqual(r['rows_read'],0);self.assertEqual(len(self.f.calls),10);self.assertFalse(any(LEDGER in x for x in self.f.calls))
    def test_missing_ownership(self):
        del self.f.book['developerMetadata'];with_error=self.f.reader()
        with self.assertRaises(Refused):with_error.read(self.prior)
        self.assertFalse(any('!A' in x for x in self.f.calls))
    def test_no_fabricated_stage(self):
        for s in self.f.book['sheets']:
            if s['properties']['hidden']:s.pop('developerMetadata',None)
        with self.assertRaises(Refused):self.f.reader().read(self.prior)
    def test_native_location(self):
        s=next(s for s in self.f.book['sheets'] if s['properties']['hidden']);s['developerMetadata'][0]['location']['sheetId']=999
        with self.assertRaises(Refused):self.f.reader().read(self.prior)
    def test_wrong_revision_type(self):
        self.f.rev='670'
        with self.assertRaises(Refused):self.f.reader().read(self.prior)
    def test_wrong_native_range(self):
        for mutation in ('sheet','offset','formula','numeric','short','note'):
            def cells(a1):
                d=self.f.cells(a1)
                if LEDGER in a1:
                    s=d['sheets'][0];b=s['data'][0];c=b['rowData'][0]['values'][0]
                    if mutation=='sheet':s['properties']['sheetId']=999
                    elif mutation=='offset':b['startRow']+=1
                    elif mutation=='formula':c['userEnteredValue']={'formulaValue':'=1'}
                    elif mutation=='numeric':c['userEnteredValue']={'numberValue':1}
                    elif mutation=='short':b['rowData'].pop()
                    elif mutation=='note':c['note']='not literal managed field'
                return d
            with self.assertRaises(Refused):NativeChangeReader(T,self.f.revision,self.f.metadata,cells,synthetic=True).read(self.prior)
    def test_race(self):
        def cells(a1):
            d=self.f.cells(a1)
            if LEDGER in a1:self.f.rev+=1
            return d
        with self.assertRaises(Refused):NativeChangeReader(T,self.f.revision,self.f.metadata,cells,synthetic=True).read(self.prior)
    def test_bound_native_metadata(self):
        s=next(s for s in self.f.book['sheets'] if s['properties']['hidden']);s['properties']['hidden']=False
        with self.assertRaises(Refused):self.f.reader().read(self.prior)
    def test_multi_page(self):
        f=Fixture(self.base+[row(value=str(i)) for i in range(1201)],11);r=f.reader().read(self.prior);self.assertEqual(r['rows_read'],1201);self.assertEqual(sum(LEDGER in x for x in f.calls),3)

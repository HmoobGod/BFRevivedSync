import copy,json,tempfile,unittest
from pathlib import Path
from staged import Grid,Refused,Interrupted,FileJournal,encode,digest
from compact_reader import migrate_v2,verify_versioned,publish_migration
from changed_compact import plan_changed,publish_changed
from test_reader import fixture,manifest,LONG
from test_staged import Memory

class Book(Memory):
    synthetic_only=True
    def __init__(self,plan,old_grids,old_rows,folder):
        super().__init__(plan);self.folder=folder
        for g in old_grids:
            if g.id in old_rows:
                for i,r in enumerate(old_rows[g.id]):
                    for j,v in enumerate(r):self.cells[g.id,i,j]=v
    def rows(self,t):
        g=next(g for g in self.grids if g.id==t['sheetId'])
        return [[self.cells.get((g.id,i,j),'') for j in range(g.cols)] for i in range(g.rows)]
    def compact_observation(self,pointer):
        p=json.loads(pointer);o=p['overlay'];ds=self.rows(o['descriptors']);paths={}
        for alias,sid,_,_ in ds[1:]:
            f=self.folder/('observed-'+alias);f.write_bytes(b''.join(encode(r)+b'\n' for r in self.rows(dict(sheetId=int(sid)))));paths[alias]=f
        return self.grids,{t['name']:self.rows(t) for t in p['tables'] if t['name']!='Unit details'},self.rows(o['index']),ds,paths

class ChangedTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup);self.w=Path(self.tmp.name)
        self.t=fixture();self.old,self.g=manifest(self.t);self.base=self.w/'base';self.base.write_bytes(b''.join(encode(r)+b'\n' for r in self.t['Unit details']))
        p,_=migrate_v2(self.old,self.old,self.g,self.t,self.base,generation='compact',index_id=300,descriptor_id=301,synthetic=True)
        b=Book(p,self.g,{t['sheetId']:self.t[t['name']] for t in json.loads(self.old)['tables']},self.w)
        publish_migration(p,b,FileJournal(self.w/'migration'));self.p=p;self.b=b;self.pointer=p.pointer.rows[0][0]
    def next(self,previous,book,rev,tag,target):
        grids,tables,ix,ds,paths=book.compact_observation(previous)
        t=copy.deepcopy(target);meta=dict(t['Metadata'][1:]);meta.update(ledger_revision=str(rev),final_revision=str(rev));t['Metadata']=[['key','value']]+[list(x) for x in meta.items()]
        details=t.pop('Unit details');path=self.w/('target-'+tag);path.write_bytes(b''.join(encode(r)+b'\n' for r in details))
        p,m=plan_changed(previous,previous,grids,tables,ix,ds,paths,t,path,digest(encode(details)),self.w/('patch-'+tag),generation=tag,source=digest(tag.encode()),revision=rev,synthetic=True)
        nb=Book(p,(),{},self.w);nb.cells=dict(book.cells);return p,m,nb
    def verify(self,p,b):
        s=p.pointer.rows[0][0];g,t,i,d,paths=b.compact_observation(s)
        return verify_versioned(s,s,g,t,synthetic=True,index=i,descriptors=d,paths=paths)
    def test_two_changes_and_restart(self):
        self.t['Unit details'][1][2]='151';p,m,b=self.next(self.pointer,self.b,230,'first',self.t)
        self.assertEqual(m['patch_rows'],1);original=b.write;lost=len(p.chunks)+1
        def write(c):
            original(c)
            if len(b.posts)==lost:raise Interrupted('lost pointer acknowledgment')
        b.write=write
        j=self.w/'first-journal'
        with self.assertRaises(Interrupted):publish_changed(p,b,FileJournal(j))
        b.write=original;publish_changed(p,b,FileJournal(j));self.assertEqual(len(b.posts),len(set(b.posts)))
        inv=self.verify(p,b);self.assertEqual(inv.copy(LONG)['details'][0]['value'],'151');self.assertIsNone(inv._details)
        self.t['Unit details'][2][2]='148';q,n,c=self.next(p.pointer.rows[0][0],b,250,'second',self.t);publish_changed(q,c,FileJournal(self.w/'second-journal'))
        inv=self.verify(q,c);self.assertEqual(inv.copy('3')['details'][0]['value'],'148');self.assertEqual(inv.copy(LONG)['details'][0]['value'],'151');self.assertEqual(n['source_count'],3)
        self.assertEqual(inv.find('example'),self.verify(p,b).find('example'))
    def test_patch_and_retained_conflict(self):
        for kind in ('patch','retained','owner','source','pointer'):
            target=copy.deepcopy(self.t);target['Unit details'][1][2]='152';p,m,b=self.next(self.pointer,self.b,230,'bad-'+kind,target);original=b.write
            def write(c):
                original(c)
                if len(b.posts)==len(p.chunks):
                    pp=json.loads(p.pointer.rows[0][0]);patch=next(g for g in p.grids if g.owner=='stage:bad-'+kind and g.cols==6)
                    if kind=='patch':b.cells[patch.id,0,2]='tampered'
                    elif kind=='retained':b.cells[105,1,2]='tampered'
                    elif kind=='owner':b.grids=tuple(Grid(g.id,g.rows,g.cols,'manual') if g.id==105 else g for g in b.grids)
                    elif kind=='source':b.src='e'*64
                    else:b.cells[99,0,0]='foreign'
            b.write=write
            with self.subTest(kind=kind),self.assertRaises(Refused):publish_changed(p,b,FileJournal(self.w/('journal-'+kind)))
            self.assertNotIn((99,0),b.posts)
    def test_lazy_detail_tamper(self):
        inv=self.verify(self.p,self.b);self.assertIsNone(inv._details)
        f=self.w/'observed-base';f.write_bytes(f.read_bytes().replace(b'150',b'151'))
        with self.assertRaises(Refused):inv.copy(LONG)
    def test_metadata_only_reuses_detail(self):
        p,m,b=self.next(self.pointer,self.b,230,'meta',self.t);self.assertEqual(m['patch_rows'],0);self.assertTrue(m['index_reused']);self.assertTrue(m['sources_reused']);self.assertEqual(len(p.chunks),1)
        publish_changed(p,b,FileJournal(self.w/'meta-journal'));self.assertEqual(self.verify(p,b).copy(LONG)['details'][0]['value'],'150')

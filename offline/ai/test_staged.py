"""Synthetic backend, failure injection, no network. Run python -m unittest discover -s offline/ai -p test_staged.py"""
import json
import tempfile
import unittest
from pathlib import Path
from dataclasses import replace
from staged import *

SOURCE='a'*64
LONG='12345678901234567890123456789012'

def fixture(n=3):
    ids=[str(i) for i in range(1,n)]+[LONG]
    tables={k:[['copy_id','value']]+[[i,'=literal 🙂'] for i in ids] for k in NAMES if k!='Metadata'}
    tables['Metadata']=[['key','value'],['comparison_status','OFFLINE_FINAL_COMPARISON_MATCH'],['ledger_revision','221'],['final_revision','221'],['membership_count',str(n)],['membership_sha256','b'*64],['roster_sha256','c'*64]]
    targets={k:100+i for i,k in enumerate(sorted(NAMES))}
    old=encode({'schema':'bf-ai-stage-v1','generation':'old','tables':[{'name':k,'sheetId':200+i,'rows':10,'cols':5,'sha256':'e'*64} for i,k in enumerate(sorted(NAMES))]}).decode()
    grids=[Grid(targets[k],len(v),len(v[0]),'stage:new') for k,v in tables.items()]+[Grid(200+i,10,5,'stage:old') for i in range(8)]+[Grid(99,1,1,'pointer'),Grid(1,100,100,'manual')]
    return tables,grids,targets,99,old,'new',SOURCE,221

def large_fixture():
    a=fixture(5000);tables=a[0];grids=a[1];targets=a[2]
    # Match the wide and long-form dimensions of a large inventory, synthetic strings only.
    wide=[['copy_id']+['c'+str(i) for i in range(1,68)]]+[[r[0]]+['🙂\\"'*3]*67 for r in tables['Unit builds'][1:]]
    details=[['copy_id','field','value','state','recorded_at','source']]+[[r[0],str(i),'','UNKNOWN','',''] for r in wide[1:] for i in range(28)]
    tables['Unit builds']=wide;tables['Unit details']=details
    for name in ('Unit builds','Unit details'):
        sheet=targets[name];grids[:]=[Grid(sheet,len(tables[name]),len(tables[name][0]),'stage:new') if g.id==sheet else g for g in grids]
    return a

class Memory:
    def __init__(self,p):
        self.p=p;self.rev=p.revision;self.src=p.source;self.grids=p.grids;self.cells={};self.posts=[];self.calls=0;self.fail=None;self.before=None;self.delay=0;self.visible=self.rev;self.unsafe=set();self.applied=[]
        self.cells[(p.pointer.sheet,0,0)]=p.old_pointer
    def tick(self,kind):
        self.calls+=1
        if self.fail==self.calls: raise Interrupted(kind)
    def inspect(self):
        self.tick('inspect')
        if self.delay>0:self.delay-=1
        else:self.visible=self.rev
        return self.visible,self.src,self.grids
    def read(self,c):
        self.tick('read');require(not any((c.sheet,i,j) in self.unsafe for i in range(c.start,c.end) for j in range(c.width)),'nonliteral/manual cell')
        return tuple(tuple(self.cells.get((c.sheet,i,j),'') for j in range(c.width)) for i in range(c.start,c.end))
    def write(self,c):
        self.tick('before write')
        if self.before=='quota':raise Quota('429')
        self.posts.append((c.sheet,c.start));self.rev+=1
        for i,row in enumerate(c.rows,c.start):
            for j,v in enumerate(row):self.cells[(c.sheet,i,j)]=v
        self.applied.append(c)
        self.tick('after write')

class Journal:
    def __init__(self):self.s=None;self.fail=None;self.calls=0
    def load(self):return None if self.s is None else dict(self.s)
    def save(self,s):
        self.calls+=1
        if self.fail==(self.calls,'before'):raise Interrupted('before journal')
        self.s=dict(s)
        if self.fail==(self.calls,'after'):raise Interrupted('after journal')

class StageTests(unittest.TestCase):
    def setUp(self):self.p=plan(*fixture())
    def test_success_and_restart(self):
        p=self.p;b=Memory(p);j=Journal();result=publish(p,b,j)
        self.assertEqual(result['status'],'OFFLINE_SYNTHETIC_VERIFIED');self.assertEqual(b.applied[-1],p.pointer)
        self.assertEqual(len(b.posts),len(p.chunks)+1);self.assertEqual(len(set(b.posts)),len(b.posts))
        self.assertEqual(publish(p,b,j),result);self.assertEqual(len(b.posts),len(p.chunks)+1)
        self.assertEqual(b.cells[(99,0,0)],p.pointer.rows[0][0]);self.assertFalse(any(k[0] in range(200,208) or k[0]==1 for k in b.cells))
    def test_all_backend_boundaries(self):
        p=self.p;normal=Memory(p);publish(p,normal,Journal());cases=normal.calls
        for boundary in range(1,cases+1):
            with self.subTest(boundary=boundary):
                b=Memory(p);j=Journal();b.fail=boundary
                with self.assertRaises(Interrupted):publish(p,b,j)
                b.fail=None
                try:publish(p,b,j)
                except Refused:
                    # Only an unresolved intent with no acknowledged write may block.
                    self.assertTrue(j.s['pending']);self.assertEqual(b.rev,j.s['revision'])
                self.assertEqual(len(b.posts),len(set(b.posts)))
                if (99,0) in b.posts:self.assertEqual(b.applied[-1],p.pointer);self.assertEqual(len(b.posts),len(p.chunks)+1)
        print('backend interruption boundaries:',cases)
    def test_every_journal_boundary(self):
        p=self.p;j=Journal();publish(p,Memory(p),j);cases=j.calls
        for k in range(1,cases+1):
            for phase in ('before','after'):
                with self.subTest(k=k,phase=phase):
                    b=Memory(p);j=Journal();j.fail=(k,phase)
                    with self.assertRaises(Interrupted):publish(p,b,j)
                    j.fail=None
                    try:publish(p,b,j)
                    except Refused:self.assertTrue(j.s['pending']);self.assertEqual(b.rev,j.s['revision'])
                    self.assertEqual(len(b.posts),len(set(b.posts)))
                    if (99,0) in b.posts:self.assertEqual(len(b.posts),len(p.chunks)+1)
        print('journal interruption boundaries:',2*cases)
    def test_quota_and_delayed_revision(self):
        p=self.p;b=Memory(p);j=Journal();b.before='quota'
        with self.assertRaises(Quota):publish(p,b,j)
        self.assertFalse(j.s['pending']);self.assertEqual(b.posts,[]);b.before=None
        original=b.write
        def delayed(c):original(c);b.delay=5
        b.write=delayed
        with self.assertRaisesRegex(Refused,'not settled'):publish(p,b,j)
        self.assertTrue(j.s['pending']);self.assertEqual(len(b.posts),1)
        b.write=original;b.delay=0;publish(p,b,j);self.assertEqual(len(b.posts),len(set(b.posts)))
    def test_read_quota_and_revision_overshoot(self):
        p=self.p;b=Memory(p);j=Journal()
        def limited(c):raise Quota('429 read')
        b.read=limited
        with self.assertRaises(Quota):publish(p,b,j)
        self.assertEqual(b.calls,2);self.assertFalse(b.posts);self.assertIsNone(j.s)
        b=Memory(p);j=Journal();original=b.write
        def overshoot(c):original(c);b.rev+=1
        b.write=overshoot
        with self.assertRaisesRegex(Refused,'unexpected revision'):publish(p,b,j)
        self.assertTrue(j.s['pending']);self.assertEqual(len(b.posts),1)
    def test_manual_changes_and_bad_readback(self):
        p=self.p
        for alteration in ('source','revision','grid','dirty','note','pointer'):
            b=Memory(p);j=Journal();c=p.chunks[0]
            if alteration=='source':b.src='d'*64
            if alteration=='revision':b.rev+=1
            if alteration=='grid':b.grids=b.grids+(Grid(2,1,1,'manual'),)
            if alteration=='dirty':b.cells[(c.sheet,0,0)]='manual'
            if alteration=='note':b.unsafe.add((c.sheet,0,0))
            if alteration=='pointer':b.cells[(99,0,0)]='external'
            with self.subTest(alteration=alteration),self.assertRaises(Refused):publish(p,b,j)
            self.assertFalse(b.posts)
        b=Memory(p);j=Journal();original=b.write
        def corrupt(c):original(c);b.cells[(c.sheet,c.start,0)]='wrong'
        b.write=corrupt
        with self.assertRaises(Refused):publish(p,b,j)
        self.assertTrue(j.s['pending']);b.write=original
        with self.assertRaises(Refused):publish(p,b,j)
        self.assertEqual(len(b.posts),1)
    def test_full_generation_recheck_before_pointer(self):
        p=self.p;b=Memory(p);j=Journal();original=b.write
        def tamper(c):
            original(c)
            if len(b.posts)==len(p.chunks):
                first=p.chunks[0];b.cells[(first.sheet,0,0)]='bad'
        b.write=tamper
        with self.assertRaisesRegex(Refused,'staged generation mismatch'):publish(p,b,j)
        self.assertNotIn((99,0),b.posts);self.assertEqual(b.cells[(99,0,0)],p.old_pointer)
    def test_file_receipt_checksum_and_restart(self):
        p=self.p;b=Memory(p)
        with tempfile.TemporaryDirectory() as d:
            path=Path(d)/'receipt.json';j=FileJournal(path);original=b.write
            def lost(c):original(c);raise Interrupted('lost ack')
            b.write=lost
            with self.assertRaises(Interrupted):publish(p,b,j)
            self.assertTrue(FileJournal(path).load()['pending']);self.assertNotIn(LONG,path.read_text())
            b.write=original;publish(p,b,FileJournal(path));self.assertEqual(len(b.posts),len(set(b.posts)))
            state=json.loads(path.read_text());state['state']['next']=0;path.write_bytes(encode(state))
            with self.assertRaisesRegex(Refused,'checksum'):publish(p,b,FileJournal(path))
    def test_large_plan_and_exact_limits(self):
        a=large_fixture()
        p=plan(*a);self.assertGreater(len(p.chunks),100)
        for c in p.chunks+(p.pointer,):
            self.assertLessEqual(len(c.body),MAX_BYTES);self.assertLessEqual(len(c.rows),MAX_ROWS);self.assertLessEqual(len(c.rows)*c.width,MAX_CELLS)
            body=json.loads(c.body);self.assertEqual(body['valueInputOption'],'RAW');self.assertEqual(body['data'][0]['values'],[list(r) for r in c.rows])
        self.assertEqual(p.fingerprint,plan(*a).fingerprint)
        b=Memory(p);publish(p,b,Journal());self.assertEqual(len(b.posts),len(p.chunks)+1)
        print('large fixture: chunks',len(p.chunks),'max body',max(len(c.body) for c in p.chunks),'total RAW bytes',sum(len(c.body) for c in p.chunks))
    def test_planner_refusals(self):
        for case in ('quota','overlap','active','preappend','badcopy','mismatch','formula_type','giant_row','surrogate','wrong_owner'):
            a=list(fixture());t,g,targets=a[:3]
            if case=='quota':g.append(Grid(2,10_000_000,1,'manual'))
            if case=='overlap':targets['Equipment']=targets['Squads']
            if case=='active':a[5]='old'
            if case=='preappend':t['Metadata'][1][1]='PRE_APPEND_ONLY'
            if case=='badcopy':t['Unit builds'][1][0]='0'
            if case=='mismatch':t['Unit builds'][1][0]='999'
            if case=='formula_type':t['Equipment'][1][1]=123
            if case=='surrogate':t['Equipment'][1][1]='\ud800'
            if case=='wrong_owner':g[0]=replace(g[0],owner='manual')
            if case=='giant_row':
                t['Equipment']=[['c'+str(i) for i in range(128)],['x'*20000]*128];sheet=targets['Equipment'];g[:]=[Grid(sheet,2,128,'stage:new') if x.id==sheet else x for x in g]
            with self.subTest(case=case),self.assertRaises(Refused):plan(*a)

if __name__=='__main__':unittest.main()

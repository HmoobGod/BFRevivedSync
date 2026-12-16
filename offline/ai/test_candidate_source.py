"""Synthetic verified source bridge and production-sized grouped delta tests."""
import copy
import json
import tempfile
import unittest
from staged import encode,digest,Refused,Grid
from test_reader import fixture,manifest
from candidate_source import candidate,table_pins
from grouped_encoder import build
from grouped_verify import full,parse,CAP
from shadow_sync import LocalStore,stage
SCOPE='bulk-'+'9'*64

def sample(n=2,history=1,rev=221):
    t=fixture()
    ids=[str(i) for i in range(1,n+1)]
    t['Current roster']=[['copy_id','unit_id','name','membership']]+[[i,str(12000+int(i)%100),'Synthetic 水','Current'] for i in ids]
    t['Unit builds']=[['copy_id','unit_id','name']]+[r[:3] for r in t['Current roster'][1:]]
    t['Unit details']=[['copy_id','field','value','state','recorded_at','source']]+[[str(i),f,'150' if f=='level' else '',('HISTORICAL_' if i>n else '')+('LAST_RECORDED' if f=='level' else 'UNKNOWN'),'10' if f=='level' else '','fixture' if f=='level' else ''] for i in range(1,n+history+1) for f in (['level']+['field'+str(j) for j in range(28)])]
    t['Equipment']=[['copy_id','slot','sphere_id','state','assignment_recorded_at']]+[[i,'1','4','LAST_RECORDED','10'] for i in ids]
    t['Squads']=[['deck_type','number','position','copy_id','slot_state','leader_state'],['1','1','1','1','LAST_RECORDED','UNKNOWN']]
    t['Sphere catalog']=[['sphere_id','field','value'],['4','name','=literal 🦋']]
    m=dict(t['Metadata'][1:]);m.update(account_scope=SCOPE,ledger_revision=str(rev),final_revision=str(rev),membership_count=str(n))
    t['Metadata']=[['key','value']]+[[k,v] for k,v in m.items()]
    return t

def observe(t):
    text,g=manifest(t);p=json.loads(text);p['source_revision']=int(dict(t['Metadata'][1:])['ledger_revision'])
    return encode(p).decode(),g+[Grid(5,10,10,'manual')]

def admit(t,previous=None,**overrides):
    p,g=observe(t)
    kw=dict(pointer_sha=digest(p.encode()),account_scope=SCOPE,revision=json.loads(p)['source_revision'],synthetic=True,previous=previous)
    kw.update(overrides)
    return candidate(p,p,g,t,**kw)

def prior(receipt,t):return receipt,digest(receipt),t

def advance(t,rev=222):
    t=copy.deepcopy(t);m=dict(t['Metadata'][1:]);m.update(ledger_revision=str(rev),final_revision=str(rev));t['Metadata']=[['key','value']]+[list(x) for x in m.items()];return t

class CandidateTests(unittest.TestCase):
    def setUp(self):self.t=sample()
    def test_exact_deterministic_and_unknown(self):
        r,d,p=admit(self.t)
        self.assertEqual((r,d,p),admit(copy.deepcopy(self.t)))
        self.assertEqual(full(r,digest(r),221,table_pins(self.t),lambda f,n:d[f]),self.t)
        receipt=parse(p);self.assertEqual(receipt['current_copies'],2)
        self.assertIsNone(receipt['confirmed_removals']);self.assertFalse(receipt['capture_completeness_verified']);self.assertFalse(receipt['freshness_verified']);self.assertFalse(receipt['write_authorized'])
    def test_wrong_pointer_scope_or_revision(self):
        for kw in (dict(pointer_sha='0'*64),dict(account_scope='bulk-'+'8'*64),dict(revision=222),dict(synthetic=False)):
            with self.subTest(kw=kw),self.assertRaises(Refused):admit(self.t,**kw)
    def test_moved_pointer_incomplete_rows_and_wrong_grid(self):
        p,g=observe(self.t)
        kw=dict(pointer_sha=digest(p.encode()),account_scope=SCOPE,revision=221,synthetic=True)
        with self.assertRaises(Refused):candidate(p,p+' ',g,self.t,**kw)
        t=copy.deepcopy(self.t);t['Unit details'].pop()
        with self.assertRaises(Refused):candidate(p,p,g,t,**kw)
        wrong=[Grid(x.id,x.rows,x.cols,'manual') if x.owner.startswith('stage:') else x for x in g]
        with self.assertRaises(Refused):candidate(p,p,wrong,self.t,**kw)
    def test_preappend_and_membership_mismatch(self):
        t=copy.deepcopy(self.t);t['Metadata'][1][1]='PRE_APPEND_ONLY'
        with self.assertRaises(Refused):admit(t)
        t=copy.deepcopy(self.t);t['Unit builds'].pop()
        with self.assertRaises(Refused):admit(t)
    def test_duplicate_copy_and_duplicate_field(self):
        for name in ('Current roster','Unit details','Equipment'):
            t=copy.deepcopy(self.t);t[name].append(t[name][1])
            with self.subTest(name=name),self.assertRaises(Refused):admit(t)
    def test_prior_history_missing_or_downgraded(self):
        _,_,r=admit(self.t)
        for name in ('Unit details','Equipment','Sphere catalog'):
            t=advance(self.t);t[name].pop()
            with self.subTest(name=name),self.assertRaises(Refused):admit(t,prior(r,self.t))
        t=advance(self.t);t['Unit details'][1][2:]=['','UNKNOWN','','']
        with self.assertRaises(Refused):admit(t,prior(r,self.t))
    def test_absent_membership_not_confirmed_removal(self):
        _,_,r=admit(self.t);t=advance(self.t)
        t['Current roster'].pop();t['Unit builds'].pop()
        for row in t['Metadata'][1:]:
            if row[0]=='membership_count':row[1]='1'
        for row in t['Unit details'][1:]:
            if row[0]=='2':row[3]='HISTORICAL_'+row[3]
        a,d,p=admit(t,prior(r,self.t));proof=parse(p)
        self.assertEqual(proof['absent_from_recorded_membership'],1);self.assertIsNone(proof['confirmed_removals'])
        self.assertEqual(full(a,digest(a),222,table_pins(t),lambda f,n:d[f]),t)
    def test_prior_pin_and_revision_conflict(self):
        _,_,r=admit(self.t)
        with self.assertRaises(Refused):admit(advance(self.t),(r,'0'*64,self.t))
        t=copy.deepcopy(self.t);t['Unit details'][1][2]='151'
        with self.assertRaises(Refused):admit(t,prior(r,self.t))
        t=advance(self.t,220)
        with self.assertRaises(Refused):admit(t,prior(r,self.t))
    def test_packed_and_segmented_bridge(self):
        from packed_publication import plan_packed
        from segmented_packed import plan_segmented
        from test_packed_publication import PackedRowBook
        from test_segmented_packed import physical,Book,materialize_plan
        p,g=observe(self.t);t=advance(self.t);t['Unit details'][1][2]='151'
        a,_=plan_packed(p,p,g,self.t,t,generation='pack',source='d'*64,revision=222,synthetic=True)
        b=PackedRowBook(a,p,self.t);materialize_plan(a,b)
        ptr=a.pointer.rows[0][0];grids,direct,packed=b.packed_observation(ptr)
        args=dict(pointer_sha=digest(ptr.encode()),account_scope=SCOPE,revision=222,synthetic=True)
        raw,data,receipt=candidate(ptr,ptr,grids,t,packed=packed,**args)
        self.assertEqual(full(raw,digest(raw),222,table_pins(t),lambda f,n:data[f]),t)
        a,_=plan_segmented(p,p,g,physical(p,self.t),t,generation='seg',source='d'*64,revision=222,synthetic=True)
        b=Book(a,p,self.t);materialize_plan(a,b)
        ptr=a.pointer.rows[0][0];grids,physical_rows=b.segmented_observation(ptr);args['pointer_sha']=digest(ptr.encode())
        r2,d2,_=candidate(ptr,ptr,grids,t,segmented=physical_rows,**args)
        self.assertEqual((raw,data),(r2,d2))
    def test_large_4080_copy_incremental(self):
        t=sample(4080,1500);raw,data,receipt=admit(t)
        self.assertEqual(parse(receipt)['current_copies'],4080);self.assertTrue(all(len(x)<=CAP for x in data.values()))
        self.assertGreater(len(t['Unit details']),150000)
        newer=advance(t);newer['Unit details'][1][2]='151'
        r2,d2,p2=admit(newer,prior(receipt,t))
        delta=set(d2)-set(data)
        self.assertEqual(len(delta),2) # one detail shard, one Metadata shard
        self.assertGreater(len(set(data)&set(d2)),len(data)//2)
        with tempfile.TemporaryDirectory() as root:
            store=LocalStore(root)
            pins=(raw,digest(raw),221,table_pins(t))
            wrapper,first=stage(*pins,lambda f,n:data[f],store,'first')
            w2,second=stage(r2,digest(r2),222,table_pins(newer),lambda f,n:d2[f],store,'second',(wrapper,digest(wrapper),*pins))
            self.assertEqual(second['created_this_run'],len(delta));self.assertEqual(first['objects'],len(data))
            self.assertEqual(len(list(store.objects.glob('*.json'))),len(set(data)|set(d2)))
        print('R252 large fixture:',4080,'current copies;',len(t['Unit details'])-1,'detail rows;',len(data),'objects;',len(delta),'new objects;',sum(len(d2[f]) for f in delta),'new bytes',flush=True)
    def test_encoder_requires_independent_digests(self):
        pins=table_pins(self.t);pins['Metadata']='0'*64
        with self.assertRaises(Refused):build(self.t,221,pins)

if __name__=='__main__':unittest.main(verbosity=2)

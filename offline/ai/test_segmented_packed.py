import copy,json,unittest
from staged import Grid,Refused,Interrupted,encode,digest
from test_reader import fixture,manifest,LONG
from test_packed_publication import advance,PackedRowBook,Journal
from segmented_packed import plan_segmented,publish_segmented,verify_segmented,segments,SCHEMA,PACKED
from packed_publication import plan_packed
from packed_details import HEADER

class Book(PackedRowBook):
    def segmented_observation(self,pointer):
        refs=json.loads(pointer)['segments'];return self.grids,{r['sheetId']:self.data[r['sheetId']] for rs in refs.values() for r in rs}
    def install(self,p):
        self.p=p;self.rev=p.revision;self.grids=p.grids;self.old_ids=set(self.data)-{p.pointer.sheet};self.posts=[]

def physical(ptr,tables):return {r['sheetId']:tables[r['name']] for r in json.loads(ptr)['tables']}

def make(current,total,rev):
    t=fixture();ids=range(1,current+1)
    def wide(name,width,header):
        t[name]=[header+['col'+str(i) for i in range(len(header),width)]]+[[str(i),'123','Synthetic','Current'][:len(header)]+['']*(width-len(header)) for i in ids]
    wide('Current roster',10,['copy_id','unit_id','name','membership']);wide('Unit builds',68,['copy_id','unit_id','name'])
    t['Equipment']=[['copy_id','slot','state','assignment_recorded_at','e','f','g','h']]+[[str(i),'1','UNKNOWN','','','','',''] for i in ids]+[['1','2','UNKNOWN','','','','',''] for _ in range(36)]
    fields='unit_id name rarity element level type omni_boost max_level cost bb_level sbb_level exp sphere_slots locked maxed imp_hp imp_atk imp_def imp_rec sp_spent sp_available sp_max sp_selected_count sp_skill_ids elgif_id evolution_id sphere_by_slot spheres'.split()
    t['Unit details']=[HEADER]+[[str(i),f,'1' if f=='level' else '',('' if i<=current else 'HISTORICAL_')+('LAST_RECORDED' if f=='level' else 'UNKNOWN'),'10' if f=='level' else '','fixture' if f=='level' else ''] for i in range(1,total+1) for f in fields+(['dual_bb'] if i<=current else [])]
    t['Sphere availability']=[['sphere_id','available_now','availability_state']+['col'+str(i) for i in range(3,15)]]+[[str(i),'','UNKNOWN']+['']*12 for i in range(1,74)]
    t['Sphere catalog']=[['sphere_id','field','value','state','recorded_at']]+[[str(i),'name','Synthetic','LAST_RECORDED','10'] for i in range(1,351)]
    t['Squads']=[['copy_id','position','slot_state','leader_state']+['col'+str(i) for i in range(4,11)]]+[['1',str(i),'UNKNOWN','UNKNOWN']+['']*7 for i in range(1,401)]
    meta=dict(t['Metadata'][1:]);meta.update(ledger_revision=str(rev),final_revision=str(rev),membership_count=str(current),historical_copy_count=str(total-current));meta.update({f'padding{i}':'' for i in range(12)});t['Metadata']=[['key','value']]+[list(x) for x in meta.items()];return t

class SegmentTests(unittest.TestCase):
    def setUp(self):
        self.old=fixture();self.ptr,self.g=manifest(self.old);self.target=advance(self.old);self.target['Unit details'][1][2]='151'
    def plan(self):return plan_segmented(self.ptr,self.ptr,self.g,physical(self.ptr,self.old),self.target,generation='seg1',source='d'*64,revision=330,synthetic=True)
    def test_recovery_and_exact_lookup(self):
        p,s=self.plan();b=Book(p,self.ptr,self.old);j=Journal();orig=b.write
        def fail(c):
            orig(c)
            if len(b.posts)==1:raise Interrupted('lost write')
        b.write=fail
        with self.assertRaises(Interrupted):publish_segmented(p,b,j)
        self.assertEqual(b.data[p.pointer.sheet],[[self.ptr]])
        b.write=orig;publish_segmented(p,b,j);n=len(b.posts);publish_segmented(p,b,j);self.assertEqual(len(b.posts),n);self.assertEqual(n,len(set(b.posts)))
        ptr=p.pointer.rows[0][0];g,data=b.segmented_observation(ptr);inv=verify_segmented(ptr,ptr,g,data)
        self.assertEqual(inv.copy(LONG)['details'][0]['value'],'151');self.assertEqual(inv.copy('3')['details'][0]['state'],'HISTORICAL_LAST_RECORDED');self.assertEqual(len(inv.find('Example')),2)
        q,stats=plan_segmented(ptr,ptr,g,data,advance(self.target,340),generation='seg2',source='e'*64,revision=340,synthetic=True)
        self.assertEqual(stats['added'],len(self.target['Metadata'])*2);self.assertEqual(stats['new_segments'],1)
        self.assertTrue(set(g)<=set(q.grids));b.install(q);publish_segmented(q,b,Journal());self.assertEqual(len(b.posts),2)
    def test_corruption_alias_scope_and_capacity(self):
        p,s=self.plan();b=Book(p,self.ptr,self.old);publish_segmented(p,b,Journal());ptr=p.pointer.rows[0][0];g,data=b.segmented_observation(ptr)
        a=json.loads(ptr);sid=a['segments'][PACKED][0]['sheetId'];bad=copy.deepcopy(data);bad[sid][-1][-1]+='x'
        with self.assertRaisesRegex(Refused,'segment digest'):verify_segmented(ptr,ptr,g,bad)
        with self.assertRaises(Refused):verify_segmented(ptr,ptr+' ',g,data)
        a['segments'][PACKED].append(a['segments'][PACKED][0]);t=encode(a).decode()
        with self.assertRaises(Refused):verify_segmented(t,t,g,data)
        a=json.loads(ptr);a['proof_scope']='FOREGROUND_CONFIRMED_LEDGER';t=encode(a).decode()
        with self.assertRaises(Refused):verify_segmented(t,t,g,data)
        with self.assertRaises(Refused):plan_segmented(self.ptr,self.ptr,self.g,physical(self.ptr,self.old),self.target,generation='seg1',source='d'*64,revision=330)
        used=sum(x.rows*x.cols for x in self.g)
        with self.assertRaisesRegex(Refused,'capacity'):plan_segmented(self.ptr,self.ptr,self.g+[Grid(1,10_000_000-used,1,'manual')],physical(self.ptr,self.old),self.target,generation='seg1',source='d'*64,revision=330,synthetic=True)
    def test_proposed_foreground_read_only_scope(self):
        from reader import verify_bundle
        from segmented_packed import LIVE_SCHEMA
        p,s=self.plan();b=Book(p,self.ptr,self.old);publish_segmented(p,b,Journal());ptr=p.pointer.rows[0][0];g,data=b.segmented_observation(ptr)
        with self.assertRaises(Refused):verify_bundle(ptr,ptr,g,None,segmented=data)
        synthetic=verify_bundle(ptr,ptr,g,None,segmented=data,synthetic=True)
        a=json.loads(ptr);a['schema']=LIVE_SCHEMA;a['proof_scope']='FOREGROUND_CONFIRMED_LEDGER';live=encode(a).decode()
        verified=verify_bundle(live,live,g,None,segmented=data)
        self.assertEqual(verified.copy(LONG)['details'],synthetic.copy(LONG)['details'])
        with self.assertRaises(Refused):verify_bundle(live,live,g,None,segmented=data,synthetic=True)
        with self.assertRaises(Refused):plan_segmented(live,live,g,data,self.target,generation='next',source='e'*64,revision=340,synthetic=True)

    def test_segmented_archive_review(self):
        from packed_retention import Archive, Observation, review
        p,_=self.plan();b=Book(p,self.ptr,self.old);publish_segmented(p,b,Journal());first=p.pointer.rows[0][0];grids,data=b.segmented_observation(first)
        archive=Archive(first,digest(first.encode()),tuple(grids),None,segmented=copy.deepcopy(data))
        target=advance(self.target,340);target['Unit details'][1][2]='152'
        q,_=plan_segmented(first,first,grids,data,target,generation='seg2',source='e'*64,revision=340,synthetic=True);b.install(q);publish_segmented(q,b,Journal());ptr=q.pointer.rows[0][0];g,physical=b.segmented_observation(ptr)
        pending=();observe=lambda:Observation(ptr,340,tuple(g),pending)
        result=review(observe,lambda grid:iter(b.data[grid.id]),None,segmented=physical,archives=(archive,),synthetic=True)
        old_ids={r['sheetId'] for refs in json.loads(first)['segments'].values() for r in refs}
        active_ids={r['sheetId'] for refs in json.loads(ptr)['segments'].values() for r in refs}
        self.assertEqual({r['sheetId'] for r in result['matches']},old_ids-active_ids)
        self.assertTrue(old_ids-active_ids);self.assertFalse(result['delete_authorized']);self.assertFalse(result['write_authorized'])
        pending=None;self.assertFalse(review(observe,lambda grid:iter(b.data[grid.id]),None,segmented=physical,archives=(archive,),synthetic=True)['matches'])
        pending=();sid=next(iter(old_ids-active_ids));b.data[sid][0][0]+='changed'
        with self.assertRaises(Refused):review(observe,lambda grid:iter(b.data[grid.id]),None,segmented=physical,archives=(archive,),synthetic=True)

    def test_retained_mutation_stops_pointer(self):
        p,s=self.plan();b=Book(p,self.ptr,self.old);retained=next(t['sheetId'] for t in json.loads(self.ptr)['tables'] if t['name']=='Current roster');orig=b.write
        def mutate(c):
            orig(c)
            if len(b.posts)==len(p.chunks):b.data[retained][1][2]='changed'
        b.write=mutate
        with self.assertRaises(Refused):publish_segmented(p,b,Journal())
        self.assertEqual(b.data[p.pointer.sheet],[[self.ptr]])
    def test_production_shape_and_repeated_updates(self):
        old=make(3345,5867,294);target=make(2267,6180,334);ptr,g=manifest(old);a=json.loads(ptr);a['source_revision']=294;ptr=encode(a).decode();g.append(Grid(1,9388334-sum(x.rows*x.cols for x in g),1,'manual'))
        p,s=plan_segmented(ptr,ptr,g,physical(ptr,old),target,generation='scale1',source='d'*64,revision=334,synthetic=True)
        self.assertLessEqual(s['added'],611666);self.assertEqual(s['allocated'],9388334);self.assertLess(s['pointer_chars'],20000)
        # Materialize the planned literal chunks for the capacity benchmark.
        # Small tests above exercise the full journal; this test measures planning
        # and exact logical verification, not full-scale remote recovery.
        b=Book(p,ptr,old);materialize_plan(p,b);current=p.pointer.rows[0][0];grids,data=b.segmented_observation(current)
        inv=verify_segmented(current,current,grids,data);self.assertEqual(len(inv.find('Synthetic')),2267);self.assertEqual(len(inv.copy('6180')['details']),28)
        prior=target;v4plan,v4stats=plan_packed(ptr,ptr,g,old,target,generation='v4',source='d'*64,revision=334,synthetic=True)
        vb=PackedRowBook(v4plan,ptr,old);materialize_plan(v4plan,vb);v4ptr=v4plan.pointer.rows[0][0];vg,vt,vp=vb.packed_observation(v4ptr)
        totals=[]
        for rev,copyid in [(340,700),(350,1800),(360,1200)]:
            target=advance(prior,rev);target['Unit builds'][copyid][-1]=str(rev)
            next(r for r in target['Unit details'][1:] if r[0]==str(copyid) and r[1]=='level')[2]=str(rev)
            q,stats=plan_segmented(current,current,grids,data,target,generation='scale'+str(rev),source='e'*64,revision=rev,synthetic=True)
            self.assertLess(stats['added'],40_000);self.assertTrue(set(grids)<=set(q.grids));self.assertGreater(stats['reused_cells'],150_000)
            if rev==340:
                _,comparison=plan_packed(v4ptr,v4ptr,vg,vt,target,generation='v4update',source='e'*64,revision=rev,synthetic=True,old_packed=vp)
                self.assertLess(stats['added'],comparison['added']);print('R155 single-copy v4 vs segmented added:',comparison['added'],stats['added'],flush=True)
            b.install(q);materialize_plan(q,b);current=q.pointer.rows[0][0];grids,data=b.segmented_observation(current);prior=target;totals.append(stats['added'])
        print('R155 initial:',s,'3 updates:',totals,'remaining:',10_000_000-sum(g.rows*g.cols for g in grids),flush=True)

def materialize_plan(p,b):
    for c in p.chunks:b.write(c)
    b.write(p.pointer)

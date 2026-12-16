"""Synthetic remote-intent fault tests. No real provider or credentials."""
import copy,tempfile,unittest
from staged import encode,digest,Refused
from grouped_verify import parse
from shadow_sync import LocalStore
from remote_intent import SyntheticProvider,stage_remote,LostAck,Unavailable,Cooldown
from test_shadow_sync import capture,changed,pins,base,Crash

class Remote(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup)
        self.store=LocalStore(self.tmp.name);self.provider=SyntheticProvider();self.c=capture()
    def run_stage(self,c=None,key='remote',previous=None,fault=None,**kw):
        c=self.c if c is None else c
        args=dict(account='synthetic-owner',folder='sim_private_fixture_folder',pointer_sha='a'*64,base=previous,fault=fault)
        args.update(kw)
        return stage_remote(*pins(c),lambda f,n:c[1].get(f,b''),self.provider,self.store,key,**args)
    def writes(self):return [x for x in self.provider.calls if x[0] in ('reserve','create')]
    def state(self,key='remote'):return parse(self.store.journal(key).read_bytes())['state']
    def fail(self,point):
        def fault(at,name):
            if at==point:raise Crash(point)
        return fault
    def test_complete_restart(self):
        w,r=self.run_stage();n=len(self.c[1]);self.assertEqual(len(self.provider.objects),n)
        self.assertEqual(r['created_this_run'],n);self.assertFalse(r['write_authorized']);self.assertFalse(r['freshness_verified'])
        calls=self.writes();self.store=LocalStore(self.tmp.name)
        w2,r2=self.run_stage();self.assertEqual(w,w2);self.assertEqual(self.writes(),calls)
        self.assertEqual(self.state()['phase'],'COMPLETE')
    def test_incremental_preserves_prior(self):
        w,r=self.run_stage();old=copy.deepcopy(self.provider.objects);c2=changed(self.c)
        w2,r2=self.run_stage(c2,'next',base(self.c,w))
        self.assertEqual(r2['created_this_run'],1);self.assertEqual(r2['reused'],len(c2[1])-1)
        self.assertTrue(all(self.provider.objects[k]==v for k,v in old.items()))
        self.assertEqual(set(parse(w2)['drive_ids']),set(c2[1]))
    def test_unchanged_no_reserve_or_create(self):
        w,_=self.run_stage();calls=self.writes()
        w2,r=self.run_stage(key='unchanged',previous=base(self.c,w))
        self.assertEqual(w,w2);self.assertEqual(self.writes(),calls)
    def test_lost_create_ack_after_commit(self):
        self.provider.create_fault='lost_after'
        with self.assertRaises(LostAck):self.run_stage()
        self.assertEqual(self.state()['phase'],'PENDING');ids=self.state()['ids'].copy()
        self.store=LocalStore(self.tmp.name)
        w,r=self.run_stage();self.assertEqual(r['recovered_pending'],1)
        self.assertEqual(parse(w)['drive_ids'],ids)
        self.assertEqual(len([x for x in self.writes() if x[0]=='create']),len(ids))
    def test_missing_after_ambiguous_create_never_retries(self):
        self.provider.create_fault='lost_before'
        with self.assertRaises(LostAck):self.run_stage()
        state=self.state();calls=self.writes()
        for _ in range(2):
            with self.assertRaises(Unavailable):self.run_stage()
            self.assertEqual(self.state(),state);self.assertEqual(self.writes(),calls)
    def test_conflict_correct_bytes(self):
        self.provider.create_fault='conflict'
        w,r=self.run_stage();self.assertEqual(len(self.provider.objects),len(self.c[1]))
        self.assertEqual(set(parse(w)['drive_ids']),set(self.c[1]))
    def test_conflict_wrong_bytes_or_parent(self):
        for mode in ('wrong_bytes','wrong_parent'):
            with self.subTest(mode=mode),tempfile.TemporaryDirectory() as root:
                self.store=LocalStore(root);self.provider=SyntheticProvider();self.provider.create_fault=mode
                with self.assertRaises(Refused):self.run_stage()
                calls=self.writes();state=self.state()
                with self.assertRaises(Refused):self.run_stage()
                self.assertEqual(self.state(),state);self.assertEqual(self.writes(),calls)
    def test_inaccessible_pending_then_recovered(self):
        self.provider.create_fault='lost_after'
        with self.assertRaises(LostAck):self.run_stage()
        for mode in ('missing','inaccessible','timeout'):
            self.provider.read_fault=mode;calls=self.writes()
            with self.assertRaises(Unavailable):self.run_stage()
            self.assertEqual(self.writes(),calls);self.assertEqual(self.state()['phase'],'PENDING')
        self.provider.read_fault=None;w,r=self.run_stage();self.assertEqual(r['recovered_pending'],1)
    def test_reservation_ambiguity_stops(self):
        for point in ('before_reserve','after_reserve'):
            with self.subTest(point=point),tempfile.TemporaryDirectory() as root:
                self.store=LocalStore(root);self.provider=SyntheticProvider()
                with self.assertRaises(Crash):self.run_stage(fault=self.fail(point))
                calls=self.writes()
                with self.assertRaises(Refused):self.run_stage()
                self.assertEqual(self.writes(),calls);self.assertEqual(self.state()['phase'],'RESERVING')
    def test_lost_reservation_ack(self):
        self.provider.allocate_fault='lost'
        with self.assertRaises(LostAck):self.run_stage()
        calls=self.writes()
        with self.assertRaises(Refused):self.run_stage()
        self.assertEqual(self.writes(),calls);self.assertFalse(self.provider.objects)
    def test_invalid_reservation_sets(self):
        for mode in ('duplicate','short','invalid'):
            with self.subTest(mode=mode),tempfile.TemporaryDirectory() as root:
                self.store=LocalStore(root);self.provider=SyntheticProvider();self.provider.allocate_fault=mode
                with self.assertRaises(Refused):self.run_stage()
                self.assertFalse(self.provider.objects);self.assertEqual(self.state()['phase'],'RESERVING')
    def test_prior_id_collision(self):
        w,_=self.run_stage();old=copy.deepcopy(self.provider.objects);self.provider.allocate_fault='collision'
        with self.assertRaises(Refused):self.run_stage(changed(self.c),'next',base(self.c,w))
        self.assertEqual(self.provider.objects,old)
    def test_durable_boundaries(self):
        for point in ('after_reservation_checkpoint','after_create','after_readback','after_checkpoint','before_finish'):
            with self.subTest(point=point),tempfile.TemporaryDirectory() as root:
                self.store=LocalStore(root);self.provider=SyntheticProvider()
                with self.assertRaises(Crash):self.run_stage(fault=self.fail(point))
                self.store=LocalStore(root);w,r=self.run_stage()
                calls=[x for x in self.writes() if x[0]=='create']
                self.assertEqual(len(calls),len(set(calls)));self.assertEqual(len(calls),len(self.c[1]))
    def test_intent_before_create_blocks_on_missing(self):
        with self.assertRaises(Crash):self.run_stage(fault=self.fail('after_intent'))
        calls=self.writes()
        with self.assertRaises(Unavailable):self.run_stage()
        self.assertEqual(self.writes(),calls)
    def test_context_drift(self):
        self.provider.create_fault='lost_after'
        with self.assertRaises(LostAck):self.run_stage()
        calls=self.writes()
        for attr,value in [('account','synthetic-other'),('folder','sim_other_fixture_folder'),('pointer','b'*64),('private',False),('scopes',['extra'])]:
            old=getattr(self.provider,attr);setattr(self.provider,attr,value)
            with self.subTest(attr=attr),self.assertRaises(Refused):self.run_stage()
            setattr(self.provider,attr,old)
        self.assertEqual(self.writes(),calls)
        self.provider.account='synthetic-other'
        with self.assertRaises(Refused):self.run_stage(account='synthetic-other')
        self.assertEqual(self.writes(),calls)
    def test_changed_plan_and_corrupt_journal(self):
        with self.assertRaises(Crash):self.run_stage(fault=self.fail('after_reservation_checkpoint'))
        calls=self.writes()
        with self.assertRaises(Refused):self.run_stage(changed(self.c))
        self.store.journal('remote').write_bytes(b'{}')
        with self.assertRaises(Refused):self.run_stage()
        self.assertEqual(self.writes(),calls)
    def test_cooldown_before_and_during(self):
        self.provider.blocked=True
        with self.assertRaises(Cooldown):self.run_stage()
        self.assertFalse(self.writes());self.assertFalse(self.store.journal('remote').exists())
        self.provider.blocked=False;self.provider.create_fault='cooldown'
        with self.assertRaises(Cooldown):self.run_stage()
        calls=self.writes()
        with self.assertRaises(Cooldown):self.run_stage()
        self.provider.blocked=False
        with self.assertRaises(Unavailable):self.run_stage()
        self.assertEqual(self.writes(),calls)
    def test_completed_object_corruption_stops(self):
        self.run_stage();fid=next(iter(self.provider.objects));meta,_=self.provider.objects[fid]
        self.provider.objects[fid]=(meta,b'wrong');calls=self.writes()
        with self.assertRaises(Refused):self.run_stage()
        self.assertEqual(self.writes(),calls)
    def test_non_fixture_refusal(self):
        with self.assertRaises(Refused):stage_remote(*pins(self.c),lambda f,n:b'',object(),self.store,'bad',account='synthetic-owner',folder='sim_private_fixture_folder',pointer_sha='a'*64)
        with self.assertRaises(Refused):self.run_stage(account='actual-account')
        self.assertFalse(self.writes())
    def test_concurrent_lock(self):
        with self.store.locked():
            with self.assertRaises(Refused):self.run_stage()
        self.assertFalse(self.writes())

if __name__=='__main__':unittest.main(verbosity=2)

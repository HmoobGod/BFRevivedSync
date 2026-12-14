import copy
from dataclasses import replace
import hashlib
import json
from pathlib import Path
import tempfile
import time
import unittest
from unittest.mock import patch

from classified_changes import (seed_reviewed,classify_interval,ReviewReplayStore,
                                ReplayCheckpoint,ClassifiedInterval)
from ledger_archive import HEADER
from staged import Refused
from test_change_reader import S,observe
from test_native_change_reader import Fixture,LEDGER

OTHER='bulk-'+'b'*64
BULK='MY_SUMMONER_BULK_PROFILE'

def fields(at,category,entity,values,scope=S,ident=None):
    t=str(at);prefix=[ident or 'fixture-'+t,scope,category,t,'PROVISIONAL_PARTIAL','bulk-'+entity,t]
    return [prefix+['','','',BULK,'PROVISIONAL_RECORD']]+[prefix+[k,v,t,BULK,'PROVISIONAL_FIELD'] for k,v in values.items()]

def members(at,ids,scope=S):
    # Independent construction of the original R86 literal manifest.
    ids=sorted(ids);at=str(at);sha=lambda s:hashlib.sha256(s.encode()).hexdigest()
    h=sha('bf-membership-v1\n'+scope+'\n'+','.join(ids));ident='membership-'+sha(scope+'\n'+at+'\n'+h);mark=f'{len(ids)}:{h}'
    def row(record,field,value,status):return [ident,scope,'MEMBERSHIP',at,'COMPLETE_MEMBERSHIP',record,at,field,value,at,'MY_SUMMONER_MEMBERSHIP_V1',status]
    return [row('manifest','count_sha256',mark,'MEMBERSHIP_BEGIN')]+[row(f'part-{i//100+1}','owned_copy_ids',','.join(ids[i:i+100]),'MEMBERSHIP_PART') for i in range(0,len(ids),100)]+[row('manifest','count_sha256',mark,'MEMBERSHIP_COMPLETE')]

class ClassifiedTests(unittest.TestCase):
    def setUp(self):
        self.base=fields(100,'UNITS','1',{'level':'150','sphere_by_slot':'12,empty','type':'Anima','unit_id':'123'})+fields(100,'ITEMS','2',{'owned':'4'})+fields(100,'ACCOUNT','current',{'energy_now':'24'})+members(100,['1','2'])
        self.prior=observe(self.base,10);self.seed=seed_reviewed(self.prior,[HEADER]+self.base)
    def run_suffix(self,suffix,revision=11):
        endpoint=observe(self.base+suffix,revision);calls=[]
        def obs():calls.append('anchor');return endpoint
        def page(first,count):
            calls.append((first,count));i=first-self.prior.rows-1;return list(enumerate(suffix[i:i+count],first))
        interval=classify_interval(self.seed,obs,page);return interval,calls
    def test_categories_and_complete_membership(self):
        suffix=fields(101,'UNITS','1',{'level':'151','sphere_by_slot':'13,empty','type':'Breaker','unit_id':'124','omni_boost':'1'})+fields(101,'ITEMS','2',{'owned':'8'})+fields(101,'ACCOUNT','current',{'energy_now':'24'})+members(101,['1','3'])
        result,calls=self.run_suffix(suffix);events=result.report['changes'];by={e['field']+'-'+e['entity_id']:e for e in events}
        self.assertEqual(by['level-bulk-1']['old']['value'],'150');self.assertEqual(by['level-bulk-1']['new']['value'],'151');self.assertEqual(by['level-bulk-1']['marker'],'PROGRESSION_FIELD_CHANGED')
        self.assertEqual(by['sphere_by_slot-bulk-1']['marker'],'EQUIPMENT_FIELD_CHANGED');self.assertEqual(by['type-bulk-1']['marker'],'TYPING_FIELD_CHANGED');self.assertEqual(by['unit_id-bulk-1']['marker'],'IDENTITY_OR_EVOLUTION_FIELD_CHANGED')
        self.assertEqual(by['omni_boost-bulk-1']['status'],'NEW');self.assertEqual(by['omni_boost-bulk-1']['marker'],'FIRST_RECORDED_FIELD')
        self.assertEqual(by['owned-bulk-2']['marker'],'QUANTITY_FIELD_CHANGED');self.assertNotIn('energy_now-bulk-current',by)
        self.assertEqual(by['membership-bulk-3']['status'],'NEW');self.assertEqual(by['membership-bulk-2']['status'],'ABSENT');self.assertEqual(by['membership-bulk-2']['new']['state'],'COMPLETE_MEMBERSHIP')
        self.assertEqual(calls,['anchor',(self.prior.rows+1,len(suffix)),'anchor']);self.assertEqual(result.report['recommendations'],[]);self.assertEqual(result.report['recommendation_status'],'NOT_EVALUATED');self.assertEqual(result.report['review_status'],'NOT_ACKNOWLEDGED')
    def test_no_missing_field_deletion_or_new_unit_inference(self):
        r,_=self.run_suffix(fields(101,'UNITS','9',{'level':'1'}));self.assertEqual(r.report['change_count'],1);self.assertEqual(r.report['changes'][0]['marker'],'FIRST_RECORDED_FIELD')
        r,_=self.run_suffix([]);self.assertEqual(r.report['changes'],[]);self.assertEqual(r.report['status'],'NO_LEDGER_APPEND')
    def test_conflict_stale_and_recovery(self):
        suffix=fields(99,'UNITS','1',{'level':'149'})+fields(100,'UNITS','1',{'level':'149'})+fields(101,'UNITS','1',{'level':'151'})+fields(102,'UNITS','1',{'level':'151'})
        r,_=self.run_suffix(suffix);events=r.report['changes'];self.assertEqual(len(events),2);self.assertEqual(events[0]['status'],'UNVERIFIED');self.assertEqual(events[0]['new']['value'],'150');self.assertEqual(events[1]['old']['state'],'UNVERIFIED');self.assertEqual(events[1]['new']['value'],'151')
    def test_invalid_time_is_sticky_and_invalid_value_redacted(self):
        bad=fields(101,'UNITS','1',{'level':'151'});bad[1][9]='bogus';suffix=bad+fields(102,'UNITS','1',{'level':'152'})+fields(102,'UNITS','1',{'name':'access token invalid-example'})
        r,_=self.run_suffix(suffix);self.assertTrue(all(e['status']=='UNVERIFIED' for e in r.report['changes']));self.assertIsNone(r.report['changes'][-1]['new']['value']);self.assertNotIn('invalid-example',json.dumps(r.report));self.assertNotIn('invalid-example',r.checkpoint.body.decode());self.assertEqual(seed_reviewed(r.checkpoint.anchor,[HEADER]+self.base+suffix),r.checkpoint)
    def test_other_scope_interrupts_provisional_record(self):
        pair=fields(101,'UNITS','1',{'level':'151'});outside=fields(101,'UNITS','8',{'name':'OUTSIDE-ACCOUNT'},OTHER)
        r,_=self.run_suffix([pair[0]]+outside+[pair[1]]);self.assertEqual(r.report['changes'],[]);self.assertNotIn('OUTSIDE-ACCOUNT',r.checkpoint.body.decode());self.assertNotIn(OTHER,json.dumps(r.report))
    def test_other_scope_interrupts_membership(self):
        m=members(101,['1','3']);outside=fields(101,'UNITS','8',{'level':'2'},OTHER)
        with self.assertRaises(Refused):self.run_suffix(m[:1]+outside+m[1:])
        r,_=self.run_suffix(m[:1]+outside);self.assertEqual(r.report['changes'],[])
    def test_incomplete_corrupt_or_conflicting_membership(self):
        m=members(101,['1','3']);corrupt=copy.deepcopy(m);corrupt[1][8]='3,1'
        for bad in (m[:-1],corrupt,members(100,['1','3']),members(99,['1','2'])):
            with self.subTest(bad=bad),self.assertRaises(Refused):self.run_suffix(bad)
    def test_seed_checks_exact_chain_and_complete_membership(self):
        with self.assertRaises(Refused):seed_reviewed(self.prior,[HEADER]+self.base[:-1])
        altered=copy.deepcopy(self.base);altered[1][8]='149'
        with self.assertRaises(Refused):seed_reviewed(self.prior,[HEADER]+altered)
        partial=self.base+members(101,['1'])[:-1]
        with self.assertRaises(Refused):seed_reviewed(observe(partial,11),[HEADER]+partial)
    def test_failure_no_checkpoint_or_report(self):
        suffix=fields(101,'UNITS','1',{'level':'151'});end=observe(self.base+suffix,11);wrong=fields(101,'UNITS','1',{'level':'999'})
        with self.assertRaises(Refused):classify_interval(self.seed,lambda:end,lambda first,count:list(enumerate(wrong,first)))
        seq=iter([end,replace(end,observed_revision=50)])
        with self.assertRaises(Refused):classify_interval(self.seed,lambda:next(seq),lambda first,count:list(enumerate(suffix,first)))
        self.assertEqual(self.seed,seed_reviewed(self.prior,[HEADER]+self.base))
    def test_native_no_extra_reads_and_replay_across_restart(self):
        suffix=fields(101,'UNITS','1',{'level':'151'})+members(101,['1','3']);f=Fixture(self.base+suffix,11);reader=f.reader()
        raw=reader.read(self.prior);raw_calls=f.calls[:];f.calls.clear()
        result=reader.read_classified(self.seed);self.assertEqual(f.calls,raw_calls);self.assertEqual(raw['rows_read'],result.report['rows_read']);self.assertEqual(sum(LEDGER in x for x in f.calls),1)
        with tempfile.TemporaryDirectory() as d:
            store=ReviewReplayStore(Path(d)/'review');self.assertIsNone(store.load())
            with self.assertRaises(Refused):store.initialize(self.seed)
            store.initialize(self.seed,explicit=True);before=store.path.read_bytes()
            with self.assertRaises(Refused):store.acknowledge(self.seed,result)
            self.assertEqual(store.path.read_bytes(),before)
            fake=replace(result,report_bytes=result.report_bytes.replace(result.checkpoint.sha256.encode(),b'0'*64))
            with self.assertRaises(Refused):store.acknowledge(self.seed,fake,explicit=True)
            store.acknowledge(self.seed,result,explicit=True);reopened=ReviewReplayStore(store.path).load();self.assertEqual(reopened,result.checkpoint)
            with self.assertRaises(Refused):store.acknowledge(self.seed,result,explicit=True)
            extra=fields(102,'UNITS','1',{'level':'152'});second=Fixture(self.base+suffix+extra,12).reader().read_classified(reopened)
            self.assertEqual(second.report['changes'][0]['old']['value'],'151');self.assertEqual(second.report['changes'][0]['new']['value'],'152')
            self.assertEqual(store.load(),reopened);store.path.write_bytes(store.path.read_bytes()[:-1]+b' ')
            with self.assertRaises(Refused):store.load()
    def test_record_boundary_persists_across_cursor(self):
        p=fields(101,'UNITS','1',{'level':'151'});first,_=self.run_suffix(p[:1]);end=observe(self.base+p,12)
        second=classify_interval(first.checkpoint,lambda:end,lambda start,count:[(start,p[1])]);self.assertEqual(second.report['changes'][0]['new']['value'],'151')
    def test_exact_java_long_time_and_overflow(self):
        suffix=fields('+101','UNITS','1',{'level':'151'})+fields('000102','UNITS','1',{'level':'152'})+fields('9223372036854775808','UNITS','1',{'level':'153'})
        r,_=self.run_suffix(suffix);events=r.report['changes'];self.assertEqual([x['new']['recorded_at'] for x in events],['101','102','102']);self.assertEqual(events[-1]['status'],'UNVERIFIED')
    def test_mutated_page_object_cannot_forge_membership(self):
        # A later callback must not be able to mutate an already-hashed row
        # retained by the local membership parser. Pad so part crosses pages.
        valid=members(101,['1','3']);bad=copy.deepcopy(valid);bad[0][8]='bad-marker'
        pad=fields(101,'UNITS','8',{'level':'2'},OTHER)*249
        suffix=pad+bad;end=observe(self.base+suffix,11)
        # First page includes begin and part; the second mutates that object
        # after its original literal bytes entered the chain.
        def page(first,count):
            i=first-self.prior.rows-1
            if i: bad[0][8]=valid[0][8]
            return list(enumerate(suffix[i:i+count],first))
        with self.assertRaises(Refused):classify_interval(self.seed,lambda:end,page)
    def test_state_and_event_caps(self):
        with patch('classified_changes.MAX_EVENTS',0),self.assertRaises(Refused):self.run_suffix(fields(101,'UNITS','1',{'level':'151'}))
        with patch('classified_changes.MAX_FIELDS',1),self.assertRaises(Refused):seed_reviewed(self.prior,[HEADER]+self.base)
    def test_squad_and_sphere_literal_fields(self):
        suffix=fields(101,'SQUADS','0-0',{'slot_1_copy_id':'1','slot_1_leader':'true'})+fields(101,'SPHERES','3',{'stock':'4','type':'6'})
        r,_=self.run_suffix(suffix);self.assertEqual(r.report['change_count'],4);self.assertTrue(all(x['status']=='NEW' for x in r.report['changes']))
    def test_tampered_local_state_rejected(self):
        state=json.loads(self.seed.body);state['membership']['copies']=['999'];from staged import encode
        tampered=ReplayCheckpoint(self.prior,encode(state))
        with self.assertRaises(Refused):classify_interval(tampered,lambda:self.prior,lambda a,b:[])
    def test_production_sized_prefix_two_row_suffix(self):
        # Fictional 4,079-copy index, not a live account or remote benchmark.
        values=dict(unit_id='123',level='150',max_level='150',rarity='8',cost='50',bb_level='10',sbb_level='10',exp='100000',sphere_slots='2',omni_boost='3',elgif_id='12',evolution_id='124',imp_hp='100',imp_atk='100',imp_def='100',imp_rec='100',sp_spent='100',sp_available='0',sp_max='100',sp_selected_count='5',name='Fixture',type='Anima',element='Fire',locked='false',maxed='true')
        base=[];ids=[str(i) for i in range(1,4080)]
        for cid in ids:base.extend(fields(100,'UNITS',cid,values))
        base.extend(members(100,ids));prior=observe(base,10)
        start=time.perf_counter();seed=seed_reviewed(prior,[HEADER]+base);seed_ms=round((time.perf_counter()-start)*1000)
        self.assertEqual(len(json.loads(seed.body)['fields']),101975)
        suffix=fields(101,'UNITS','4079',{'level':'151'});f=Fixture(base+suffix,11)
        start=time.perf_counter();r=f.reader().read_classified(seed);replay_ms=round((time.perf_counter()-start)*1000)
        self.assertEqual(r.report['rows_read'],2);self.assertEqual(r.report['change_count'],1);self.assertEqual(r.report['changes'][0]['old']['value'],'150');self.assertEqual(sum(LEDGER in x for x in f.calls),1)
        self.assertEqual([x for x in f.calls if LEDGER in x],[f"'{LEDGER}'!A{prior.rows+1}:L{prior.rows+2}"])
        print(f'R204 synthetic scale: {prior.rows} prefix rows, 101975 fields, {len(seed.body)} checkpoint bytes, bootstrap {seed_ms} ms, 2-row replay {replay_ms} ms; 1 suffix range, zero prefix rereads.')
    def test_multi_page_and_unchanged(self):
        suffix=[]
        for i in range(601):suffix.extend(fields(101+i,'ACCOUNT','current',{'energy_now':'25'}))
        f=Fixture(self.base+suffix,11);r=f.reader().read_classified(self.seed)
        self.assertEqual(r.report['rows_read'],1202);self.assertEqual(r.report['change_count'],1);self.assertEqual(sum(LEDGER in x for x in f.calls),3)
        f.calls.clear();r2=f.reader().read_classified(r.checkpoint);self.assertEqual(r2.report['changes'],[]);self.assertEqual(sum(LEDGER in x for x in f.calls),0)

if __name__=='__main__':unittest.main()

"""Synthetic disk-backed recovery tests; no account, OAuth or network."""
import copy
import os
import tempfile
import unittest
from pathlib import Path
from staged import encode,digest,Refused
from shadow_stage import verified_mapping
from shadow_sync import LocalStore,stage,local_id
from grouped_verify import parse
from test_grouped_verify import fixture

class Crash(Exception):pass

def capture():
    m,data,tables=fixture()
    return m,data,tables

def changed(c):
    m,data,tables=copy.deepcopy(c)
    m['revision']+=1
    t=m['tables']['Metadata'];old=t['parts'][0]['file']
    # Replace one entity; its order and all unrelated content addresses survive.
    tables['Metadata'][1][1]='candidate changed'
    raw=encode([['scope',[tables['Metadata'][1]]]])
    new=digest(raw)+'.json'
    data[new]=raw; m['objects'][new]=len(raw);t['parts'][0]['file']=new
    t['sha256']=digest(encode(tables['Metadata']))
    if not any(old==p['file'] for x in m['tables'].values() for p in x['parts']) and not any(old in x['order'] for x in m['tables'].values()) and not any(old==p['file'] for p in m['index']):
        del data[old];del m['objects'][old]
    return m,data,tables

def pins(c):
    m,data,tables=c;raw=encode(m)
    return raw,digest(raw),m['revision'],{k:digest(encode(v)) for k,v in tables.items()}

def base(c,w):return (w,digest(w),*pins(c))

class Recovery(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup)
        self.store=LocalStore(self.tmp.name);self.c=capture()
    def run_stage(self,c=None,key='first',previous=None,fault=None):
        c=self.c if c is None else c
        return stage(*pins(c),lambda f,n:c[1].get(f,b''),self.store,key,previous,fault)
    def objects(self):return {p.name:p.read_bytes() for p in self.store.objects.glob('*.json')}
    def fail(self,point):
        def fault(at,name):
            if point==at:raise Crash(at)
        return fault
    def test_full_and_idempotent(self):
        w,r=self.run_stage();n=len(self.c[1])
        self.assertEqual(r['created_this_run'],n);self.assertFalse(r['freshness_verified']);self.assertFalse(r['write_authorized'])
        self.assertEqual(self.objects(),self.c[1])
        w2,r2=self.run_stage();self.assertEqual(w,w2);self.assertEqual(r2['created_this_run'],0);self.assertEqual(r2['resumed_verified'],n)
    def test_unchanged_new_plan(self):
        w,r=self.run_stage()
        w2,r2=self.run_stage(key='again',previous=base(self.c,w))
        self.assertEqual(w2,w);self.assertEqual(r2['reused'],len(self.c[1]));self.assertEqual(r2['planned_new'],0)
    def test_incremental_and_prior_preserved(self):
        w,r=self.run_stage();old=self.objects();c2=changed(self.c)
        w2,r2=self.run_stage(c2,'second',base(self.c,w))
        self.assertEqual(r2['planned_new'],1);self.assertEqual(r2['created_this_run'],1)
        self.assertEqual(r2['reused'],len(c2[1])-1)
        self.assertEqual(self.objects(),{**old,**c2[1]})
        self.assertEqual(set(verified_mapping(w,digest(w),*pins(self.c),self.store.read)),set(old))
        self.assertEqual(set(parse(w2)['drive_ids']),set(c2[1]))
    def test_crash_each_boundary(self):
        for point in ('after_intent','after_create','after_readback','after_checkpoint','before_finish'):
            with self.subTest(point=point),tempfile.TemporaryDirectory() as root:
                self.store=LocalStore(root)
                with self.assertRaises(Crash):self.run_stage(fault=self.fail(point))
                prior=self.objects();self.store=LocalStore(root)
                w,r=self.run_stage()
                self.assertEqual(self.objects(),self.c[1])
                self.assertEqual(r['created_this_run'],len(self.c[1])-len(prior))
                self.assertEqual(set(parse(w)['drive_ids']),set(self.c[1]))
    def test_pending_recovered_without_duplicate(self):
        with self.assertRaises(Crash):self.run_stage(fault=self.fail('after_create'))
        paths=list(self.store.objects.glob('*.json'));self.assertEqual(len(paths),1);inode=paths[0].stat().st_ino
        w,r=self.run_stage();self.assertTrue(r['resumed_pending']);self.assertEqual(r['existing_this_run'],1);self.assertEqual(paths[0].stat().st_ino,inode)
    def test_corrupt_pending_refused_without_overwrite(self):
        with self.assertRaises(Crash):self.run_stage(fault=self.fail('after_create'))
        p=next(self.store.objects.glob('*.json'));p.write_bytes(b'wrong')
        with self.assertRaises(Refused):self.run_stage()
        self.assertEqual(p.read_bytes(),b'wrong')
    def test_missing_completed_refused(self):
        with self.assertRaises(Crash):self.run_stage(fault=self.fail('after_checkpoint'))
        p=next(self.store.objects.glob('*.json'));p.unlink() # fixture fault injection only
        with self.assertRaises(Refused):self.run_stage()
        self.assertEqual(self.objects(),{})
    def test_corrupt_journal_refused(self):
        with self.assertRaises(Crash):self.run_stage(fault=self.fail('after_intent'))
        p=self.store.journal('first');p.write_bytes(b'{}')
        with self.assertRaises(Refused):self.run_stage()
        self.assertEqual(p.read_bytes(),b'{}')
    def test_plan_mismatch_refused(self):
        with self.assertRaises(Crash):self.run_stage(fault=self.fail('after_intent'))
        p=self.store.journal('first');old=p.read_bytes()
        with self.assertRaises(Refused):self.run_stage(changed(self.c))
        self.assertEqual(p.read_bytes(),old);self.assertEqual(self.objects(),{})
    def test_missing_or_corrupt_source_refused_before_intent(self):
        c=copy.deepcopy(self.c);c[1].pop(next(iter(c[1])))
        with self.assertRaises(Refused):self.run_stage(c)
        self.assertFalse(self.store.journal('first').exists());self.assertEqual(self.objects(),{})
    def test_base_pin_and_revision_refused(self):
        w,r=self.run_stage();old=self.objects();c2=changed(self.c);b=list(base(self.c,w));b[1]='0'*64
        with self.assertRaises(Refused):self.run_stage(c2,'bad',tuple(b))
        c2[0]['revision']=1
        with self.assertRaises(Refused):self.run_stage(c2,'bad',base(self.c,w))
        self.assertEqual(self.objects(),old)
    def test_no_external_ids_or_store(self):
        with self.assertRaises(Refused):self.store.read('external-provider-id-0000',1)
        with self.assertRaises(Refused):stage(*pins(self.c),lambda f,n:b'',object(),'bad')
        with self.assertRaises(Refused):self.run_stage(key='../outside')
    def test_concurrent_lock_refused(self):
        with self.store.locked():
            with self.assertRaises(Refused):self.run_stage()
        self.assertEqual(self.objects(),{})
    def test_symlink_refused(self):
        f=next(iter(self.c[1]));target=Path(self.tmp.name)/'outside';target.write_bytes(b'untouched')
        (self.store.objects/f).symlink_to(target)
        with self.assertRaises(OSError):self.run_stage()
        self.assertEqual(target.read_bytes(),b'untouched')
    def test_missing_prior_object_refuses_new_stage(self):
        w,r=self.run_stage();f=next(iter(self.c[1]));(self.store.objects/f).unlink()
        with self.assertRaises(Refused):self.run_stage(changed(self.c),'second',base(self.c,w))
        self.assertFalse(self.store.journal('second').exists())

if __name__=='__main__':unittest.main(verbosity=2)

"""Read-only consumer contract; all values fictional, no live pointer emitted."""
import copy,json,unittest
from staged import Grid,Refused,encode,digest
from reader import verify_bundle
from packed_publication import VERSION,LIVE_VERSION,plan_packed,verify_packed
from packed_details import pack,physical_digest
from test_reader import fixture,manifest,LONG

class PackedReaderTests(unittest.TestCase):
    def setUp(self):
        self.original=fixture()
        self.original['Unit details'][1][2]='🦋 literal =1 \\"'
        old,grids=manifest(self.original)
        self.old=old
        self.direct={k:copy.deepcopy(v) for k,v in self.original.items() if k!='Unit details'}
        self.p=json.loads(old)
        self.p['schema']=LIVE_VERSION;self.p['proof_scope']='FOREGROUND_CONFIRMED_LEDGER'
        self.packed,n,sha=pack(self.original['Unit details'])
        oldref=next(t for t in self.p['tables'] if t['name']=='Unit details')
        self.grids=[g for g in grids if g.id!=oldref['sheetId']]
        g=Grid(2**31-1,len(self.packed),3,'stage:new');self.grids.append(g)
        self.p['tables']=[dict(name='Unit details',rows=n,cols=6,sha256=sha,storage='packed') if t is oldref else t for t in self.p['tables']]
        self.p['packed_details']=dict(sheetId=g.id,owner=g.owner,rows=g.rows,cols=g.cols,sha256=physical_digest(self.packed))
    def verify(self,**kw):
        p=encode(self.p).decode();return verify_bundle(p,p,self.grids,self.direct,packed=self.packed,**kw)
    def test_legacy_parity_and_frozen_details(self):
        lp,lg=manifest(self.original,'FOREGROUND_CONFIRMED_LEDGER')
        legacy=verify_bundle(lp,lp,lg,self.original);packed=self.verify()
        self.assertEqual(packed.source_revision,legacy.source_revision)
        self.assertEqual(packed.source_sha256,legacy.source_sha256)
        self.assertEqual(packed.find('example'),legacy.find('example'))
        for key in (LONG,'2','3','999'):
            self.assertEqual(packed.copy(key),legacy.copy(key))
        self.assertEqual(packed.sphere('4'),legacy.sphere('4'))
        self.packed[2][2]='changed after verification'
        self.assertEqual(packed.copy(LONG),legacy.copy(LONG))
    def test_scope_separation_and_writer_refusal(self):
        with self.assertRaises(Refused):self.verify(synthetic=True)
        self.p['schema']=VERSION
        with self.assertRaises(Refused):self.verify()
        self.p['proof_scope']='OFFLINE_SYNTHETIC_ONLY'
        with self.assertRaises(Refused):self.verify()
        self.assertEqual(self.verify(synthetic=True).proof_scope,'OFFLINE_SYNTHETIC_ONLY')
        self.p['schema']=LIVE_VERSION;self.p['proof_scope']='FOREGROUND_CONFIRMED_LEDGER'
        p=encode(self.p).decode()
        with self.assertRaises(Refused):plan_packed(p,p,self.grids,self.direct,self.original,generation='next',source='d'*64,revision=222,old_packed=self.packed,synthetic=True)
    def test_pointer_moves_or_missing_payload(self):
        p=encode(self.p).decode()
        with self.assertRaises(Refused):verify_bundle(p,p+' ',self.grids,self.direct,packed=self.packed)
        with self.assertRaises(Refused):verify_bundle(p,p,self.grids,self.direct)
    def test_ownership_alias_and_shape(self):
        g=self.grids[-1];self.grids[-1]=Grid(g.id,g.rows,g.cols,'manual')
        with self.assertRaises(Refused):self.verify()
        self.grids[-1]=g
        self.p['packed_details']['sheetId']=self.p['tables'][0]['sheetId']
        with self.assertRaises(Refused):self.verify()
    def test_physical_and_logical_digests(self):
        self.packed[2][2]+=' '
        with self.assertRaises(Refused):self.verify()
        self.p['packed_details']['sha256']=physical_digest(self.packed)
        with self.assertRaises(Refused):self.verify()
    def test_metadata_source_mismatch(self):
        self.p['source_revision']=222
        with self.assertRaises(Refused):self.verify()
    def test_strict_pointer(self):
        p=encode(self.p).decode()
        for invalid in ('{',p.replace('"generation":"new"','"generation":"new","generation":"old"'),p+' '):
            with self.subTest(invalid=invalid[:20]),self.assertRaises(Refused):verify_bundle(invalid,invalid,self.grids,self.direct,packed=self.packed)
    def test_reject_invalid_manifest_types(self):
        self.p['packed_details']['owner']=None
        with self.assertRaises(Refused):self.verify()
        self.p['packed_details']['owner']='stage:new';self.p['tables'][0]=None
        with self.assertRaises(Refused):self.verify()

if __name__=='__main__':unittest.main()

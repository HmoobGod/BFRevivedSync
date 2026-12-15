import hashlib
import json
import struct
import unittest
from capture_reader import verify_bytes, _utf, FIXED, MAX_BYTES
from ledger_archive import HEADER
from staged import Refused


def fixture(scope='bulk-'+'a'*64, at='1796710000000', records=None):
    count='2'; records=records if records is not None else [
        ('ACCOUNT','current',{'unit_box_used':count}),
        ('ITEMS','7',{'owned':'2','type':'1'}),
        ('SPHERES','8',{'stock':'1','type':'3'}),
        ('SQUADS','1-2',{'deck_type':'1','number':'2','slot_1_copy_id':'1'}),
        ('UNITS','1',{'dual_bb':'true','name':'Fixture 🦋','unit_id':'100'}),
        ('UNITS','2',{'unit_id':'100'})]
    records=sorted(records,key=lambda r:r[0]+':'+r[1]); count=str(sum(r[0]=='UNITS' for r in records))
    h=hashlib.sha256(_utf('bf-my-summoner-bulk-v2')+_utf(scope)+struct.pack('>qi',int(at),int(count)))
    for cat,ident,fields in records:
        h.update(_utf(cat)+_utf(ident)+struct.pack('>i',len(fields)))
        for k,v in sorted(fields.items()): h.update(_utf(k)+_utf(v))
    batch='provisional-'+h.hexdigest()
    def row(cat,rec,field,value,status):
        return [batch,scope,cat,at,'PROVISIONAL_PARTIAL',rec,at if rec else '',field,value,at if field else '','MY_SUMMONER_BULK_PROFILE',status]
    rows=[HEADER[:],row('UNITS','','bulk_count_evidence',count,'PROVISIONAL_SNAPSHOT')]
    for cat,ident,fields in records:
        rec='bulk-'+ident; rows.append(row(cat,rec,'','','PROVISIONAL_RECORD'))
        rows.extend(row(cat,rec,k,v,'PROVISIONAL_FIELD') for k,v in sorted(fields.items()))
    meta={'observed_at':at,'owned_copy_count':count,'scope_status':'UNVERIFIED' if scope=='UNVERIFIED' else 'INSTALLATION_LOCAL_OPAQUE_SCOPE',**FIXED}
    return {'Metadata':[['key','value']]+[list(x) for x in meta.items()],'Captured observations':rows}


def raw(doc): return json.dumps(doc,ensure_ascii=False,separators=(',',':')).encode()


class CaptureReaderTest(unittest.TestCase):
    def test_modified_utf(self):
        self.assertEqual(_utf('A\0é🦋'),bytes.fromhex('000b41c080c3a9eda0beedb68b'))
    def test_summary_and_exact_file_hash(self):
        data=raw(fixture()); h=hashlib.sha256(data).hexdigest(); report=verify_bytes(data,h)
        self.assertTrue(report['expected_file_sha256_matched']); self.assertTrue(report['snapshot_digest_matched'])
        self.assertEqual(report['record_counts'],{'ACCOUNT':1,'ITEMS':1,'SPHERES':1,'SQUADS':1,'UNITS':2})
        self.assertEqual(report['known_field_counts']['UNITS'],{'dual_bb':1,'name':1,'unit_id':2})
        self.assertFalse(report['account_ownership_verified']); self.assertFalse(report['live_freshness_verified'])
        self.assertNotIn('Fixture',json.dumps(report)); self.assertNotIn('bulk-'+'a'*64,json.dumps(report))
    def test_unverified_scope(self):
        r=verify_bytes(raw(fixture('UNVERIFIED')));self.assertEqual(r['scope_status'],'UNVERIFIED');self.assertFalse(r['expected_file_sha256_matched'])
    def test_hash_mismatch(self):
        with self.assertRaises(Refused):verify_bytes(raw(fixture()),'0'*64)
    def test_invalid_bytes(self):
        for data in (b'',b'{',b'\xff',b'{"Metadata":[],"Metadata":[]}',b' '* (MAX_BYTES+1)):
            with self.subTest(size=len(data)),self.assertRaises(Refused):verify_bytes(data)
    def test_metadata_refusals(self):
        for key,value in [('owned_copy_count','1'),('scope_status','UNVERIFIED'),('review_status','ACKNOWLEDGED'),('spreadsheet_status','VERIFIED'),('observed_at','01')]:
            d=fixture();next(r for r in d['Metadata'] if r[0]==key)[1]=value
            with self.subTest(key=key),self.assertRaises(Refused):verify_bytes(raw(d))
    def test_record_boundaries(self):
        for mutate in (lambda r:r.pop(2),lambda r:r.append(r[-1][:]),lambda r:r.pop(),lambda r:r.reverse(),lambda r:r[1].__setitem__(8,'1'),lambda r:r[3].__setitem__(8,'3'),lambda r:r[-1].__setitem__(5,'bulk-9'),lambda r:r[-1].__setitem__(9,'1')):
            d=fixture();mutate(d['Captured observations'])
            with self.assertRaises(Refused):verify_bytes(raw(d))
    def test_value_tampering(self):
        d=fixture();d['Captured observations'][-1][8]='101'
        with self.assertRaisesRegex(Refused,'snapshot digest mismatch'):verify_bytes(raw(d))
    def test_unsupported_field(self):
        d=fixture();d['Captured observations'][-1][7]='unknown_field'
        with self.assertRaises(Refused):verify_bytes(raw(d))
    def test_nonliteral_cells(self):
        d=fixture();d['Captured observations'][-1][8]=100
        with self.assertRaises(Refused):verify_bytes(raw(d))
    def test_wrong_schema_or_duplicate_metadata(self):
        d=fixture();d['Metadata'][-1]=d['Metadata'][-2][:]
        with self.assertRaises(Refused):verify_bytes(raw(d))
        d=fixture();d['extra']=[]
        with self.assertRaises(Refused):verify_bytes(raw(d))

if __name__=='__main__':unittest.main()

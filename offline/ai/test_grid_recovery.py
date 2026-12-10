import copy
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile
from staged import digest, encode, Refused
from grid_recovery import build, verify, restore_grid, file_digest, capacity_scenarios

class RecoveryTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory(); self.addCleanup(self.tmp.cleanup)
        p=Path(self.tmp.name); self.x=p/'source.xlsx'; self.a=p/'audit.json'; self.z=p/'recovery.zip'; self.out=p/'grid.jsonl'
        self.rows=[['header','id'],['René','001'],['','']]
        self.audit={'grids':[dict(sheet_id=7,title='BF AI 7 fg-1',rows=3,cols=2,sha256=digest(encode(self.rows)),active=False,published_digest_verified=False)]}
        with ZipFile(self.x,'w') as z:
            z.writestr('xl/workbook.xml','<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="BF AI 7 fg-1" r:id="rId1"/></sheets></workbook>')
            z.writestr('xl/_rels/workbook.xml.rels','<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Target="worksheets/sheet1.xml"/></Relationships>')
            z.writestr('xl/worksheets/sheet1.xml','<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>header</t></is></c><c r="B1" t="inlineStr"><is><t>id</t></is></c></row><row r="2"><c r="A2" t="inlineStr"><is><t>René</t></is></c><c r="B2" t="inlineStr"><is><t>001</t></is></c></row></sheetData></worksheet>')
        self.a.write_bytes(encode(self.audit)); self.xh=file_digest(self.x); self.ah=file_digest(self.a)
    def create(self): return build(self.x,self.xh,self.a,self.ah,self.z)
    def test_roundtrip_scope(self):
        r=self.create(); m=verify(self.z,r,self.a,self.ah,self.xh)
        self.assertFalse(m['delete_authorized']); self.assertFalse(m['native_ownership_verified']); self.assertFalse(m['historical_manifests_verified'])
        v=restore_grid(self.z,r,self.a,self.ah,self.xh,7,self.out)
        self.assertEqual(self.out.read_bytes(),b''.join(encode(row)+b'\n' for row in self.rows))
        self.assertEqual(v['literal_sha256'],self.audit['grids'][0]['sha256'])
        with self.assertRaises(FileExistsError): restore_grid(self.z,r,self.a,self.ah,self.xh,7,self.out)
    def test_receipts(self):
        with self.assertRaises(Refused): build(self.x,'a'*64,self.a,self.ah,self.z)
        with self.assertRaises(Refused): build(self.x,self.xh,self.a,'b'*64,self.z)
        r=self.create()
        with self.assertRaises(Refused): verify(self.z,'c'*64,self.a,self.ah,self.xh)
        with self.assertRaises(FileExistsError): self.create()
    def test_tampered_archive_even_with_new_outer_hash(self):
        r=self.create()
        with ZipFile(self.z,'a') as z: z.writestr('unapproved.json','{}')
        with self.assertRaises(Refused): verify(self.z,file_digest(self.z),self.a,self.ah,self.xh)
    def test_grid_digest_mismatch(self):
        self.audit['grids'][0]['sha256']='f'*64; self.a.write_bytes(encode(self.audit)); self.ah=file_digest(self.a)
        with self.assertRaises(Refused): self.create()
        self.assertFalse(self.z.exists())
    def test_capacity(self):
        g=self.audit['grids'][0]; g.update(active=True,published_digest_verified=True)
        grids=[dict(g,sheet_id=i,title='BF AI '+str(i)+' fg-1') for i in range(1,9)]
        old=dict(g,sheet_id=99,title='BF AI 99 fg-0',active=False,published_digest_verified=False)
        r=capacity_scenarios({'grids':grids+[old]},9999995)
        self.assertEqual(r['remaining'],5); self.assertEqual(r['full_generation_projected'],10000043)
        self.assertTrue(all(not x['fits'] and x['exact_inactive_digest_match'] for x in r['single_table']))
        self.assertFalse(r['delete_authorized'])

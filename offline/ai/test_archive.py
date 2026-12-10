import json
import tempfile
import unittest
from pathlib import Path
from archive import archive_bytes, restore_bytes, save_private, restore_private
from staged import Grid, Refused, digest, encode
from test_reader import fixture, manifest, LONG

class ArchiveTests(unittest.TestCase):
    def setUp(self):
        self.t = fixture(); self.p, self.g = manifest(self.t)
    def body(self):
        return archive_bytes(self.p,self.p,self.g,self.t,synthetic=True)
    def test_restore_exact(self):
        body=self.body(); p,g,t,inv=restore_bytes(body,digest(body),synthetic=True)
        self.assertEqual((p,g,t),(self.p,tuple(self.g),self.t))
        self.assertEqual(inv.copy(LONG)['details'][0]['value'],'150')
        self.assertEqual(inv.copy('3')['details'][0]['value'],'149')
    def test_receipt_and_table_tampering(self):
        body=self.body()
        with self.assertRaises(Refused): restore_bytes(body+b' ',digest(body),synthetic=True)
        d=json.loads(body); d['tables']['Unit details'][1][2]='151'; bad=encode(d)
        with self.assertRaises(Refused): restore_bytes(bad,digest(bad),synthetic=True)
    def test_moving_pointer_wrong_owner(self):
        with self.assertRaises(Refused): archive_bytes(self.p,self.p+' ',self.g,self.t,synthetic=True)
        g=list(self.g); g[1]=Grid(g[1].id,g[1].rows,g[1].cols,'manual')
        with self.assertRaises(Refused): archive_bytes(self.p,self.p,g,self.t,synthetic=True)
    def test_private_file_no_overwrite(self):
        with tempfile.TemporaryDirectory() as tmp:
            path=Path(tmp)/'archive.json'; receipt=save_private(path,self.p,self.p,self.g,self.t,synthetic=True)
            self.assertEqual(restore_private(path,receipt,synthetic=True)[2],self.t)
            with self.assertRaises(FileExistsError): save_private(path,self.p,self.p,self.g,self.t,synthetic=True)
            self.assertEqual(digest(path.read_bytes()),receipt)
    def test_scope_and_unrelated_grids(self):
        body=archive_bytes(self.p,self.p,self.g+[Grid(999,9,9,'manual')],self.t,synthetic=True)
        self.assertEqual(len(restore_bytes(body,digest(body),synthetic=True)[1]),9)
        with self.assertRaises(Refused): restore_bytes(body,digest(body))

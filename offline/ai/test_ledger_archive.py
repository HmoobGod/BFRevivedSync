import hashlib
import tempfile
import unittest
from pathlib import Path
from ledger_archive import HEADER, save, verify
from staged import Refused

TRACKER='BFRevivedAcceptanceFixture'

def rows(n):
    yield list(HEADER)
    for i in range(1,n):
        yield [str(i),'fictional','UNITS','100','complete',str(i),'100','name','Unit 🦋\n=1','100','fixture','PROVISIONAL_FIELD']

# Independent oracle, same byte layout as Java's ordered history chain.
def source(data, revision=20):
    sha=bytes(32);count=0
    for row in data:
        if count:
            cells=[v.encode('utf-8') for v in row]
            sha=hashlib.sha256(sha+b''.join(len(v).to_bytes(4,'big')+v for v in cells)).digest()
        count+=1
    return dict(tracker=TRACKER,sheet_id=1,revision=revision,rows=count,history_sha256=sha.hex())

class LedgerArchiveTest(unittest.TestCase):
    def test_roundtrip_and_append(self):
        data=list(rows(30));receipt=source(data);full=list(rows(34));target=source(full,21)
        self.assertEqual(receipt["history_sha256"],"4db573bdbf32e643d43802ac69ca814f45eaa138b7d69520bc511756da664525")
        with tempfile.TemporaryDirectory() as td:
            p=Path(td)/'archive.zip';sha=save(p,iter(data),receipt,receipt)
            a=verify(p,sha,receipt,tail=iter(full[30:]),target=target)
            self.assertEqual(a['verified_rows'],34);self.assertEqual(a['verified_history_sha256'],target['history_sha256'])
            self.assertFalse(a['delete_authorized']);self.assertFalse(a['write_authorized']);self.assertFalse(a['pending_state_verified'])
            with self.assertRaises(Refused):verify(p,sha,receipt,tail=iter(reversed(full[30:])),target=target)
            with self.assertRaises(Refused):verify(p,sha,receipt,tail=iter(full[31:]),target=target)
            with self.assertRaises(Refused):verify(p,sha,receipt,tail=iter(full[30:]),target=dict(target,sheet_id=2))
            with self.assertRaises(FileExistsError):save(p,iter(data),receipt,receipt)
            self.assertEqual(verify(p,sha,receipt)['verified_rows'],30)
            p.write_bytes(p.read_bytes()+b'extra')
            with self.assertRaises(Refused):verify(p,sha,receipt)
    def test_reject_source_mismatch(self):
        data=list(rows(4));r=source(data)
        with tempfile.TemporaryDirectory() as td:
            p=Path(td)/'archive.zip'
            with self.assertRaises(Refused):save(p,iter(data),r,dict(r,revision=21))
            self.assertFalse(p.exists())
            with self.assertRaises(Refused):save(p,iter(data[:-1]),r,r)
            self.assertFalse(p.exists())
            data[2][8]='different'
            with self.assertRaises(Refused):save(p,iter(data),r,r)
            self.assertFalse(p.exists())
    def test_production_shape(self):
        n=162534;r=source(rows(n))
        with tempfile.TemporaryDirectory() as td:
            p=Path(td)/'archive.zip';sha=save(p,rows(n),r,r)
            self.assertEqual(verify(p,sha,r)['verified_rows'],n)
            print('R160 archived',n,'fictional literal rows,',p.stat().st_size,'bytes, exact ordered digest verified')
if __name__=='__main__':unittest.main()

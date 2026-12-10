import unittest
from staged import Grid, Refused
from test_reader import fixture, manifest
from retention import retention

class RetentionTests(unittest.TestCase):
    def test_unknown_and_pending(self):
        t=fixture(); p,g=manifest(t); g=list(g)+[Grid(99999,100,8,'stage:older')]
        r=retention(p,p,g,t,planned=[(10,10)],synthetic=True)
        self.assertEqual(r['grids'][-1]['state'],'PROTECTED_PENDING_UNKNOWN')
        self.assertFalse(r['delete_authorized'])
        r=retention(p,p,g,t,pending_ids=[99999],synthetic=True)
        self.assertEqual(r['grids'][-1]['state'],'PROTECTED_PENDING')
        r=retention(p,p,g,t,pending_ids=[],synthetic=True)
        self.assertEqual(r['grids'][-1]['state'],'PROTECTED_NO_VERIFIED_ARCHIVE')
        with self.assertRaises(Refused): retention(p,p,g,t,pending_ids=[99998],synthetic=True)

    def test_refuse_changed_pointer(self):
        t=fixture();p,g=manifest(t)
        with self.assertRaises(Refused): retention(p,p+' ',g,t,synthetic=True)

    def test_archive_review_never_authorizes_deletion(self):
        import json
        t=fixture();p,g=manifest(t)
        old=json.loads(p); old['generation']='archived'
        for r in old['tables']:
            r['sheetId']+=1000; r['owner']='stage:archived'
        old_g=[g[0]]+[Grid(r['sheetId'],r['rows'],r['cols'],r['owner']) for r in old['tables']]
        old_p=json.dumps(old)
        live=list(g)+old_g[1:]
        report=retention(p,p,live,t,pending_ids=[],archives=[(old_p,old_g,t)],synthetic=True)
        self.assertEqual(sum(r['state']=='ARCHIVE_VERIFIED_REVIEW_ONLY' for r in report['grids']),8)
        self.assertFalse(report['delete_authorized'])
        self.assertEqual(report['deletes'],0)
        import copy
        bad=copy.deepcopy(t);bad['Unit builds'][1][1]='999'
        with self.assertRaises(Refused): retention(p,p,live,t,pending_ids=[],archives=[(old_p,old_g,bad)],synthetic=True)

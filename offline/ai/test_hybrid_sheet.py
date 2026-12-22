import unittest
from copy import deepcopy
from hybrid_sheet import plan, CATS, SID
from staged import Refused


class Hybrid(unittest.TestCase):
    def setUp(self):
        self.a=({'observed_at':'1','file_sha256':'a'},'same',
                {(c,'bulk-1'):{'name':'=literal'} for c in CATS})
        self.b=deepcopy(self.a)
        self.b[0].update(observed_at='2',file_sha256='b')
        self.b[2]['UNITS','bulk-2']={'name':'duplicate'}
        self.b[2]['ITEMS','bulk-1']['stock']='2'
        self.req,self.rows=plan(None,self.a,[],100)

    def test_delta(self):
        self.assertEqual(self.req[0]['addSheet']['properties']['sheetId'],SID)
        self.assertIn("'stringValue': '=literal'",str(self.req))
        req,target=plan(self.a,self.b,self.rows,200)
        self.assertEqual(sum(len(x.get('updateCells',{}).get('rows',[])) for x in req),3)
        self.assertEqual(plan(self.b,self.b,target,300)[0],[])

    def test_protect(self):
        for mutate in [lambda x:x[2].pop(('UNITS','bulk-1')),
                       lambda x:x[2]['ITEMS','bulk-1'].pop('name'),
                       lambda x:x[0].update(observed_at='0')]:
            b=deepcopy(self.b)
            mutate(b)
            with self.assertRaises(Refused):
                plan(self.a,b,self.rows,100)
        with self.assertRaises(Refused):
            plan(self.a,self.b,self.rows,10000000)
        with self.assertRaises(Refused):
            plan(None,self.b,self.rows,100)
        self.rows[2][2]='Manual change'
        with self.assertRaises(Refused):
            plan(self.a,self.b,self.rows,100)

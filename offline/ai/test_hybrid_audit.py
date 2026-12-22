import unittest
from copy import deepcopy

from hybrid_audit import audit
from hybrid_sheet import CATS,plan
from staged import Refused


class Audit(unittest.TestCase):
    def setUp(self):
        self.a=({'observed_at':'1','file_sha256':'a'},'same',
                {(c,'bulk-1'):{'name':'sample'} for c in CATS})
        _,self.rows=plan(None,self.a,[],0)
        _,self.base=audit(self.a,self.rows,'latest','archive',(1,2,3),1000)

    def check(self,rows,versions=(1,2,3),fid='latest'):
        return audit(self.a,rows,fid,'archive',versions,1000,self.base)[0]

    def test_repeat(self):
        rows=deepcopy(self.rows)
        rows[2][3]=None
        rows[3]=rows[3][:3]
        self.assertEqual(self.check(rows)['expected_rows_written'],0)
        with self.assertRaises(Refused):
            self.check(rows,(1,2,4))

    def test_delta(self):
        b=deepcopy(self.a)
        b[0].update(observed_at='2',file_sha256='b')
        b[2]['ITEMS','bulk-1']['stock']='3'
        b[2]['UNITS','bulk-1']['imp_hp']='7'
        b[2]['UNITS','bulk-2']={'name':'sample'}
        _,rows=plan(self.a,b,self.rows,1000)
        result,_=audit(b,rows,'latest','new',(2,3,4),1013,self.base)
        self.assertEqual(result['changed_records'],3)
        self.assertEqual(result['expected_rows_written'],3)
        with self.assertRaises(Refused):
            audit(b,rows,'latest','archive',(2,3,4),1013,self.base)
        rows[2],rows[3]=rows[3],rows[2]
        with self.assertRaises(Refused):
            audit(b,rows,'latest','new',(2,3,4),1013,self.base)

    def test_drift(self):
        with self.assertRaises(Refused):
            self.check(self.rows,fid='replacement')
        for value in ['manual',12,'=A1',False]:
            rows=deepcopy(self.rows)
            rows[2][2]=value
            with self.assertRaises(Refused):
                self.check(rows)
        with self.assertRaises(Refused):
            self.check(self.rows[:-1]+[self.rows[2]])

    def test_history_and_return(self):
        from hybrid_audit import history_target
        b=deepcopy(self.a)
        b[0].update(observed_at='2',file_sha256='b')
        b[2]['UNITS','bulk-2']=b[2].pop(('UNITS','bulk-1'))
        rows=history_target(self.base,b)
        position=next(i for i,r in enumerate(rows) if r[0]=='UNITS_HISTORY')
        self.assertEqual(rows[position][1:],self.rows[position][1:])
        result,second=audit(b,rows,'latest','new',(2,3,4),1013,self.base)
        self.assertEqual(result['historical_units'],1)
        self.assertEqual(audit(b,rows,'latest','new',(2,3,4),1013,second)[0]['expected_rows_written'],0)
        with self.assertRaises(Refused):
            audit(b,rows,'latest','new',(2,3,4),1013)
        wrong=deepcopy(rows)
        wrong[position][2]='changed'
        with self.assertRaises(Refused):
            audit(b,wrong,'latest','new',(2,3,4),1013,self.base)
        c=deepcopy(b)
        c[0].update(observed_at='3',file_sha256='c')
        c[2]['UNITS','bulk-1']={'name':'returned'}
        restored=history_target(second,c)
        self.assertEqual(restored[position][:3],['UNITS','bulk-1','returned'])
        self.assertEqual(len(restored),len(rows))
        audit(c,restored,'latest','third',(3,4,5),1013,second)

    def test_live_adapter(self):
        from unittest.mock import Mock,patch
        import hybrid_audit as h
        files=Mock()
        files.files.return_value=files
        files.get_media.return_value.execute.return_value=b'x'
        fingerprint='a'*64
        self.a[0]['file_sha256']=fingerprint
        self.rows[0][1]=fingerprint
        def metadata(fileId,**kwargs):
            response=Mock()
            response.execute.return_value=dict(id=fileId,parents=[fileId],ownedByMe=True,
                shared=False,trashed=False,version='1',size=1,sha256Checksum=fingerprint,
                name='latest-account.json' if fileId=='l' else 'BF-Revived-1-'+fingerprint[:12]+'.json')
            return response
        files.get.side_effect=metadata
        with patch.multiple(h,TRACKER=h.digest('t'),ROOT=h.digest('l'),HISTORY=h.digest('h'),
                            _verify_capture=Mock(return_value=self.a),read=Mock(return_value=(self.rows,1000))):
            res,prior=h.verify_live(Mock(),files,'t','l','h')
            self.assertEqual(res['records'],5)
            res,_=h.verify_live(Mock(),files,'t','l','h',prior)
            self.assertEqual(res['expected_rows_written'],0)
            changed=metadata('l')
            changed.execute.return_value['version']='2'
            files.get.side_effect=[metadata(k) for k in 'lht']+[changed,metadata('h'),metadata('t')]
            with self.assertRaises(Refused):
                h.verify_live(Mock(),files,'t','l','h')
            files.update.assert_not_called()

import tempfile,unittest,json,copy
from pathlib import Path
from staged import Grid,Refused,Interrupted,FileJournal,encode
from test_reader import fixture,manifest,LONG
from reader import verify_bundle
from test_staged import Memory
from compact_reader import migrate_v2,verify_versioned,publish_migration

class MigrationMemory(Memory):
    synthetic_only=True
    def __init__(self,p,tables,path):
        super().__init__(p);self.direct={k:copy.deepcopy(v) for k,v in tables.items() if k!='Unit details'};self.path=path
    def compact_observation(self,pointer):
        p=json.loads(pointer);o=p['overlay']
        def rows(t):return [[self.cells.get((t['sheetId'],i,j),'') for j in range(t['cols'])] for i in range(t['rows'])]
        return self.grids,self.direct,rows(o['index']),rows(o['descriptors']),{'base':self.path}

class CompactReaderTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup);self.w=Path(self.tmp.name);self.t=fixture();self.old,self.g=manifest(self.t);self.path=self.w/'base';self.path.write_bytes(b''.join(encode(r)+b'\n' for r in self.t['Unit details']))
        self.p,self.state=migrate_v2(self.old,self.old,self.g,self.t,self.path,generation='compact',index_id=300,descriptor_id=301,synthetic=True)
        self.new=self.p.pointer.rows[0][0]
    def read(self,b):
        g,t,i,d,paths=b.compact_observation(self.new);return verify_versioned(self.new,self.new,g,t,synthetic=True,index=i,descriptors=d,paths=paths)
    def test_legacy_and_explicit_migration(self):
        old=verify_versioned(self.old,self.old,self.g,self.t,synthetic=True)
        b=MigrationMemory(self.p,self.t,self.path);publish_migration(self.p,b,FileJournal(self.w/'journal'));new=self.read(b)
        self.assertEqual(old.find('example'),new.find('example'));self.assertEqual(old.copy(LONG)['details'],new.copy(LONG)['details']);self.assertEqual(old.copy('3')['details'],new.copy('3')['details']);self.assertEqual(old.sphere('4'),new.sphere('4'));self.assertEqual(len(b.posts),3)
        g,t,i,d,paths=b.compact_observation(self.new)
        with self.assertRaises(Refused):verify_bundle(self.new,self.new,g,self.t,synthetic=True)
        with self.assertRaises(Refused):verify_versioned(self.new,self.new,g,t,index=i,descriptors=d,paths=paths)
        with self.assertRaises(Refused):verify_versioned(self.new,self.new+' ',g,t,synthetic=True,index=i,descriptors=d,paths=paths)
    def test_lost_ack_recovery(self):
        for lost in (1,3):
            b=MigrationMemory(self.p,self.t,self.path);original=b.write;j=self.w/f'journal{lost}'
            def write(c):
                original(c)
                if len(b.posts)==lost:raise Interrupted('lost ack')
            b.write=write
            with self.assertRaises(Interrupted):publish_migration(self.p,b,FileJournal(j))
            b.write=original;publish_migration(self.p,b,FileJournal(j));self.assertEqual(len(b.posts),3);self.assertEqual(len(set(b.posts)),3);self.read(b)
    def test_retained_conflict_refuses_pointer(self):
        for alteration in ('table','owner','source','pointer'):
            b=MigrationMemory(self.p,self.t,self.path);original=b.write;original_bytes=self.path.read_bytes()
            def write(c):
                original(c)
                if len(b.posts)==2:
                    if alteration=='table':b.direct['Current roster'][1][2]='changed'
                    elif alteration=='owner':b.grids=tuple(Grid(g.id,g.rows,g.cols,'manual') if g.id==105 else g for g in b.grids)
                    elif alteration=='source':self.path.write_bytes(original_bytes.replace(b'150',b'151'))
                    else:b.cells[(99,0,0)]='external'
            b.write=write
            try:
                with self.assertRaises(Refused):publish_migration(self.p,b,FileJournal(self.w/f'journal-{alteration}'))
                self.assertNotIn((99,0),b.posts)
            finally:self.path.write_bytes(original_bytes)
    def test_scope_and_capacity(self):
        with self.assertRaises(Refused):migrate_v2(self.old,self.old,self.g,self.t,self.path,generation='compact',index_id=300,descriptor_id=301)
        g=self.g+[Grid(1,10_000_000,1,'manual')]
        with self.assertRaises(Refused):migrate_v2(self.old,self.old,g,self.t,self.path,generation='compact',index_id=300,descriptor_id=301,synthetic=True)

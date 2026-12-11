import copy,json,unittest
from staged import Grid,Refused,Interrupted,encode,digest,BOOK_CELLS
from packed_details import pack,unpack,HEADER,PART_BYTES
from packed_publication import plan_packed,verify_packed,publish_packed
from test_reader import fixture,manifest,LONG
from test_staged import Memory,Journal

class PackedBook(Memory):
    synthetic_only=True
    def __init__(self,p,old,old_tables):
        super().__init__(p)
        for t in json.loads(old)['tables']:
            for i,row in enumerate(old_tables[t['name']]):
                for j,v in enumerate(row):self.cells[t['sheetId'],i,j]=v
    def rows(self,ref):
        return [[self.cells.get((ref['sheetId'],i,j),'') for j in range(ref['cols'])] for i in range(ref['rows'])]
    def packed_observation(self,pointer):
        p=json.loads(pointer);return self.grids,{t['name']:self.rows(t) for t in p['tables'] if 'sheetId' in t},self.rows(p['packed_details'])

class PackedRowBook:
    """Full-size exclusive simulator with row storage; manual grids are never read or written."""
    synthetic_only=True
    def __init__(self,p,old,old_tables):
        self.p=p;self.grids=p.grids;self.rev=p.revision;self.posts=[]
        self.data={t['sheetId']:[list(row) for row in old_tables[t['name']]] for t in json.loads(old)['tables']}
        self.data[p.pointer.sheet]=[[old]];self.old_ids=set(self.data)-{p.pointer.sheet}
    def inspect(self):return self.rev,self.p.source,self.grids
    def read(self,c):
        rows=self.data.get(c.sheet)
        return tuple(tuple(rows[i]) if rows is not None and rows[i] is not None else ('',)*c.width for i in range(c.start,c.end))
    def write(self,c):
        if c.sheet in self.old_ids:raise AssertionError('retained grid write')
        g=next(g for g in self.grids if g.id==c.sheet)
        rows=self.data.setdefault(c.sheet,[None]*g.rows)
        rows[c.start:c.end]=[list(r) for r in c.rows];self.rev+=1;self.posts.append((c.sheet,c.start))
    def packed_observation(self,pointer):
        p=json.loads(pointer)
        return self.grids,{t['name']:self.data[t['sheetId']] for t in p['tables'] if 'sheetId' in t},self.data[p['packed_details']['sheetId']]

def advance(t,rev=330):
    t=copy.deepcopy(t);meta=dict(t['Metadata'][1:]);meta.update(ledger_revision=str(rev),final_revision=str(rev));t['Metadata']=[['key','value']]+[list(x) for x in meta.items()];return t

class PackedTests(unittest.TestCase):
    def test_codec_unicode_and_long_cells(self):
        rows=[HEADER,[LONG,'level','🦋'*5000+'\n=1','LAST_RECORDED','10','fixture'],[LONG,'name','quote"\\','UNKNOWN','',''],['3','level','149','HISTORICAL_LAST_RECORDED','8','fixture']]
        packed,n,h=pack(rows);out=[];unpack(packed,n,h,out.append);self.assertEqual(out,rows);self.assertEqual(h,digest(encode(rows)));self.assertTrue(all(len(r[2].encode())<=PART_BYTES for r in packed[1:]));self.assertGreater(len(packed),4)
        for change in ('part','payload','duplicate','split','header'):
            b=copy.deepcopy(packed)
            if change=='part':b[2][1]='999'
            elif change=='payload':b[2][2]+='x'
            elif change=='duplicate':b.append(b[1])
            elif change=='split':b[2][2],b[3][2]=b[2][2][:-1],b[2][2][-1]+b[3][2]
            else:b[0][1]='wrong'
            with self.subTest(change=change),self.assertRaises(Refused):unpack(b,n,h)
        with self.assertRaises(Refused):pack(rows+[rows[1]])
    def test_pointer_last_recovery_and_reuse(self):
        old=fixture();ptr,g=manifest(old);target=advance(old);target['Unit details'][1][2]='151'
        p,m=plan_packed(ptr,ptr,g,old,target,generation='packed',source='d'*64,revision=330,synthetic=True)
        b=PackedBook(p,ptr,old);j=Journal();original=b.write
        def write(c):
            original(c)
            if c==p.pointer:raise Interrupted('lost pointer ack')
        b.write=write
        with self.assertRaises(Interrupted):publish_packed(p,b,j)
        b.write=original;publish_packed(p,b,j);self.assertEqual(len(b.posts),len(set(b.posts)))
        current=p.pointer.rows[0][0];grids,tables,packed=b.packed_observation(current)
        inv=verify_packed(current,current,grids,tables,packed,synthetic=True);self.assertEqual(inv.copy(LONG)['details'][0]['value'],'151');self.assertEqual(inv.copy('3')['details'][0]['state'],'HISTORICAL_LAST_RECORDED');self.assertEqual(inv.sphere('4')[0]['availability_state'],'UNKNOWN')
        q,n=plan_packed(current,current,grids,tables,advance(target,340),generation='again',source='e'*64,revision=340,synthetic=True,old_packed=packed)
        self.assertEqual(json.loads(current)['packed_details'],json.loads(q.pointer.rows[0][0])['packed_details']);self.assertEqual(n['added'],len(target['Metadata'])*2);self.assertEqual(len(q.chunks),1)
        bad=copy.deepcopy(packed);bad[2][2]+=' '
        with self.assertRaises(Refused):verify_packed(current,current,grids,tables,bad,synthetic=True)
        with self.assertRaises(Refused):verify_packed(current,current,grids,tables,packed)
    def test_conflict_before_pointer(self):
        old=fixture();ptr,g=manifest(old);target=advance(old);target['Unit details'][1][2]='152'
        p,m=plan_packed(ptr,ptr,g,old,target,generation='conflict',source='d'*64,revision=330,synthetic=True)
        b=PackedBook(p,ptr,old);original=b.write;retained=next(t['sheetId'] for t in json.loads(ptr)['tables'] if t['name']=='Current roster')
        def write(c):
            original(c)
            if len(b.posts)==len(p.chunks):b.cells[retained,1,2]='tampered'
        b.write=write
        with self.assertRaises(Refused):publish_packed(p,b,Journal())
        self.assertEqual(b.cells[p.pointer.sheet,0,0],ptr)
    def test_capacity_actual_shape(self):
        fields='unit_id name rarity element level type omni_boost max_level cost bb_level sbb_level exp sphere_slots locked maxed imp_hp imp_atk imp_def imp_rec sp_spent sp_available sp_max sp_selected_count sp_skill_ids elgif_id evolution_id sphere_by_slot spheres'.split()
        def make(current,total,rev,flag):
            t=fixture();ids=list(range(1,current+1));history=list(range(current+1,total+1));
            def wide(name,width,header):
                t[name]=[header+['col'+str(i) for i in range(len(header),width)]]+[[str(i),'123','Synthetic','Current'][:len(header)]+['']*(width-len(header)) for i in ids]
            wide('Current roster',10,['copy_id','unit_id','name','membership']);wide('Unit builds',68,['copy_id','unit_id','name'])
            t['Equipment']=[['copy_id','slot','state','assignment_recorded_at','e','f','g','h']]+[[str(i),'1','UNKNOWN','','','','',''] for i in ids]+[['1','2','UNKNOWN','','','','',''] for _ in range(36)]
            t['Unit details']=[HEADER]+[[str(i),f,'1' if f=='level' else '',('' if i<=current else 'HISTORICAL_')+('LAST_RECORDED' if f=='level' else 'UNKNOWN'),'10' if f=='level' else '','fixture' if f=='level' else ''] for i in ids+history for f in fields+(['dual_bb'] if flag and i<=current else [])]
            t['Sphere availability']=[['sphere_id','available_now','availability_state']+['col'+str(i) for i in range(3,15)]]+[[str(i),'','UNKNOWN']+['']*12 for i in range(1,74 if flag else 72)]
            t['Sphere catalog']=[['sphere_id','field','value','state','recorded_at']]+[[str(i),'name','Synthetic','LAST_RECORDED','10'] for i in range(1,351)]
            t['Squads']=[['copy_id','position','slot_state','leader_state']+['col'+str(i) for i in range(4,11)]]+[['1',str(i),'UNKNOWN','UNKNOWN']+['']*7 for i in range(1,401)]
            meta=dict(t['Metadata'][1:]);meta.update(ledger_revision=str(rev),final_revision=str(rev),membership_count=str(current),historical_copy_count=str(total-current));meta.update({f'padding{i}':'' for i in range(12)});t['Metadata']=[['key','value']]+[list(x) for x in meta.items()];return t
        old=make(3345,5867,294,False);target=make(2267,6180,334,True);ptr,g=manifest(old);p=json.loads(ptr);p['source_revision']=294;ptr=encode(p).decode()
        used=sum(x.rows*x.cols for x in g);g.append(Grid(1,9388334-used,1,'manual'))
        plan,stats=plan_packed(ptr,ptr,g,old,target,generation='packed-prod-shape',source='d'*64,revision=334,synthetic=True)
        self.assertEqual(stats['allocated'],9388334);self.assertGreater(stats['logical_detail_cells'],611666);self.assertLess(stats['added'],611666);self.assertEqual(stats['remaining'],BOOK_CELLS-sum(x.rows*x.cols for x in plan.grids));self.assertEqual(stats['detail_cells'],(6180+2)*3)
        self.assertTrue(set(g)<=set(plan.grids));self.assertTrue(all(c.sheet not in {x.id for x in g} for c in plan.chunks));self.assertEqual(plan.pointer.sheet,99);self.assertEqual(len(json.loads(plan.pointer.rows[0][0])['tables']),8)
        with self.assertRaisesRegex(Refused,'packed workbook capacity'):plan_packed(ptr,ptr,g+[Grid(2,stats['remaining']+1,1,'manual')],old,target,generation='too-big',source='d'*64,revision=334,synthetic=True)
        b=PackedRowBook(plan,ptr,old);j=Journal();original=b.write
        def interrupt(c):
            original(c)
            if len(b.posts)==18:raise Interrupted('synthetic lost data acknowledgement')
        b.write=interrupt
        with self.assertRaises(Interrupted):publish_packed(plan,b,j)
        self.assertEqual(b.data[plan.pointer.sheet],[[ptr]])
        b.write=original;publish_packed(plan,b,j)
        self.assertEqual(len(b.posts),len(plan.chunks)+1);self.assertEqual(len(set(b.posts)),len(b.posts))
        current=plan.pointer.rows[0][0];grids,direct,physical=b.packed_observation(current)
        for k,v in direct.items():self.assertEqual(v,target[k])
        logical=[];unpack(physical,len(target['Unit details']),digest(encode(target['Unit details'])),logical.append)
        self.assertEqual(logical,target['Unit details'])
        inv=verify_packed(current,current,grids,direct,physical,synthetic=True)
        self.assertEqual(len(inv.find('Synthetic')),2267);self.assertIsNone(inv.copy('6180')['current_build'])
        self.assertTrue(all(r['state'].startswith('HISTORICAL_') for r in inv.copy('6180')['details']))
        self.assertEqual(len(inv.copy('1')['details']),29)
        for t in json.loads(ptr)['tables']:self.assertEqual(b.data[t['sheetId']],old[t['name']])
        print('R149 synthetic capacity:',json.dumps(stats,sort_keys=True),'chunks',len(plan.chunks))

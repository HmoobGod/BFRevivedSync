"""Portable synthetic-only tests; no owner data, files or network required."""
import copy, random, unittest
from collections import defaultdict
from staged import encode, digest, Refused
from grouped_verify import full, shape, parse, CAP, KEYS, COPY, MAX_READ_BYTES

def fixture():
    # Independent tiny encoder. Duplicate unit and sphere IDs are intentional.
    tables={
        'Current roster':[['copy_id','unit_id','name'],['101','12345','Tést [A]'],['102','12345','Tést [A]']],
        'Unit builds':[['copy_id','sp'],['101','0'],['102','100']],
        'Unit details':[['copy_id','field','value'],['101','name','Tést [A]'],['999','name','Historical'],['101','sp','0'],['102','sp','100']],
        'Equipment':[['copy_id','slot','sphere_id'],['101','1','555'],['102','1','555']],
        'Squads':[['deck_type','number','position','copy_id'],['1','1','1','101'],['1','1','2','102']],
        'Metadata':[['key','value'],['scope','historical']],
        'Sphere catalog':[['sphere_id','field','value'],['555','name','Test \\ " sphere']],
        'Sphere availability':[['sphere_id','state'],['555','UNKNOWN']],
    }
    data={}; desc={}
    def emit(x):
        b=encode(x);f=digest(b)+'.json';data[f]=b;return f
    for name,rows in tables.items():
        h=rows[0];ix=h.index(KEYS[name][0]);groups=defaultdict(dict);runs=[]
        for r in rows[1:]:
            k=r[ix];g=('unit-0012' if k in ('101','102') else 'historical') if name in COPY else 'shared'
            groups[g].setdefault(k,[]).append(r)
            if runs and runs[-1][0]==k:runs[-1][1]+=1
            else:runs.append([k,1])
        parts=[]
        for g,values in sorted(groups.items()):
            parts.append(dict(group=g,prefix='',file=emit([[k,v] for k,v in sorted(values.items())]),entities=len(values)))
        desc[name]=dict(header=h,rows=len(rows),sha256=digest(encode(rows)),parts=parts,order=[emit(runs)],runs=len(runs))
    label='tést [a]';ix=[dict(group=digest(encode(label))[0],prefix='',file=emit([[label,[['101','unit-0012'],['102','unit-0012']]]]),entities=1)]
    m=dict(schema='bf-grouped-stable-historical-v3',scope='HISTORICAL_EXPORT_ONLY',revision=1,tables=desc,index=ix,objects={f:len(b) for f,b in data.items()},freshness_verified=False,write_authorized=False)
    return m,data,tables

class Grouped(unittest.TestCase):
    def setUp(self):
        self.m,self.data,self.tables=fixture();self.trusted={k:digest(encode(v)) for k,v in self.tables.items()}
    def verify(self,m=None,shallow=False):
        raw=encode(self.m if m is None else m);sha=digest(raw)
        return shape(raw,sha,1,self.trusted) if shallow else full(raw,sha,1,self.trusted,lambda f,n:self.data.get(f,b''))
    def test_exact(self): self.assertEqual(self.verify(),self.tables)
    def test_json_bounds(self):
        for b in (b'['*17+b'0'+b']'*17,b'{"a":1,"a":1}',b'"\\ud800"',b'\xff',b' '*CAP+b'0',b'{"x":NaN}',b'{}{}'):
            with self.subTest(b=b[:40]),self.assertRaises(Refused):parse(b)
        self.assertEqual(parse(encode(['[{\\"}]','水','é'])),['[{\\"}]','水','é'])
    def test_resource_budget(self):
        m=copy.deepcopy(self.m); t=m['tables']['Metadata'];f=t['order'][0];m['objects'][f]=CAP;t['order']=[f]*(MAX_READ_BYTES//CAP+1)
        with self.assertRaisesRegex(Refused,'aggregate read budget'): self.verify(m,True)
        m=copy.deepcopy(self.m);m['tables']['Current roster']['header']=['copy_id','name','not_unit_id']
        with self.assertRaisesRegex(Refused,'roster header'):self.verify(m,True)
    def test_fuzz_types(self):
        # Deterministically replace individual schema fields with incompatible JSON values.
        paths=[('revision',),('scope',),('freshness_verified',),('write_authorized',),('schema',),('objects',),('index',),('tables',)]
        for n,t in self.m['tables'].items():
            paths.extend(('tables',n,k) for k in t)
            paths.extend(('tables',n,'parts',0,k) for k in t['parts'][0])
        paths.extend(('index',0,k) for k in self.m['index'][0]); rng=random.Random(234)
        for i in range(1000):
            m=copy.deepcopy(self.m);p=rng.choice(paths);parent=m
            for k in p[:-1]:parent=parent[k]
            old=parent[p[-1]]
            # null always invalid; other types chosen only when definitely incompatible.
            choices=[None,{},[],True,False,-1,'invalid']
            choices=[x for x in choices if type(x)!=type(old) and x is not False and x is not True or x is None]
            parent[p[-1]]=rng.choice(choices)
            with self.subTest(i=i,path=p),self.assertRaises(Refused):self.verify(m,True)
    def test_corrupt_and_missing(self):
        f=next(iter(self.data));old=self.data.pop(f)
        with self.assertRaises(Refused):self.verify()
        self.data[f]=old[:-1]+b'!'
        with self.assertRaises(Refused):self.verify()
    def test_entity_extent(self):
        m=copy.deepcopy(self.m);m['tables']['Unit details']['rows']=2;m['tables']['Unit details']['runs']=1
        with self.assertRaisesRegex(Refused,'entity row bound'):self.verify(m)

if __name__=='__main__':unittest.main(verbosity=2)

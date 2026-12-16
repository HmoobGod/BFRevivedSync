"""Independent bounded verifier of historical grouped-v3 JSON snapshots.
No remote writes or freshness claims. Trust a pinned manifest hash AND original
verified table digests; a self-consistent untrusted manifest is not source proof.
"""
from collections import defaultdict, deque
import json,re
from staged import NAMES, encode,digest,require,string_ok,hash_ok,Refused
from reader import _unique
CAP=512*1024
MAX_OBJECTS=4096
MAX_REFERENCES=8192
MAX_READ_BYTES=64*1024*1024
MAX_DEPTH=16
KEYS={'Current roster':('copy_id',),'Unit builds':('copy_id',),'Unit details':('copy_id','field'),'Equipment':('copy_id','slot'),'Squads':('deck_type','number','position'),'Metadata':('key',),'Sphere catalog':('sphere_id','field'),'Sphere availability':('sphere_id',)}
COPY={'Current roster','Unit builds','Unit details','Equipment'}
FIELDS={'schema','scope','revision','tables','index','objects','freshness_verified','write_authorized'}
FILE=re.compile(r'[0-9a-f]{64}\.json\Z')
PREFIX=re.compile(r'[0-9a-f]{0,64}\Z')
ID=re.compile(r'[1-9][0-9]{0,31}\Z')
def parse(raw):
    require(isinstance(raw,bytes) and 0<len(raw)<=CAP,'object byte bound')
    # Bound nesting before the general JSON decoder can allocate deep objects.
    depth=0;quoted=False;escaped=False
    for c in raw:
        if quoted:
            if escaped:escaped=False
            elif c==92:escaped=True
            elif c==34:quoted=False
        elif c==34:quoted=True
        elif c in (91,123):
            depth+=1;require(depth<=MAX_DEPTH,'JSON nesting bound')
        elif c in (93,125):
            depth-=1;require(depth>=0,'JSON nesting')
    require(depth==0 and not quoted,'JSON nesting')
    try:
        x=json.loads(raw,object_pairs_hook=_unique);require(encode(x)==raw,'canonical JSON');return x
    except (ValueError,TypeError,RecursionError,UnicodeError,OverflowError) as e:raise Refused('malformed JSON') from e

def integer(n,low,high):return type(n) is int and low<=n<=high

def shape(raw,expected_sha,revision,expected_tables):
    require(hash_ok(expected_sha) and isinstance(raw,bytes) and len(raw)<=CAP and digest(raw)==expected_sha,'manifest identity')
    m=parse(raw);require(isinstance(m,dict) and set(m)==FIELDS,'manifest fields')
    require(m['schema']=='bf-grouped-stable-historical-v3' and m['scope']=='HISTORICAL_EXPORT_ONLY' and integer(revision,1,2**63-1) and type(m['revision']) is int and m['revision']==revision and m['freshness_verified'] is False and m['write_authorized'] is False,'scope/revision')
    o=m['objects'];require(isinstance(o,dict) and 0<len(o)<=MAX_OBJECTS and all(FILE.fullmatch(f) and integer(s,1,CAP) for f,s in o.items()),'objects')
    require(isinstance(expected_tables,dict) and isinstance(m['tables'],dict) and set(m['tables'])==set(expected_tables)==NAMES,'tables');used=set();cells=0;references=0;read_bytes=0
    def ref(f):
        nonlocal references,read_bytes
        references+=1;read_bytes+=o[f];require(references<=MAX_REFERENCES and read_bytes<=MAX_READ_BYTES,'aggregate read budget');used.add(f)
    def parts(ps,valid_group):
        require(isinstance(ps,list) and len(ps)<=MAX_OBJECTS,'parts');seen=defaultdict(set)
        for p in ps:
            require(isinstance(p,dict) and set(p)=={'group','prefix','file','entities'},'part fields')
            g,pre,f,n=(p[k] for k in ('group','prefix','file','entities'))
            require(isinstance(g,str) and valid_group(g) and isinstance(pre,str) and PREFIX.fullmatch(pre) and isinstance(f,str) and f in o and integer(n,1,500000),'part descriptor')
            require(pre not in seen[g],'duplicate part');seen[g].add(pre);ref(f)
        for prefixes in seen.values():
            ordered=sorted(prefixes);require(all(not b.startswith(a) for a,b in zip(ordered,ordered[1:])),'overlapping prefixes')
    for n,t in m['tables'].items():
        require(isinstance(t,dict) and set(t)=={'header','rows','sha256','parts','order','runs'},'table descriptor');h=t['header'];nr=t['rows']
        require(isinstance(h,list) and 0<len(h)<=128 and all(string_ok(x) and x for x in h) and len(set(h))==len(h) and set(KEYS[n])<=set(h),'header')
        if n=='Current roster':require({'unit_id','name'}<=set(h),'roster header')
        require(integer(nr,1,500000) and integer(t['runs'],0,nr-1) and hash_ok(t['sha256']) and expected_tables[n]==t['sha256'],'trusted table digest')
        cells+=nr*len(h);require(cells<=2_000_000,'cell cap')
        parts(t['parts'],lambda g:g in ('unknown','historical') or re.fullmatch(r'unit-[0-9]{4,32}',g) is not None if n in COPY else g=='shared')
        order=t['order'];require(isinstance(order,list) and len(order)<=MAX_OBJECTS and all(isinstance(f,str) and f in o for f in order),'order references');
        for f in order:ref(f)
    parts(m['index'],lambda g:len(g)==1 and PREFIX.fullmatch(g))
    require(used==set(o),'orphan/missing object descriptor');return m

def full(raw,expected_sha,revision,expected_tables,fetch):
    m=shape(raw,expected_sha,revision,expected_tables);reads=set()
    def get(f):
        b=fetch(f,m['objects'][f]);require(isinstance(b,bytes) and len(b)==m['objects'][f] and digest(b)+'.json'==f,'object identity');reads.add(f);x=parse(b);require(isinstance(x,list),'object shape');return x
    groups={};names=defaultdict(list);result={}
    for n in ['Current roster']+sorted(NAMES-{'Current roster'}):
        t=m['tables'][n];h=t['header'];ix=[h.index(k) for k in KEYS[n]];entities={};keys=set();count=0
        for p in t['parts']:
            data=get(p['file']);require(len(data)==p['entities'],'entity count')
            for entry in data:
                require(isinstance(entry,list) and len(entry)==2,'entity entry');k,rs=entry
                require(string_ok(k) and k not in entities and isinstance(rs,list) and rs and digest(encode(k)).startswith(p['prefix']),'entity/prefix')
                count+=len(rs);require(count<t['rows'],'entity row bound')
                for r in rs:
                    require(isinstance(r,list) and len(r)==len(h) and all(string_ok(v) for v in r),'literal row');key=tuple(r[i] for i in ix);require(key[0]==k and key not in keys,'row identity');keys.add(key)
                    if n=='Current roster':
                        uid=r[h.index('unit_id')];require(ID.fullmatch(k) and len(groups)<5000,'roster ID');g=f'unit-{int(uid)//1000:04d}' if uid.isascii() and uid.isdecimal() and len(uid)<=32 else 'unknown';require(not uid.isdecimal() or (uid.isascii() and len(uid)<=32),'unit ID bound');groups[k]=g;names[r[h.index('name')].casefold()].append([k,g])
                require(p['group']==(groups.get(k,'historical') if n in COPY else 'shared'),'group routing');entities[k]=deque(rs)
        rows=[h];runs=0;last=None
        for f in t['order']:
            for entry in get(f):
                require(isinstance(entry,list) and len(entry)==2,'order entry');k,c=entry;require(string_ok(k) and k in entities and k!=last and integer(c,1,len(entities[k])),'order run');last=k;runs+=1;rows.extend(entities[k].popleft() for _ in range(c));require(len(rows)<=t['rows'],'row bound')
        require(runs==t['runs'] and len(rows)==t['rows'] and all(not q for q in entities.values()) and digest(encode(rows))==t['sha256'],'table reconstruction');result[n]=rows
    observed={}
    for p in m['index']:
        data=get(p['file']);require(len(data)==p['entities'],'index count')
        for entry in data:
            require(isinstance(entry,list) and len(entry)==2,'index entry');name,ids=entry
            require(string_ok(name) and name==name.casefold() and name not in observed,'index name');h=digest(encode(name));require(h[0]==p['group'] and h.startswith(p['prefix']),'index routing')
            require(isinstance(ids,list) and ids and all(isinstance(x,list) and len(x)==2 and all(string_ok(v) for v in x) for x in ids),'index copies');require(ids==sorted(names.get(name,[])),'index coverage');observed[name]=ids
    require(set(observed)==set(names) and reads==set(m['objects']),'complete index/object coverage')
    require({r[result['Unit builds'][0].index('copy_id')] for r in result['Unit builds'][1:]}==set(groups),'build membership');return result

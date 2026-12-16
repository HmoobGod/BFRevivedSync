"""Generic grouped-v3 encoder recovered from the R232 historical prototype.

Same grouping, canonical bytes and run order. In-memory detached output;
independent grouped_verify.full is the mandatory final check. No network.
"""
from collections import defaultdict
from staged import NAMES, encode, digest, require, string_ok, EXPORT_CELLS, EXPORT_BYTES
from grouped_verify import CAP, KEYS, COPY, ID, MAX_OBJECTS, full

def order_chunks(keys,emit):
    parts=[];buf=[];size=2
    for k in keys:
        b=encode(k);require(len(b)+2<=CAP,'key cap')
        if buf and size+1+len(b)>CAP:
            parts.append(emit(b'['+b','.join(buf)+b']'));buf=[];size=2
        size+=len(b)+bool(buf);buf.append(b)
    if buf:parts.append(emit(b'['+b','.join(buf)+b']'))
    return parts

def validate_tables(tables):
    require(isinstance(tables,dict) and set(tables)==NAMES,'eight tables')
    cells=size=0
    for n,rows in tables.items():
        require(isinstance(rows,list) and 1<=len(rows)<=500000 and isinstance(rows[0],list),'table rows')
        h=rows[0]
        require(0<len(h)<=128 and all(string_ok(v) and v for v in h) and len(set(h))==len(h) and set(KEYS[n])<=set(h),'header')
        cells+=len(rows)*len(h);require(cells<=EXPORT_CELLS,'cell budget')
        seen=set();ix=[h.index(k) for k in KEYS[n]]
        for i,r in enumerate(rows):
            require(isinstance(r,list) and len(r)==len(h) and all(string_ok(v) for v in r),'literal rows')
            size+=len(encode(r))+1;require(size<=EXPORT_BYTES,'source byte budget')
            if i:
                k=tuple(r[j] for j in ix)
                require(k not in seen,'duplicate row key');seen.add(k)
    h=tables['Current roster'][0];require({'unit_id','name'}<=set(h),'roster header')
    require(0<len(tables['Current roster'])-1<=5000,'membership bound')

def build(tables,revision,trusted):
    validate_tables(tables)
    require(type(revision) is int and 0<revision<2**63 and isinstance(trusted,dict) and set(trusted)==NAMES,'source pins')
    require(all(digest(encode(rows))==trusted[n] for n,rows in tables.items()),'independent table pins')
    objects={};data={};td={}
    def emit(b):
        require(0<len(b)<=CAP,'object cap');f=digest(b)+'.json'
        if f in data:require(data[f]==b,'collision')
        else:data[f]=b
        objects[f]=len(b);require(len(objects)<=MAX_OBJECTS,'object count');return f
    def group_split(records,group,prefix=''):
        b=encode(records)
        if len(b)<=CAP:return [dict(group=group,prefix=prefix,file=emit(b),entities=len(records))]
        require(len(records)>1 and len(prefix)<64,'single entity too large');g=defaultdict(list)
        for k,rs in records:g[digest(encode(k))[len(prefix)]].append([k,rs])
        return [p for ch,items in sorted(g.items()) for p in group_split(items,group,prefix+ch)]
    h=tables['Current roster'][0];names=defaultdict(list);groups={}
    for r in tables['Current roster'][1:]:
        cid,uid,name=(r[h.index(k)] for k in ('copy_id','unit_id','name'))
        require(ID.fullmatch(cid) and cid not in groups,'copy ID')
        require(not uid.isdecimal() or (uid.isascii() and len(uid)<=32),'unit ID bound')
        g=f'unit-{int(uid)//1000:04d}' if uid.isascii() and uid.isdecimal() else 'unknown'
        groups[cid]=g;names[name.casefold()].append([cid,g])
    for n,rows in sorted(tables.items()):
        h=rows[0];ix=[h.index(x) for x in KEYS[n]];by=defaultdict(list);runs=[]
        for r in rows[1:]:
            k=r[ix[0]];by[k].append(r)
            if runs and runs[-1][0]==k:runs[-1][1]+=1
            else:runs.append([k,1])
        gs=defaultdict(list)
        for k,rs in sorted(by.items()):gs[groups.get(k,'historical') if n in COPY else 'shared'].append([k,rs])
        td[n]=dict(header=h,rows=len(rows),sha256=trusted[n],parts=[p for g,rs in sorted(gs.items()) for p in group_split(rs,g)],order=order_chunks(runs,emit),runs=len(runs))
    ni=defaultdict(list)
    for name,ids in sorted(names.items()):ni[digest(encode(name))[0]].append([name,sorted(ids)])
    index=[p for g,rs in sorted(ni.items()) for p in group_split(rs,g)]
    m=dict(schema='bf-grouped-stable-historical-v3',scope='HISTORICAL_EXPORT_ONLY',revision=revision,tables=td,index=index,objects=objects,freshness_verified=False,write_authorized=False)
    raw=encode(m);require(len(raw)<=CAP,'manifest cap')
    require(full(raw,digest(raw),revision,trusted,lambda f,n:data[f])==tables,'independent full parity')
    return raw,data

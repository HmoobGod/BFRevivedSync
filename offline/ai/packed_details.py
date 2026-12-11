"""Synthetic packed Unit details codec. No Sheets access or live authorization.

Keep canonical literal rows intact, rather than duplicating one physical cell per
field. A copy group may span multiple bounded text cells. Decode is streaming
and verifies the original logical digest, group order, header and shape.
"""
import json,hashlib
from staged import encode,require,string_ok,hash_ok,EXPORT_BYTES,EXPORT_CELLS,Refused
from stream_overlay import HEADER,MAX_GROUP_ROWS,MAX_GROUP_BYTES,MAX_GROUPS,RowHash

HEADER_PACKED=['copy_id','part','payload']
PART_BYTES=8000

def _key(row,first):
    import re
    require(isinstance(row,list) and len(row)==6 and all(string_ok(v) for v in row),'detail literal shape')
    if first:
        require(row==HEADER,'detail header');return 'HEADER'
    require(re.fullmatch('[1-9][0-9]{0,31}',row[0]) is not None,'copy identity');return row[0]

def _pieces(payload):
    # Split on Unicode scalar boundaries, not UTF-8 continuation bytes.
    pos=0
    while pos<len(payload):
        end=min(pos+PART_BYTES,len(payload))
        while end<len(payload) and payload[end]&0xc0==0x80:end-=1
        require(end>pos,'packed UTF-8 boundary')
        yield payload[pos:end].decode('utf-8','strict');pos=end

def physical_digest(rows):
    h=hashlib.sha256(b'[');n=0;size=2
    for row in rows:
        require(isinstance(row,list) and len(row)==3 and all(string_ok(v) for v in row),'packed physical shape')
        b=encode(row);size+=len(b)+bool(n);n+=1
        require(size<=EXPORT_BYTES and n*3<=EXPORT_CELLS,'packed physical export cap')
        if n>1:h.update(b',')
        h.update(b)
    h.update(b']');return h.hexdigest()

def pack(rows):
    out=[HEADER_PACKED.copy()];seen=set();group=[];key=None;size=0;h=RowHash()
    def flush():
        if group:
            payload=encode(group);require(len(payload)<=MAX_GROUP_BYTES,'packed group bytes')
            out.extend([key,str(i),part] for i,part in enumerate(_pieces(payload)))
    for row in rows:
        k=_key(row,h.n==0);raw=encode(row);h.add(raw)
        if k!=key:
            flush();require(k not in seen and len(seen)<MAX_GROUPS+1,'duplicate packed group')
            seen.add(k);key=k;group=[];size=2
        size+=len(raw)+(1 if group else 0)
        require(len(group)<MAX_GROUP_ROWS and size<=MAX_GROUP_BYTES,'packed group bound');group.append(row)
    require(h.n>0,'empty detail');flush()
    physical_digest(out)
    return out,h.n,h.finish()

def unpack(rows,expected_rows,expected_sha,sink=None):
    """Verify canonical physical representation and logical digest. Sink is private
    provisional output only; callers must not admit it until verification returns.
    """
    require(type(expected_rows) is int and 0<expected_rows<=EXPORT_CELLS//6 and hash_ok(expected_sha),'packed logical descriptor')
    it=iter(rows);require(next(it,None)==HEADER_PACKED,'packed header')
    key=None;parts=[];size=0;seen=set();h=RowHash();physical=1
    def flush():
        if not parts:return
        data=''.join(parts).encode('utf-8');require(len(data)<=MAX_GROUP_BYTES,'packed group bytes')
        try: group=json.loads(data)
        except (ValueError,RecursionError) as e:
            raise Refused('packed group JSON') from e
        require(isinstance(group,list) and 0<len(group)<=MAX_GROUP_ROWS,'packed group shape')
        require(all(isinstance(r,list) and len(r)==6 and all(string_ok(v) for v in r) for r in group),'packed detail literal shape')
        require(encode(group)==data,'packed canonical group')
        require(list(_pieces(data))==parts,'noncanonical packed split')
        for row in group:
            require(_key(row,h.n==0)==key,'packed copy identity')
            h.add(encode(row));require(h.n<=expected_rows,'packed logical count')
            if sink is not None:sink(row)
    for row in it:
        physical+=1;require(physical*3<=EXPORT_CELLS and isinstance(row,list) and len(row)==3 and all(string_ok(v) for v in row),'packed physical shape')
        k,p,text=row
        if k!=key:
            flush();require(k not in seen and len(seen)<MAX_GROUPS+1,'duplicate packed group')
            seen.add(k);key=k;parts=[];size=0
        raw=text.encode('utf-8');size+=len(raw)
        require(p==str(len(parts)) and 0<len(raw)<=PART_BYTES and size<=MAX_GROUP_BYTES,'packed part bound or order');parts.append(text)
    flush();require(h.n==expected_rows and h.finish()==expected_sha,'packed logical digest')

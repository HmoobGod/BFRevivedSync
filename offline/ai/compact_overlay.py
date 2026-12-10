"""Offline compact wire representation for direct immutable detail references.
No remote write, ownership assertion, or authorization to migrate V95.
"""
from staged import require, encode, digest, hash_ok, BOOK_CELLS
from stream_overlay import (receipt, verify, next_state, VerifiedSources, literal,
                            span_hash, MAX_GROUP_ROWS, MAX_GROUP_BYTES, MAX_GROUPS,
                            SCHEMA,MAX_SPAN_ROWS,compact_refs,pack)


def unpack(state, paths, expected, *, pointer, source, revision):
    require(receipt(state)==expected and state['schema']==SCHEMA and state['context']==[pointer,source,revision],'compact context or receipt')
    require(type(state['allocated']) is int and 0<=state['allocated']<=BOOK_CELLS,'capacity')
    vs=VerifiedSources(state,paths);refs=[]; spans=state['spans']
    require(0<len(spans)<=MAX_GROUPS+1,'span count')
    for src,start,n,sha in spans:
        require(src in vs.offsets and type(start)is int and type(n)is int and 0<n<=MAX_SPAN_ROWS and 0<=start<start+n<len(vs.offsets[src]) and hash_ok(sha),'compact span bounds')
        offsets=vs.offsets[src];part=[]; group=[]; key=None; group_start=start; size=0
        with open(paths[src],'rb') as f:
            f.seek(offsets[start])
            for i in range(start,start+n):
                b=f.readline(MAX_GROUP_BYTES+1);r=literal(b)
                k='HEADER' if not refs and not part and not group else r[0]
                if k!=key and group:
                    part.append([key,src,group_start,len(group),span_hash(group)]);group=[];size=0;group_start=i
                key=k;size+=len(b);require(len(group)<MAX_GROUP_ROWS and size<=MAX_GROUP_BYTES,'group cap');group.append(b)
            require(f.tell()==offsets[start+n],'span byte boundary')
        if group:part.append([key,src,group_start,len(group),span_hash(group)])
        require(digest(encode(part))==sha,'span descriptor digest');refs.extend(part)
        require(len(refs)<=MAX_GROUPS+1,'group count')
    flat=dict(schema='bf-flat-details-offline-v1',context=state['context'],allocated=state['allocated'],target_sha256=state['target_sha256'],rows=state['rows'],sources=state['sources'],refs=refs)
    require(pack(flat)==state,'noncanonical compact state')
    verify(flat,paths,receipt(flat),pointer=pointer,source=source,revision=revision)
    return flat


def advance(old,paths,expected,target,target_sha,patch_path,patch_id,*,old_context,new_context,other_cells=0):
    """Only an existing compact index can be reused; initial conversion is charged."""
    if old['schema']==SCHEMA:
        flat=unpack(old,paths,expected,pointer=old_context[0],source=old_context[1],revision=old_context[2]); prior=old
    else:
        require(receipt(old)==expected,'flat receipt');flat=old;prior=None
    new,new_paths,metrics=next_state(flat,paths,receipt(flat),target,target_sha,patch_path,patch_id,old_context=old_context,new_context=new_context,other_cells=other_cells,_compact=True,_compact_prior=prior)
    return pack(new),new_paths,metrics

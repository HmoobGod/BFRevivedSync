package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;
import static com.hmoobgod.bfrevivedsync.AiCompactDetails.Rows;

/** Synthetic v5 reader. Each immutable physical segment is independently
 * verified, then the logical concatenation is checked by the existing v4
 * reader. No live publication permission and no grid removal. */
final class AiSegmentedBundle {
    static final String VERSION="bf-ai-stage-v5-segmented-offline", PACKED="Packed Unit details";
    static final int MAX_SEGMENTS=96, MAX_ROWS=512;
    static final Set<String> PHYSICAL;
    static {Set<String> s=new TreeSet<>(NAMES);s.remove(AiPackedBundle.DETAIL);s.add(PACKED);PHYSICAL=Collections.unmodifiableSet(s);}
    static Map<String,Object> obj(Object... kv){Map<String,Object> m=new TreeMap<>();for(int i=0;i<kv.length;i+=2)m.put((String)kv[i],kv[i+1]);return m;}
    static boolean isPacked(Object schema){return VERSION.equals(schema)||AiPackedBundle.VERSION.equals(schema);}
    static boolean boundary(int length,String last,String key){return length>=MAX_ROWS||(!key.equals(last)&&sha256().digest(key.getBytes(StandardCharsets.UTF_8))[3]==0);}
    static List<List<List<String>>> split(List<List<String>> rows)throws IOException{
        require(rows!=null&&!rows.isEmpty()&&rows.get(0)!=null,"segment input");int width=rows.get(0).size();
        require(width>0&&width<=128&&(long)rows.size()*width<=AiCompactDetails.MAX_CELLS,"segment table shape");
        List<List<List<String>>> parts=new ArrayList<>();List<List<String>> part=new ArrayList<>();String last=null;
        for(List<String> row:rows){require(row!=null&&row.size()==width,"segment literal shape");for(Object v:row)require(literal(v),"segment literal");String key=row.get(0);
            if(!part.isEmpty()&&boundary(part.size(),last,key)){parts.add(Collections.unmodifiableList(part));part=new ArrayList<>();}
            part.add(Collections.unmodifiableList(new ArrayList<>(row)));last=key;
        }
        parts.add(Collections.unmodifiableList(part));return parts;
    }
    static Map<String,Object> entry(Grid g,String sha){return obj("sheetId",g.id,"rows",g.rows,"cols",g.cols,"owner",g.owner,"sha256",sha);}
    private static final class Hash {
        final MessageDigest h=sha256();long bytes=2;int rows;
        Hash(){h.update((byte)'[');}
        void row(byte[] v)throws IOException{bytes+=v.length+(rows==0?0:1);require(bytes<=AiCompactDetails.MAX_BYTES,"segment bytes");if(rows++!=0)h.update((byte)',');h.update(v);}
        String finish(){h.update((byte)']');return R90Fast.hex(h.digest());}
    }
    private static int page(int width,boolean packed){return Math.min(packed?64:AiStagePlan.MAX_ROWS,AiStagePlan.MAX_CELLS/width);}
    static AiPackedBundle.Proof verify(Map<?,?> p,Backend b,boolean historical)throws IOException{
        Observation o=b.inspect();require(new String(encode(p),StandardCharsets.UTF_8).equals(o.pointer),"segmented pointer bytes");
        keys(p,"schema","generation","proof_scope","source_revision","source_sha256","membership_sha256","roster_sha256","tables","segments");
        String generation=str(p.get("generation"));long rev=num(p.get("source_revision"));String source=hash(p.get("source_sha256"));
        require(VERSION.equals(p.get("schema"))&&"OFFLINE_SYNTHETIC_ONLY".equals(p.get("proof_scope"))&&generation.matches("[A-Za-z0-9_-]{1,64}")&&rev>0&&rev<=o.revision&&(source.equals(o.source)||(historical&&rev<o.revision)),"segmented source context");
        Map<?,?> refs=map(p.get("segments"));require(refs.keySet().equals(PHYSICAL),"segment coverage");
        Map<String,Map<?,?>> logical=new TreeMap<>();List<?> tables=list(p.get("tables"));require(tables.size()==8,"logical coverage");
        for(Object x:tables){Map<?,?> t=map(x);keys(t,"name","rows","cols","sha256");String name=str(t.get("name"));require(NAMES.contains(name)&&logical.put(name,Collections.unmodifiableMap(new HashMap<>(t)))==null,"logical table name");integer(t.get("rows"));integer(t.get("cols"));hash(t.get("sha256"));}
        Set<Integer> used=new HashSet<>();List<Grid> virtual=new ArrayList<>();for(Grid g:o.grids.values())if(g.owner.equals("pointer"))virtual.add(g);
        Map<Integer,Rows> virtualRows=new HashMap<>();Set<Integer> ids=new HashSet<>(o.grids.keySet());List<Object> direct=new ArrayList<>();Map<String,List<Map<?,?>>> segmentProof=new TreeMap<>();Map<String,Object> packedRef=null;long cells=0,bytes=0;int virtualId=0;
        for(String name:PHYSICAL){List<?> parts=list(refs.get(name));require(!parts.isEmpty()&&parts.size()<=MAX_SEGMENTS,"empty or oversized segment list");
            List<Grid> grids=new ArrayList<>();List<Map<?,?>> saved=new ArrayList<>();Hash combined=new Hash();int width=0,previousLength=0;final String[] last={null};
            for(Object x:parts){Map<?,?> ref=map(x);keys(ref,"sheetId","owner","rows","cols","sha256");Grid g=grid(ref,o,used);require(g.rows<=MAX_ROWS&&used.size()<=MAX_SEGMENTS,"segment count or row cap");
                require(width==0||width==g.cols,"segment width changed");width=g.cols;cells+=(long)g.rows*g.cols;require(cells<=AiCompactDetails.MAX_CELLS,"segment cell budget");
                Hash part=new Hash();final int previous=previousLength;Rows reader=b.rows(g.id);for(int start=0;start<g.rows;){int n=Math.min(g.rows-start,page(g.cols,PACKED.equals(name))),end=start+n;
                    reader.read(start,n,row->{require(part.rows<end&&row!=null&&row.size()==g.cols,"segment literal shape");for(Object v:row)require(literal(v),"segment literal");String key=row.get(0);
                        if(part.rows==0&&previous>0)require(boundary(previous,last[0],key),"noncanonical segment boundary");
                        if(part.rows>0)require(!boundary(part.rows,last[0],key),"missing segment boundary");last[0]=key;byte[] raw=encode(row);part.row(raw);combined.row(raw);});
                    require(part.rows==end,"segment literal count");start=end;
                }
                require(part.finish().equals(hash(ref.get("sha256"))),"segment literal digest");bytes+=part.bytes;require(bytes<=AiCompactDetails.MAX_BYTES,"segment export budget");previousLength=g.rows;grids.add(g);saved.add(Collections.unmodifiableMap(new HashMap<>(ref)));
            }
            segmentProof.put(name,Collections.unmodifiableList(saved));while(ids.contains(virtualId)){require(virtualId<Integer.MAX_VALUE,"virtual id exhausted");virtualId++;}ids.add(virtualId);
            Grid v=new Grid(virtualId,combined.rows,width,"stage:"+generation);virtual.add(v);String sha=combined.finish();Map<String,Object> descriptor=entry(v,sha);
            // Stream across verified physical segment boundaries; the existing
            // v4 reader rechecks the aggregate digest and semantic evidence.
            virtualRows.put(v.id,(start,n,sink)->{require(start>=0&&n>0&&(long)start+n<=v.rows,"segment virtual range");int offset=0,end=start+n,seen=0;
                for(Grid g:grids){int first=Math.max(start,offset),lastRow=Math.min(end,offset+g.rows);if(first<lastRow){Rows rows=b.rows(g.id);for(int pos=first;pos<lastRow;){int count=Math.min(lastRow-pos,page(g.cols,PACKED.equals(name)));rows.read(pos-offset,count,sink);seen+=count;pos+=count;}}offset+=g.rows;if(offset>=end)break;}
                require(seen==n,"segment virtual coverage");});
            if(PACKED.equals(name))packedRef=descriptor;else{Map<?,?> t=logical.get(name);require(integer(t.get("rows"))==v.rows&&integer(t.get("cols"))==v.cols&&sha.equals(t.get("sha256")),"segment aggregate digest");descriptor.put("name",name);direct.add(descriptor);}
        }
        Map<?,?> detail=logical.get(AiPackedBundle.DETAIL);Map<String,Object> packedLogical=new TreeMap<>();for(Map.Entry<?,?> e:detail.entrySet())packedLogical.put((String)e.getKey(),e.getValue());packedLogical.put("storage","packed");direct.add(packedLogical);
        Map<String,Object> translated=obj("schema",AiPackedBundle.VERSION,"generation",generation,"proof_scope","OFFLINE_SYNTHETIC_ONLY","source_revision",rev,"source_sha256",source,"membership_sha256",hash(p.get("membership_sha256")),"roster_sha256",hash(p.get("roster_sha256")),"tables",direct,"packed_details",packedRef);
        Observation v=new Observation(new String(encode(translated),StandardCharsets.UTF_8),o.source,o.revision,virtual);
        Backend reader=new Backend(){public Observation inspect()throws IOException{require(o.same(b.inspect()),"segmented observation moved");return v;}public Rows rows(int id)throws IOException{Rows r=virtualRows.get(id);require(r!=null,"virtual segment grid");return r;}public AiPackedDetails.Decoder packedDecoder()throws IOException{return b.packedDecoder();}};
        if(historical)AiPackedBundle.verifyPrior(translated,reader);else AiPackedBundle.verify(translated,reader);
        require(o.same(b.inspect()),"segmented observation moved");return new AiPackedBundle.Proof(o,rev,generation,logical,null,segmentProof);
    }
}

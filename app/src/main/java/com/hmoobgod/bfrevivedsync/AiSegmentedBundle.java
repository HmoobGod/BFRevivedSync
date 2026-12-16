package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;
import static com.hmoobgod.bfrevivedsync.AiCompactDetails.Rows;

/** Synthetic v5 reader. Each immutable physical segment is independently
 * verified during the same streaming pass as the logical table proof. No live publication permission and no grid removal. */
final class AiSegmentedBundle {
    static final String VERSION="bf-ai-stage-v5-segmented-offline", LIVE_VERSION="bf-ai-stage-v5-segmented", PACKED="Packed Unit details";
    static final int MAX_SEGMENTS=96, MAX_ROWS=512;
    static final Set<String> PHYSICAL;
    static {Set<String> s=new TreeSet<>(NAMES);s.remove(AiPackedBundle.DETAIL);s.add(PACKED);PHYSICAL=Collections.unmodifiableSet(s);}
    static Map<String,Object> obj(Object... kv){Map<String,Object> m=new TreeMap<>();for(int i=0;i<kv.length;i+=2)m.put((String)kv[i],kv[i+1]);return m;}
    static boolean isSegmented(Object schema){return VERSION.equals(schema)||LIVE_VERSION.equals(schema);}
    static boolean isPacked(Object schema){return isSegmented(schema)||AiPackedBundle.VERSION.equals(schema); }
    /** Negative-only prefilter. A matching descriptor proves nothing about
     * remote contents or ownership; the full stable literal proof remains mandatory. */
    // Both values are from the locally verified projection. A match is never
    // sufficient to reuse a publication: metadata, full source and table proofs follow.
    static boolean mayMatchRoster(Map<?,?> manifest,String membership,String roster)throws IOException{
        require(validHash(membership)&&validHash(roster),"local roster identity");
        return hash(manifest.get("membership_sha256")).equals(membership)
            &&hash(manifest.get("roster_sha256")).equals(roster);
    }
    static boolean mayMatchMetadata(Map<?,?> manifest,List<List<String>> expected)throws IOException{
        Map<?,?> found=null;
        for(Object value:list(manifest.get("tables"))){
            Map<?,?> ref=map(value);
            if("Metadata".equals(ref.get("name"))){require(found==null,"duplicate Metadata descriptor");found=ref;}
        }
        require(found!=null,"missing Metadata descriptor");
        keys(found,"name","rows","cols","sha256");
        return integer(found.get("rows"))==expected.size()&&integer(found.get("cols"))==2
            &&hash(found.get("sha256")).equals(AiStagePlan.tableDigest(expected));
    }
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
    /** A strictly forward-only stream. Physical SHA, canonical segment boundaries,
     * shape and export budgets are checked before accepting the logical proof.
     * A failure invalidates the whole proof; never cache or expose partial rows. */
    static final class SegmentRows implements AiPackedDetails.VerifiedSegments {
        final Backend backend; final List<Grid> grids; final List<String> hashes;
        final boolean packed; final int total,width; final Budget physicalBudget;
        private int position,index,previousLength; private String last; private Hash part=new Hash();
        SegmentRows(Backend b,List<Grid> g,List<String> h,boolean packed,int total,int width,Budget budget){
            backend=b;grids=g;hashes=h;this.packed=packed;this.total=total;this.width=width;physicalBudget=budget;
        }
        public void read(int start,int n,AiCompactDetails.Sink sink)throws IOException{
            require(start==position&&n>0&&(long)start+n<=total,"segment sequential range");
            int end=start+n;
            while(position<end){
                require(index<grids.size(),"segment coverage");Grid g=grids.get(index);
                int count=Math.min(end-position,Math.min(g.rows-part.rows,page(width,packed))),limit=part.rows+count;
                backend.rows(g.id).read(part.rows,count,row->{
                    require(part.rows<limit&&row!=null&&row.size()==width,"segment literal shape");
                    for(Object v:row)require(literal(v),"segment literal");String key=row.get(0);
                    if(part.rows==0&&previousLength>0)require(boundary(previousLength,last,key),"noncanonical segment boundary");
                    if(part.rows>0)require(!boundary(part.rows,last,key),"missing segment boundary");
                    last=key;part.row(encode(row));position++;sink.row(row);
                });
                require(part.rows==limit,"segment literal count");
                if(part.rows==g.rows){require(part.finish().equals(hashes.get(index)),"segment literal digest");
                    physicalBudget.add((long)g.rows*width,part.bytes);previousLength=g.rows;index++;part=new Hash();}
            }
        }
        public int physicalRows(){return total;}
        public void complete()throws IOException{require(position==total&&index==grids.size()&&part.rows==0,"segment proof incomplete");}
    }
    static AiPackedBundle.Proof verify(Map<?,?> p,Backend b,boolean historical)throws IOException{
        Observation o=b.inspect();require(new String(encode(p),StandardCharsets.UTF_8).equals(o.pointer),"segmented pointer bytes");
        keys(p,"schema","generation","proof_scope","source_revision","source_sha256","membership_sha256","roster_sha256","tables","segments");
        String generation=str(p.get("generation"));long rev=num(p.get("source_revision"));String source=hash(p.get("source_sha256"));
        boolean foreground=b.foregroundSchema();
        require((foreground?LIVE_VERSION:VERSION).equals(p.get("schema"))&&(foreground?"FOREGROUND_CONFIRMED_LEDGER":"OFFLINE_SYNTHETIC_ONLY").equals(p.get("proof_scope"))&&generation.matches("[A-Za-z0-9_-]{1,64}")&&rev>0&&rev<=o.revision&&(source.equals(o.source)||(historical&&rev<o.revision)),"segmented source context");
        Map<?,?> refs=map(p.get("segments"));require(refs.keySet().equals(PHYSICAL),"segment coverage");
        Map<String,Map<?,?>> logical=new TreeMap<>();List<?> tables=list(p.get("tables"));require(tables.size()==8,"logical coverage");
        for(Object x:tables){Map<?,?> t=map(x);keys(t,"name","rows","cols","sha256");String name=str(t.get("name"));require(NAMES.contains(name)&&logical.put(name,Collections.unmodifiableMap(new HashMap<>(t)))==null,"logical table name");integer(t.get("rows"));integer(t.get("cols"));hash(t.get("sha256"));}
        Set<Integer> used=new HashSet<>();List<Grid> virtual=new ArrayList<>();for(Grid g:o.grids.values())if(g.owner.equals("pointer"))virtual.add(g);
        Map<Integer,SegmentRows> virtualRows=new HashMap<>();Set<Integer> ids=new HashSet<>(o.grids.keySet());Map<String,Map<?,?>> direct=new TreeMap<>();Map<String,List<Map<?,?>>> segmentProof=new TreeMap<>();SegmentRows packedRows=null;long cells=0;int virtualId=0;Budget physicalBudget=new Budget();
        for(String name:PHYSICAL){List<?> parts=list(refs.get(name));require(!parts.isEmpty()&&parts.size()<=MAX_SEGMENTS,"empty or oversized segment list");
            List<Grid> grids=new ArrayList<>();List<String> hashes=new ArrayList<>();List<Map<?,?>> saved=new ArrayList<>();int width=0,total=0;
            for(Object x:parts){Map<?,?> ref=map(x);keys(ref,"sheetId","owner","rows","cols","sha256");Grid g=grid(ref,o,used);require(g.rows<=MAX_ROWS&&used.size()<=MAX_SEGMENTS,"segment count or row cap");
                require(width==0||width==g.cols,"segment width changed");width=g.cols;cells+=(long)g.rows*g.cols;require(cells<=AiCompactDetails.MAX_CELLS,"segment cell budget");
                total+=g.rows;grids.add(g);hashes.add(hash(ref.get("sha256")));saved.add(Collections.unmodifiableMap(new HashMap<>(ref)));
            }
            segmentProof.put(name,Collections.unmodifiableList(saved));while(ids.contains(virtualId)){require(virtualId<Integer.MAX_VALUE,"virtual id exhausted");virtualId++;}ids.add(virtualId);
            SegmentRows rows=new SegmentRows(b,grids,hashes,PACKED.equals(name),total,width,physicalBudget);
            if(PACKED.equals(name)){require(width==3,"packed physical shape");packedRows=rows;}
            else{Map<?,?> t=logical.get(name);require(integer(t.get("rows"))==total&&integer(t.get("cols"))==width,"segment aggregate shape");Grid v=new Grid(virtualId,total,width,"stage:"+generation);virtual.add(v);virtualRows.put(v.id,rows);Map<String,Object> descriptor=entry(v,hash(t.get("sha256")));descriptor.put("name",name);direct.put(name,descriptor);}
        }
        // The direct-table proof consumes each physical row once, with segment
        // boundaries and physical hashes verified as the logical digest is formed.
        Observation v=new Observation(o.pointer,o.source,o.revision,virtual);
        Backend reader=new Backend(){public Observation inspect()throws IOException{require(o.same(b.inspect()),"segmented observation moved");return v;}public Rows rows(int id)throws IOException{Rows r=virtualRows.get(id);require(r!=null,"virtual segment grid");return r;}};
        Budget logicalBudget=verifyDirect(direct,v,new HashSet<>(),reader,rev,hash(p.get("membership_sha256")),hash(p.get("roster_sha256")));
        for(SegmentRows rows:virtualRows.values())rows.complete();
        Map<?,?> detail=logical.get(AiPackedBundle.DETAIL);require(packedRows!=null&&integer(detail.get("cols"))==6,"packed logical shape");int n=integer(detail.get("rows"));
        // V5 authenticates ordered physical segment digests rather than a
        // separate aggregate physical digest. The packed decoder still checks
        // every logical row, canonical payload, ordering and the logical SHA.
        long bytes=AiPackedDetails.verifySegments(packedRows,n,hash(detail.get("sha256")),b.packedDecoder());logicalBudget.add((long)n*6,bytes);
        require(o.same(b.inspect()),"segmented observation moved");return new AiPackedBundle.Proof(o,rev,generation,logical,null,segmentProof,foreground);
    }
}

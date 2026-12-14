package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactDetails.*;

/** Synthetic v3 eight-table verifier. Observations are independently supplied by an
 * exclusive reader. No live migration, source-ledger authority or write permission. */
final class AiCompactBundle {
    static final String VERSION="bf-ai-stage-v3-offline";
    static final List<String> NAMES=Arrays.asList("Current roster","Equipment","Metadata","Sphere availability","Sphere catalog","Squads","Unit builds","Unit details");
    static final List<String> INDEX=Arrays.asList("source","start","count","sha256"), DESCRIPTORS=Arrays.asList("source","sheet_id","owner","sha256");
    static final class Grid {
        final int id,rows,cols; final String owner;
        Grid(int id,int rows,int cols,String owner){this.id=id;this.rows=rows;this.cols=cols;this.owner=owner;}
        @Override public boolean equals(Object o){if(!(o instanceof Grid))return false;Grid g=(Grid)o;return id==g.id&&rows==g.rows&&cols==g.cols&&Objects.equals(owner,g.owner);}
        @Override public int hashCode(){return Objects.hash(id,rows,cols,owner);}
    }
    static final class Observation {
        final String pointer,source; final long revision; final Map<Integer,Grid> grids; final long cells;
        Observation(String pointer,String source,long revision,List<Grid> grids)throws IOException{
            require(literal(pointer)&&validHash(source)&&revision>0,"observation context");this.pointer=pointer;this.source=source;this.revision=revision;
            Map<Integer,Grid> map=new TreeMap<>();long cells=0;int pointers=0;
            for(Grid g:grids){require(g!=null&&g.id>=0&&g.rows>0&&g.cols>0&&literal(g.owner)&&map.put(g.id,g)==null,"grid identity");
                long n=(long)g.rows*g.cols;require(n<=BOOK_CELLS-cells,"observed capacity");cells+=n;
                if(g.owner.equals("pointer")){require(g.rows==1&&g.cols==1,"pointer shape");pointers++;}}
            require(pointers==1,"pointer coverage");this.cells=cells;this.grids=Collections.unmodifiableMap(map);
        }
        boolean same(Observation o){return o!=null&&revision==o.revision&&source.equals(o.source)&&pointer.equals(o.pointer)&&grids.equals(o.grids);}
    }
    interface Backend {
        Observation inspect() throws IOException;
        Rows rows(int sheet) throws IOException;
        /** Read-only exact retained range comparisons. Default is sequential;
         * a native backend may group them without weakening literal equality. */
        default void compareRetained(List<AiStagePlan.Chunk> chunks)throws IOException{
            require(!chunks.isEmpty()&&chunks.size()<=2,"retained group size");
            for(AiStagePlan.Chunk c:chunks){
                int[] seen={0};
                rows(c.sheet).read(c.start,c.rows.size(),row->{
                    require(seen[0]<c.rows.size()&&row!=null&&row.equals(c.rows.get(seen[0]++)),"retained segment differs from verified candidate");
                });
                require(seen[0]==c.rows.size(),"reuse range count");
            }
        }
        /** Explicit schema domain, not write authority. */
        default boolean foregroundSchema(){return false;}
        default Rows physical(Grid grid,String sha)throws IOException{return rows(grid.id);}
        default AiPackedDetails.Decoder packedDecoder()throws IOException{throw new IOException("packed decoder unavailable");}
    }
    static final class Result {
        final State state; final Verified details; final Observation observed;
        private Result(State s,Verified v,Observation o){state=s;details=v;observed=o;}
        /** Allocation reuse is proven only for the exact observed compact pointer. */
        Planned plan(Rows target,int count,String sha,String alias,String parent,String source,long revision,long otherCells)throws IOException{
            require(parent.equals(digest(observed.pointer.getBytes(StandardCharsets.UTF_8))),"parent pointer receipt");
            return AiCompactDetails.plan(state,details.sources,state.receipt(),state.pointer,state.source,state.revision,target,count,sha,alias,parent,source,revision,true,otherCells);
        }
    }
    static Map<?,?> map(Object x)throws IOException{require(x instanceof Map,"object");return (Map<?,?>)x;}
    static List<?> list(Object x)throws IOException{require(x instanceof List,"array");return (List<?>)x;}
    static String str(Object x)throws IOException{require(literal(x),"literal");return (String)x;}
    static String hash(Object x)throws IOException{String s=str(x);require(validHash(s),"hash");return s;}
    static long num(Object x)throws IOException{require(x instanceof Integer||x instanceof Long,"integer");return ((Number)x).longValue();}
    static int integer(Object x)throws IOException{long n=num(x);require(n>=0&&n<=Integer.MAX_VALUE,"integer bounds");return (int)n;}
    private static int uint(String x)throws IOException{require(x.matches("0|[1-9][0-9]{0,9}"),"canonical integer");try{return integer(Long.parseLong(x));}catch(NumberFormatException e){throw new IOException("integer bounds",e);}}
    static void keys(Map<?,?> m,String... k)throws IOException{require(m.keySet().equals(new HashSet<>(Arrays.asList(k))),"manifest fields");}
    static Grid grid(Map<?,?> ref,Observation o,Set<Integer> used)throws IOException{
        int id=integer(ref.get("sheetId")),r=integer(ref.get("rows")),c=integer(ref.get("cols"));String owner=str(ref.get("owner"));
        Grid g=o.grids.get(id);require(owner.matches("stage:[A-Za-z0-9_-]{1,64}")&&r>0&&c>0&&c<=128&&new Grid(id,r,c,owner).equals(g)&&used.add(id),"physical ownership/alias");return g;
    }
    static final class Budget {long cells,bytes;void add(long c,long b)throws IOException{cells+=c;bytes+=b;require(cells<=MAX_CELLS&&bytes<=MAX_BYTES,"logical export cap");}}
    static List<String> read(Grid g,Rows rows,String sha,Budget budget,Sink sink)throws IOException{
        MessageDigest h=sha256();h.update((byte)'[');int[] n={0};List<String> header=new ArrayList<>();long[] bytes={2};
        require((long)g.rows*g.cols<=MAX_CELLS,"table size");
        for(int start=0;start<g.rows;){int length=Math.min(g.rows-start,Math.min(1200,20000/g.cols)),end=start+length;
        rows.read(start,length,r->{require(n[0]<end&&r!=null&&r.size()==g.cols,"literal shape");for(Object v:r)require(literal(v),"literal cell");
            byte[] b=encode(r);bytes[0]+=b.length+(n[0]==0?0:1);require(bytes[0]<=MAX_BYTES,"table bytes");
            if(n[0]++==0){require(!r.contains("")&&new HashSet<>(r).size()==g.cols,"header");header.addAll(r);}else h.update((byte)',');h.update(b);sink.row(r);});require(n[0]==end,"literal page count");start=end;}
        h.update((byte)']');require(n[0]==g.rows&&R90Fast.hex(h.digest()).equals(sha),"table literal digest");if(budget!=null)budget.add((long)g.rows*g.cols,bytes[0]);return header;
    }
    private static List<List<String>> small(Map<?,?> ref,Observation o,Set<Integer> used,Backend b,List<String> header,int limit)throws IOException{
        keys(ref,"sheetId","owner","rows","cols","sha256");Grid g=grid(ref,o,used);require(g.rows<=limit&&g.cols==header.size(),"descriptor bounds");
        List<List<String>> rows=new ArrayList<>();require(read(g,b.rows(g.id),hash(ref.get("sha256")),null,r->rows.add(new ArrayList<>(r))).equals(header),"descriptor header");return rows;
    }
    /** Shared exact literal and cross-table checks for synthetic v2/v3/v4. */
    static Budget verifyDirect(Map<String,Map<?,?>> tables,Observation o,Set<Integer> used,Backend b,long rev,String membership,String roster)throws IOException{
        require(tables.size()==7&&!tables.containsKey("Unit details")&&NAMES.containsAll(tables.keySet()),"direct table coverage");
        Budget budget=new Budget();Map<String,String> meta=new HashMap<>();Set<String> current=new HashSet<>(),builds=new HashSet<>();
        for(Map.Entry<String,Map<?,?>> e:tables.entrySet()){
            String name=e.getKey();Map<?,?> t=e.getValue();keys(t,"name","sheetId","owner","rows","cols","sha256");Grid g=grid(t,o,used);int[] count={0},availability={-1},status={-1};
            read(g,b.rows(g.id),hash(t.get("sha256")),budget,r->{
                if(count[0]++==0){
                    if(name.equals("Metadata"))require(r.equals(Arrays.asList("key","value")),"metadata header");
                    if(name.equals("Current roster")||name.equals("Unit builds"))require(r.get(0).equals("copy_id")&&r.contains("unit_id")&&r.contains("name")&&(!name.equals("Current roster")||r.contains("membership")),"membership header");
                    if(name.equals("Sphere availability")){availability[0]=r.indexOf("available_now");status[0]=r.indexOf("availability_state");require(availability[0]>=0&&status[0]>=0&&r.contains("sphere_id"),"sphere header");}
                    if(name.equals("Equipment"))require(r.containsAll(Arrays.asList("copy_id","slot","state","assignment_recorded_at")),"equipment header");
                    if(name.equals("Squads"))require(r.containsAll(Arrays.asList("copy_id","position","slot_state","leader_state")),"squad header");return;}
                if(name.equals("Metadata"))require(meta.put(r.get(0),r.get(1))==null,"metadata duplicate");
                if(name.equals("Current roster")||name.equals("Unit builds")){Set<String> ids=name.equals("Current roster")?current:builds;require(ids.size()<5000&&R90Fast.id(r.get(0))&&ids.add(r.get(0)),"copy membership");}
                if(name.equals("Sphere availability"))require(r.get(availability[0]).isEmpty()&&r.get(status[0]).equals("UNKNOWN"),"sphere availability claim");
            });
        }
        require(!current.isEmpty()&&current.equals(builds)&&Integer.toString(current.size()).equals(meta.get("membership_count"))&&"OFFLINE_FINAL_COMPARISON_MATCH".equals(meta.get("comparison_status"))&&Long.toString(rev).equals(meta.get("ledger_revision"))&&Long.toString(rev).equals(meta.get("final_revision"))&&membership.equals(meta.get("membership_sha256"))&&roster.equals(meta.get("roster_sha256")),"membership/metadata proof");
        return budget;
    }
    /** Parsed pointer must reproduce the exact observed canonical JSON (duplicates and
     * alternate encodings cannot be silently normalized). Synthetic scope only. */
    static Result verify(Map<?,?> p,Backend b)throws IOException{
        Observation o=b.inspect();require(new String(encode(p),StandardCharsets.UTF_8).equals(o.pointer),"pointer bytes");
        keys(p,"schema","generation","proof_scope","source_revision","source_sha256","membership_sha256","roster_sha256","tables","overlay");
        require(!b.foregroundSchema()&&VERSION.equals(p.get("schema"))&&"OFFLINE_SYNTHETIC_ONLY".equals(p.get("proof_scope"))&&str(p.get("generation")).matches("[A-Za-z0-9_-]{1,64}"),"synthetic schema only");
        long rev=num(p.get("source_revision"));String source=hash(p.get("source_sha256"));require(rev>0&&o.revision>=rev&&source.equals(o.source),"source context");
        String membership=hash(p.get("membership_sha256")),roster=hash(p.get("roster_sha256"));
        Map<?,?> overlay=map(p.get("overlay"));keys(overlay,"parent_pointer_sha256","state_sha256","allocated","index","descriptors");
        long allocated=num(overlay.get("allocated"));require(o.cells<=allocated&&allocated<=BOOK_CELLS,"allocation receipt");
        Set<Integer> used=new HashSet<>();Map<String,Map<?,?>> tables=new TreeMap<>();List<?> manifest=list(p.get("tables"));require(manifest.size()==8,"table coverage");
        for(Object v:manifest){Map<?,?> t=map(v);String name=str(t.get("name"));require(NAMES.contains(name)&&tables.put(name,t)==null,"table name");}
        Map<?,?> detail=tables.remove("Unit details");require(detail!=null,"detail table");keys(detail,"name","rows","cols","sha256","storage");require("compact".equals(detail.get("storage"))&&integer(detail.get("cols"))==6,"detail storage");
        Budget budget=verifyDirect(tables,o,used,b,rev,membership,roster);
        List<List<String>> ix=small(map(overlay.get("index")),o,used,b,INDEX,MAX_GROUPS+2),ds=small(map(overlay.get("descriptors")),o,used,b,DESCRIPTORS,MAX_SOURCES+1);
        Map<String,Source> sources=new TreeMap<>();Map<String,Rows> inputs=new TreeMap<>();
        for(List<String> r:ds.subList(1,ds.size())){String alias=r.get(0);int id=uint(r.get(1));Grid g=o.grids.get(id);require(alias.matches("[A-Za-z0-9_-]{1,32}")&&!sources.containsKey(alias)&&used.add(id)&&g!=null&&g.cols==6&&g.owner.matches("stage:[A-Za-z0-9_-]{1,64}")&&g.owner.equals(r.get(2)),"source ownership/alias");sources.put(alias,new Source(g.rows,hash(r.get(3))));inputs.put(alias,b.physical(g,r.get(3)));}
        List<Span> spans=new ArrayList<>();for(List<String> r:ix.subList(1,ix.size()))spans.add(new Span(r.get(0),uint(r.get(1)),uint(r.get(2)),hash(r.get(3))));
        State state=new State(hash(overlay.get("parent_pointer_sha256")),source,rev,allocated,hash(detail.get("sha256")),integer(detail.get("rows")),sources,spans);
        HashRows logical=new HashRows();Verified v=AiCompactDetails.verify(state,inputs,hash(overlay.get("state_sha256")),state.pointer,source,rev,r->logical.add(encode(r)));
        require(logical.finish().equals(state.target),"logical digest");budget.add((long)state.rows*6,logical.bytes);
        require(o.same(b.inspect()),"observation moved");return new Result(state,v,o);
    }
}

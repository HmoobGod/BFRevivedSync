package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;
import static com.hmoobgod.bfrevivedsync.AiCompactDetails.*;

/** Exact v2/v4 synthetic reader and prior proof. The existing production v2
 * reader is unchanged; this class never grants live publication authority. */
final class AiPackedBundle {
    static final String VERSION="bf-ai-stage-v4-packed-offline", LIVE_VERSION="bf-ai-stage-v4-packed", LEGACY="bf-ai-stage-v2", DETAIL="Unit details";
    static final class Proof {
        final Observation observed;final long revision;final String generation;final Map<String,Map<?,?>> tables;final Map<?,?> physical;
        final Map<String,List<Map<?,?>>> segments; final boolean foreground;
        private Proof(Observation o,long r,String g,Map<String,Map<?,?>> t,Map<?,?> p){this(o,r,g,t,p,null,false);}
        Proof(Observation o,long r,String g,Map<String,Map<?,?>> t,Map<?,?> p,Map<String,List<Map<?,?>>> segments,boolean foreground){this.foreground=foreground;observed=o;revision=r;generation=g;tables=Collections.unmodifiableMap(t);physical=p;this.segments=segments==null?null:Collections.unmodifiableMap(segments);}
    }
    static Proof verify(Map<?,?> p,Backend b)throws IOException{return verify(p,b,false);}
    /** Admit the prior published bundle as historical readback only. Its own
     * source digest is not the current ledger proof; the writer must still
     * independently prove the new source at all publication boundaries. */
    static Proof verifyPrior(Map<?,?> p,Backend b)throws IOException{return verify(p,b,true);}
    private static Proof verify(Map<?,?> p,Backend b,boolean historical)throws IOException{
        if(AiSegmentedBundle.isSegmented(p.get("schema")))return AiSegmentedBundle.verify(p,b,historical);
        Observation o=b.inspect();require(new String(encode(p),StandardCharsets.UTF_8).equals(o.pointer),"pointer bytes");
        boolean foreground=b.foregroundSchema();
        boolean packed=(foreground?LIVE_VERSION:VERSION).equals(p.get("schema"));require(packed||LEGACY.equals(p.get("schema")),"packed or legacy schema");
        if(packed)keys(p,"schema","generation","proof_scope","source_revision","source_sha256","membership_sha256","roster_sha256","tables","packed_details");
        else keys(p,"schema","generation","proof_scope","source_revision","source_sha256","membership_sha256","roster_sha256","tables");
        String generation=str(p.get("generation"));require((foreground?"FOREGROUND_CONFIRMED_LEDGER":"OFFLINE_SYNTHETIC_ONLY").equals(p.get("proof_scope"))&&generation.matches("[A-Za-z0-9_-]{1,64}"),"packed synthetic scope");
        long rev=num(p.get("source_revision"));String source=hash(p.get("source_sha256"));
        require(rev>0&&rev<=o.revision&&(source.equals(o.source)||(historical&&rev<o.revision)),"packed source context");
        String membership=hash(p.get("membership_sha256")),roster=hash(p.get("roster_sha256"));
        Map<String,Map<?,?>> refs=new TreeMap<>();List<?> manifest=list(p.get("tables"));require(manifest.size()==8,"table coverage");
        for(Object v:manifest){Map<?,?> t=map(v);String name=str(t.get("name"));require(NAMES.contains(name)&&refs.put(name,Collections.unmodifiableMap(new HashMap<>(t)))==null,"table name");}
        Map<String,Map<?,?>> direct=new TreeMap<>(refs);Map<?,?> detail=direct.remove(DETAIL);require(detail!=null,"detail table");Set<Integer> used=new HashSet<>();
        Budget budget=verifyDirect(direct,o,used,b,rev,membership,roster);Map<?,?> physical=null;
        if(packed){keys(detail,"name","rows","cols","sha256","storage");require("packed".equals(detail.get("storage"))&&integer(detail.get("cols"))==6,"packed logical shape");
            physical=Collections.unmodifiableMap(new HashMap<>(map(p.get("packed_details"))));keys(physical,"sheetId","rows","cols","owner","sha256");Grid g=grid(physical,o,used);require(g.cols==3,"packed physical shape");
            int n=integer(detail.get("rows"));long bytes=AiPackedDetails.verify(b.rows(g.id),g.rows,n,hash(detail.get("sha256")),hash(physical.get("sha256")),b.packedDecoder(),null);budget.add((long)n*6,bytes);
        }else{keys(detail,"name","sheetId","rows","cols","owner","sha256");Grid g=grid(detail,o,used);require(g.cols==6,"legacy detail shape");require(read(g,b.rows(g.id),hash(detail.get("sha256")),budget,r->{}).equals(HEADER),"legacy detail header");}
        require(o.same(b.inspect()),"packed observation moved");return new Proof(o,rev,generation,refs,physical,null,foreground);
    }
}

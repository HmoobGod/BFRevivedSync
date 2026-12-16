package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.require;

/** Independently prepared, explicitly selected historical-only diagnostic pins.
 * The imported plan is a trust input, not proof of a live account or a grant.
 * Never contains tokens. No write capability.
 */
final class JsonDiagnosticPlan {
    static final Set<String> TABLES=Collections.unmodifiableSet(new HashSet<>(Arrays.asList("Current roster","Unit builds","Unit details","Equipment","Squads","Metadata","Sphere catalog","Sphere availability")));
    final JsonDriveReadTransport.Descriptor root;
    final String innerSha, name, sha;
    final long revision;
    final Map<String,String> trusted;
    final Set<String> approved;
    final Map<String,Long> counts;
    final String resultSha;
    private JsonDiagnosticPlan(JsonDriveReadTransport.Descriptor root,String inner,long revision,String name,String sha,Map<String,String> trusted,Set<String> approved,Map<String,Long> counts,String resultSha){this.root=root;innerSha=inner;this.revision=revision;this.name=name;this.sha=sha;this.trusted=Collections.unmodifiableMap(trusted);this.approved=Collections.unmodifiableSet(approved);this.counts=Collections.unmodifiableMap(counts);this.resultSha=resultSha;}
    static String text(Object x)throws IOException{require(AiStageJson.literal(x),"plan literal");return (String)x;}
    static String hash(Object x)throws IOException{String s=text(x);require(AiStageJson.validHash(s),"plan hash");return s;}
    static long number(Object x,long min,long max)throws IOException{require(x instanceof Long&&(Long)x>=min&&(Long)x<=max,"plan integer");return (Long)x;}
    static Map<?,?> object(Object x,String...keys)throws IOException{require(x instanceof Map,"plan object");Map<?,?> m=(Map<?,?>)x;require(m.keySet().equals(new HashSet<>(Arrays.asList(keys))),"plan fields");return m;}
    static JsonDiagnosticPlan decode(byte[] raw)throws IOException{
        require(raw!=null&&raw.length>0&&raw.length<=16384,"plan size");Map<?,?> m=object(new JsonHistoricalManifest.Decoder(raw).parse(),"schema","scope","write_authorized","freshness_verified","revision","root","inner_sha256","approved_ids","table_sha256","query","expected_counts","result_sha256");
        require("bf-json-read-diagnostic-v1".equals(m.get("schema"))&&"HISTORICAL_ONLY".equals(m.get("scope"))&&Boolean.FALSE.equals(m.get("write_authorized"))&&Boolean.FALSE.equals(m.get("freshness_verified")),"historical-only plan");
        Map<?,?> r=object(m.get("root"),"id","sha256","bytes");String rootId=text(r.get("id"));require(TrackerTarget.isId(rootId),"root ID");JsonDriveReadTransport.Descriptor root=new JsonDriveReadTransport.Descriptor(rootId,hash(r.get("sha256")),(int)number(r.get("bytes"),1,512*1024));
        require(m.get("approved_ids") instanceof List,"approved list");List<?> ids=(List<?>)m.get("approved_ids");require(ids.size()>=2&&ids.size()<=65,"diagnostic ID bound");Set<String> approved=new TreeSet<>();for(Object x:ids){String id=text(x);require(TrackerTarget.isId(id)&&approved.add(id),"approved ID");}require(approved.contains(rootId),"root approval");
        Map<?,?> t=object(m.get("table_sha256"),TABLES.toArray(new String[0]));Map<String,String> trusted=new TreeMap<>();for(String n:TABLES)trusted.put(n,hash(t.get(n)));
        String name=text(m.get("query"));require(name.length()>0&&name.length()<=256&&name.matches("[\\x20-\\x7E]+"),"ASCII name");
        Map<?,?> c=object(m.get("expected_counts"),"Current roster","Unit builds","Unit details","Equipment","Squads");Map<String,Long> counts=new TreeMap<>();for(Object k:c.keySet())counts.put((String)k,number(c.get(k),0,500000));require(counts.get("Current roster")>0&&counts.get("Current roster").equals(counts.get("Unit builds")),"expected copy counts");
        return new JsonDiagnosticPlan(root,hash(m.get("inner_sha256")),number(m.get("revision"),1,Long.MAX_VALUE),name,AiStageJson.digest(raw),trusted,approved,counts,hash(m.get("result_sha256")));
    }
    /** External checkpoint pin must be supplied separately, not copied from imported plan. */
    boolean matchesPin(String expected){return expected!=null&&AiStageJson.validHash(expected.trim())&&sha.equals(expected.trim());}
    /** Exact set returned by the Picker, no extra/missing IDs or duplicates. */
    boolean pickedExactly(Collection<String> scopes,String picked){
        if(scopes==null||scopes.size()!=1||!scopes.contains(TrackerGrant.SCOPE)||picked==null||picked.length()>14000)return false;
        Set<String> found=new HashSet<>();for(String id:picked.split(",",-1))if(!TrackerTarget.isId(id)||!found.add(id))return false;return found.equals(approved);
    }
    String pickerIds(){StringBuilder b=new StringBuilder();for(String id:approved){if(b.length()>0)b.append(',');b.append(id);}return b.toString();}
    /** Canonical row multiset receipt, independent of shard ordering. */
    static String resultDigest(Map<String,List<List<String>>> rows){Map<String,Object> sorted=new TreeMap<>();for(Map.Entry<String,List<List<String>>> e:rows.entrySet()){List<List<String>> list=new ArrayList<>(e.getValue());Collections.sort(list,(a,b)->{for(int i=0;i<Math.min(a.size(),b.size());i++){int c=a.get(i).compareTo(b.get(i));if(c!=0)return c;}return Integer.compare(a.size(),b.size());});sorted.put(e.getKey(),list);}return AiStageJson.digest(AiStageJson.encode(sorted));}
    void verifyBinding(JsonHistoricalReadSession session)throws IOException{Set<String> actual=new HashSet<>();actual.add(root.fileId);for(JsonDriveReadTransport.Descriptor d:session.manifest.mapped.values())actual.add(d.fileId);require(actual.equals(approved)&&session.historicalRevision()==revision,"exact mirror binding");}
    void verify(JsonHistoricalQuery.Result result)throws IOException{require(result!=null&&!result.freshnessVerified()&&result.revision==revision&&result.rows.keySet().equals(counts.keySet())&&result.copies==counts.get("Current roster"),"diagnostic result identity");for(String key:counts.keySet())require(result.rows.get(key).size()==counts.get(key),"diagnostic row count");require(resultSha.equals(resultDigest(result.rows)),"diagnostic row digest");}
}

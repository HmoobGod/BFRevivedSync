package com.hmoobgod.bfrevivedsync;
import java.util.*;
import java.io.*;
import static com.hmoobgod.bfrevivedsync.JsonHistoricalReadSessionTest.*;
import static com.hmoobgod.bfrevivedsync.JsonDriveReadTransportTest.check;
public final class JsonDiagnosticPlanTest {
    static int count;
    static void ok(String label){count++;System.out.println("PASS "+label);}
    static Map<String,Object> plan(JsonHistoricalQueryTest.FixtureQuery f,JsonHistoricalQuery.Result r){byte[] b=f.f.bytes();List<Object> approved=new ArrayList<>(f.ids.values());approved.add(ROOT);Map<String,Object> counts=new TreeMap<>();for(Map.Entry<String,List<List<String>>> e:r.rows.entrySet())counts.put(e.getKey(),e.getValue().size());return obj("schema","bf-json-read-diagnostic-v1","scope","HISTORICAL_ONLY","write_authorized",false,"freshness_verified",false,"revision",1,"root",obj("id",ROOT,"sha256",sha(b),"bytes",b.length),"inner_sha256",f.f.inner(),"approved_ids",approved,"table_sha256",f.f.trusted,"query","Test Unit","expected_counts",counts,"result_sha256",JsonDiagnosticPlan.resultDigest(r.rows));}
    static JsonDiagnosticPlan decode(Map<String,Object> p)throws IOException{return JsonDiagnosticPlan.decode(AiStageJson.encode(p));}
    public static void main(String[] args)throws Exception{
        JsonHistoricalQueryTest.FixtureQuery f=new JsonHistoricalQueryTest.FixtureQuery();JsonHistoricalQuery.Result r=f.open().findExactAsciiName("test unit");Map<String,Object> p=plan(f,r);JsonDiagnosticPlan d=decode(p);d.verify(r);d.verifyBinding(f.open());ok("plan and exact result digest");
        check(d.matchesPin(sha(AiStageJson.encode(p)))&&!d.matchesPin(null)&&!d.matchesPin("")&&!d.matchesPin(String.join("",Collections.nCopies(64,"0"))));ok("independent plan pin required");
        List<String> scopes=Collections.singletonList(TrackerGrant.SCOPE);check(d.pickedExactly(scopes,d.pickerIds()));ok("exact file set");
        List<String> rev=new ArrayList<>(d.approved);Collections.reverse(rev);check(d.pickedExactly(scopes,String.join(",",rev)));ok("picker order independent");
        check(!d.pickedExactly(scopes,null)&&!d.pickedExactly(scopes,ROOT));ok("missing picker IDs refused");
        check(!d.pickedExactly(scopes,d.pickerIds()+",extra-file-000000")&&!d.pickedExactly(scopes,d.pickerIds()+","+ROOT));ok("extra and duplicate picker IDs refused");
        check(!d.pickedExactly(Arrays.asList(TrackerGrant.SCOPE,"scope.other"),d.pickerIds()));ok("expanded grant refused");
        Map<String,Object> bad=new TreeMap<>(p);bad.put("write_authorized",true);reject(()->decode(bad));ok("write claim refused");
        Map<String,Object> bad2=new TreeMap<>(p);bad2.put("freshness_verified",true);reject(()->decode(bad2));ok("freshness claim refused");
        Map<String,Object> bad3=new TreeMap<>(p);bad3.put("token","not-accepted");reject(()->decode(bad3));ok("unknown credential field refused");
        Map<String,Object> bad4=new TreeMap<>(p);bad4.put("approved_ids",Arrays.asList(ROOT,ROOT));reject(()->decode(bad4));ok("duplicate plan ID refused");
        Map<String,Object> bad5=new TreeMap<>(p);bad5.put("result_sha256",String.join("",Collections.nCopies(64,"0")));JsonDiagnosticPlan wrong=decode(bad5);reject(()->wrong.verify(r));ok("wrong result digest refused");
        Map<String,Object> bad6=new TreeMap<>(p);bad6.put("revision",2);JsonDiagnosticPlan wrongRev=decode(bad6);reject(()->wrongRev.verify(r));ok("wrong result revision refused");
        reject(()->JsonDiagnosticPlan.decode(new byte[16385]));ok("oversize plan refused");
        Map<String,Object> extra=new TreeMap<>(p);List<String> ids=new ArrayList<>(d.approved);ids.add("extra-file-000000");extra.put("approved_ids",ids);JsonDiagnosticPlan extraPlan=decode(extra);reject(()->extraPlan.verifyBinding(f.open()));ok("approved set must match mirror mapping");
        System.out.println("TOTAL "+count+" PASS");
    }
}

package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.JsonHistoricalReadSessionTest.*;
import static com.hmoobgod.bfrevivedsync.JsonDriveReadTransportTest.check;

public final class JsonHistoricalQueryTest {
    static int count;
    static void ok(String s){count++;System.out.println("PASS "+s);}
    static List<Object> a(Object... x){return Arrays.asList(x);}
    static String hash(String s){return sha(AiStageJson.encode(s));}
    static class FixtureQuery {
        final Harness h=new Harness();final Fixture f=new Fixture();final Map<String,Object> objects=new TreeMap<>(),ids=new TreeMap<>();final Map<String,String> files=new HashMap<>();
        FixtureQuery(){
            table("Current roster",a(a("101","12345","Test Unit"),a("102","12345","Test Unit")),"unit-0012");
            table("Unit builds",a(a("101"),a("102")),"unit-0012");
            table("Unit details",a(a("101","sp"),a("102","sp")),"unit-0012");
            table("Equipment",a(a("101","1"),a("102","1")),"unit-0012");
            table("Squads",a(a("1","1","1","101"),a("1","1","2","102")),"shared");
            index("test unit",a(a("101","unit-0012"),a("102","unit-0012")));
            f.manifest.put("objects",objects);f.wrapper.put("drive_ids",ids);
        }
        String emit(Object data){byte[] b=AiStageJson.encode(data);String addr=sha(b)+".json";if(!objects.containsKey(addr)){String id=String.format(Locale.ROOT,"synthetic-file-%05d",objects.size()+1);objects.put(addr,b.length);ids.put(addr,id);f.approved.add(id);h.responses.put(id,b);}return addr;}
        @SuppressWarnings("unchecked") void table(String n,List<Object> data,String g){Map<String,Object> t=(Map<String,Object>)f.tables.get(n);Map<String,List<Object>> groups=new TreeMap<>();List<Object> runs=new ArrayList<>();String prev=null;int num=0;
            for(Object o:data){List<?> r=(List<?>)o;String k=(String)r.get(0);groups.computeIfAbsent(k,v->new ArrayList<>()).add(r);if(!k.equals(prev)){if(prev!=null)runs.add(a(prev,num));prev=k;num=0;}num++;}if(prev!=null)runs.add(a(prev,num));List<Object> entities=new ArrayList<>();for(Map.Entry<String,List<Object>> e:groups.entrySet())entities.add(a(e.getKey(),e.getValue()));String addr=emit(entities);files.put(n,addr);t.put("parts",a(obj("group",g,"prefix","","file",addr,"entities",groups.size())));t.put("order",a(emit(runs)));t.put("runs",runs.size());t.put("rows",data.size()+1);List<Object> all=new ArrayList<>();all.add(t.get("header"));all.addAll(data);String digest=sha(AiStageJson.encode(all));t.put("sha256",digest);f.trusted.put(n,digest);
        }
        void index(String label,List<Object> links){String addr=emit(a(a(label,links)));files.put("index",addr);f.manifest.put("index",a(obj("group",hash(label).substring(0,1),"prefix","","file",addr,"entities",1)));}
        JsonHistoricalReadSession open()throws IOException{byte[] b=f.bytes();return h.open(b,sha(b),f.inner(),1,f.trusted,f.approved,8192,64L*1024*1024);}
    }
    public static void main(String[] args)throws Exception{
        FixtureQuery f=new FixtureQuery();JsonHistoricalReadSession s=f.open();JsonHistoricalQuery.Result r=s.findExactAsciiName("TEST UNIT");check(r.copies==2&&!r.freshnessVerified()&&r.rows.get("Squads").size()==2&&r.rows.get("Equipment").size()==2&&s.requests()==7);ok("two distinct copies, grouped detail and squad links");
        reject(()->s.findExactAsciiName("Tést Unit"));ok("non ASCII explicit refusal");
        reject(()->s.findExactAsciiName("missing"));ok("missing name is unavailable, not absence");
        FixtureQuery missing=new FixtureQuery();missing.ids.remove(missing.files.get("Equipment"));JsonHistoricalReadSession ms=missing.open();reject(()->ms.findExactAsciiName("test unit"));ok("partial mirror missing required object refuses result");
        FixtureQuery dup=new FixtureQuery();String old=dup.files.get("index");dup.index("test unit",a(a("101","unit-0012"),a("101","unit-0012")));dup.objects.remove(old);dup.ids.remove(old);JsonHistoricalReadSession ds=dup.open();reject(()->ds.findExactAsciiName("test unit"));ok("duplicate indexed copy rejected");
        FixtureQuery wrong=new FixtureQuery();String old2=wrong.files.get("index");wrong.index("test unit",a(a("999","unit-0012")));wrong.objects.remove(old2);wrong.ids.remove(old2);JsonHistoricalReadSession ws=wrong.open();reject(()->ws.findExactAsciiName("test unit"));ok("missing indexed copy rejected");
        System.out.println("TOTAL "+count+" PASS");
    }
}

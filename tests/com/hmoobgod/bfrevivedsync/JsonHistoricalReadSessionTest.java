package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.net.URL;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import static com.hmoobgod.bfrevivedsync.JsonDriveReadTransportTest.check;

/** Synthetic and optional private historical HTTPS fixtures; no real network. */
public final class JsonHistoricalReadSessionTest {
    static final String ROOT="synthetic-manifest-0001",ID="synthetic-object-00001";
    static final byte[] DATA="[[\"42\",[[\"42\"]]]]".getBytes(StandardCharsets.UTF_8);
    static final String ADDRESS=AiStageJson.digest(DATA)+".json";
    static final String[] NAMES={"Current roster","Equipment","Metadata","Sphere availability","Sphere catalog","Squads","Unit builds","Unit details"};
    static final String[][] HEADERS={{"copy_id","unit_id","name"},{"copy_id","slot"},{"key"},{"sphere_id"},{"sphere_id","field"},{"deck_type","number","position","copy_id"},{"copy_id"},{"copy_id","field"}};
    static int passed;
    static void pass(String s){passed++;System.out.println("PASS "+s);}
    interface Checked{void run()throws Exception;}
    static void reject(Checked c)throws Exception{try{c.run();throw new AssertionError("accepted invalid fixture");}catch(IOException|IllegalArgumentException expected){}}
    static Map<String,Object> obj(Object... a){Map<String,Object> m=new TreeMap<>();for(int i=0;i<a.length;i+=2)m.put((String)a[i],a[i+1]);return m;}
    static String sha(byte[] b){return AiStageJson.digest(b);}
    static final class Harness {
        final Map<String,byte[]> responses=new HashMap<>();int opens,status=200;String retry;long elapsed,wall=1700000000000L;
        final SheetsRateLimit.Window window=new SheetsRateLimit.Window(()->elapsed,()->wall);
        HttpsURLConnection connection(URL url){opens++;String path=url.getPath();check("www.googleapis.com".equals(url.getHost())&&path.startsWith("/drive/v3/files/")&&"alt=media".equals(url.getQuery()));String id=path.substring("/drive/v3/files/".length());JsonDriveReadTransportTest.Mock m=new JsonDriveReadTransportTest.Mock(url);m.status=status;m.retry=retry;m.bytes=responses.get(id);check(m.bytes!=null);return m;}
        JsonHistoricalReadSession open(byte[] wrapper,String rootHash,String inner,long rev,Map<String,String> trusted,Set<String> approved,int requests,long bytes)throws IOException{
            responses.put(ROOT,wrapper);return JsonHistoricalReadSession.open(Collections.singleton(TrackerGrant.SCOPE),approved,new JsonDriveReadTransport.Descriptor(ROOT,rootHash,wrapper.length),inner,rev,trusted,()->"fixture-token",()->{},this::connection,window,requests,bytes);
        }
    }
    static final class Fixture {
        final Map<String,String> trusted=new HashMap<>();final Set<String> approved=new HashSet<>(Arrays.asList(ROOT,ID));final Map<String,Object> manifest,wrapper,tables=new TreeMap<>();
        Fixture(){for(int i=0;i<NAMES.length;i++){String name=NAMES[i];List<String> header=Arrays.asList(HEADERS[i]);String digest=sha(AiStageJson.encode(Collections.singletonList(header)));trusted.put(name,digest);tables.put(name,obj("header",header,"rows",1,"sha256",digest,"parts",Collections.emptyList(),"order",Collections.emptyList(),"runs",0));}
            // Routing-only fixture; complete table content parity is covered by Python, not this descriptor test.
            manifest=obj("schema","bf-grouped-stable-historical-v3","scope","HISTORICAL_EXPORT_ONLY","revision",1,"tables",tables,"index",Collections.singletonList(obj("group","a","prefix","","file",ADDRESS,"entities",1)),"objects",obj(ADDRESS,DATA.length),"freshness_verified",false,"write_authorized",false);
            wrapper=obj("schema","bf-grouped-historical-connector-mirror-v1","scope","PARTIAL_HISTORICAL_ONLY","manifest",manifest,"manifest_sha256","","drive_ids",obj(ADDRESS,ID),"freshness_verified",false,"write_authorized",false);
        }
        byte[] bytes(){wrapper.put("manifest_sha256",inner());return AiStageJson.encode(wrapper);}
        String inner(){return sha(AiStageJson.encode(manifest));}
        JsonHistoricalReadSession open(Harness h)throws IOException{byte[] b=bytes();h.responses.put(ID,DATA);return h.open(b,sha(b),inner(),1,trusted,approved,8192,64L*1024*1024);}
    }
    public static void main(String[] args)throws Exception{
        Fixture f=new Fixture();Harness h=new Harness();JsonHistoricalReadSession s=f.open(h);check(s.historicalRevision()==1&&!s.freshnessVerified()&&s.availableObjects().equals(Collections.singleton(ADDRESS)));check(Arrays.equals(s.readObject(ADDRESS),DATA)&&s.requests()==2&&s.reservedBytes()==f.bytes().length+DATA.length);pass("approved manifest and object read");
        reject(()->s.readObject("../unknown"));check(h.opens==2);pass("unmapped object is unavailable");
        byte[] b=f.bytes();reject(()->h.open(b,"0000000000000000000000000000000000000000000000000000000000000000",f.inner(),1,f.trusted,f.approved,8192,64L*1024*1024));pass("wrong root hash");
        reject(()->h.open(b,sha(b),"0000000000000000000000000000000000000000000000000000000000000000",1,f.trusted,f.approved,8192,64L*1024*1024));pass("wrong independent inner hash");
        reject(()->h.open(b,sha(b),f.inner(),2,f.trusted,f.approved,8192,64L*1024*1024));pass("wrong revision");
        Map<String,String> wrong=new HashMap<>(f.trusted);wrong.put(NAMES[0],f.inner());reject(()->h.open(b,sha(b),f.inner(),1,wrong,f.approved,8192,64L*1024*1024));pass("wrong trusted table digest");
        Set<String> onlyRoot=Collections.singleton(ROOT);reject(()->h.open(b,sha(b),f.inner(),1,f.trusted,onlyRoot,8192,64L*1024*1024));pass("object approval separate from manifest");
        for(String field:new String[]{"freshness_verified","write_authorized","scope"}){Fixture bad=new Fixture();bad.wrapper.put(field,field.equals("scope")?"ACTIVE":true);reject(()->bad.open(new Harness()));pass("wrapper rejects "+field);}
        for(String field:new String[]{"freshness_verified","write_authorized","scope"}){Fixture bad=new Fixture();bad.manifest.put(field,field.equals("scope")?"ACTIVE":true);reject(()->bad.open(new Harness()));pass("inner rejects "+field);}
        Fixture bad=new Fixture();bad.wrapper.put("drive_ids",obj(ADDRESS,ROOT));reject(()->bad.open(new Harness()));pass("root alias refused");
        Fixture orphan=new Fixture();orphan.manifest.put("objects",obj(ADDRESS,DATA.length,sha(b)+".json",10));reject(()->orphan.open(new Harness()));pass("orphan descriptor refused");
        Fixture malformed=new Fixture();malformed.manifest.put("index",Collections.singletonList(obj("group","a","prefix","z","file",ADDRESS,"entities",1)));reject(()->malformed.open(new Harness()));pass("invalid prefix refused");
        String json=new String(b,StandardCharsets.UTF_8);for(String invalid:new String[]{" "+json,json.substring(0,json.length()-1)+",\"schema\":\"x\"}",json.replace("\"revision\":1","\"revision\":01"),json.replace("\"revision\":1","\"revision\":1.0"),"["+json+"]"}){byte[] raw=invalid.getBytes(StandardCharsets.UTF_8);reject(()->h.open(raw,sha(raw),f.inner(),1,f.trusted,f.approved,8192,64L*1024*1024));}pass("noncanonical and duplicate JSON refused");
        byte[] utf=b.clone();utf[0]=(byte)0xff;reject(()->h.open(utf,sha(utf),f.inner(),1,f.trusted,f.approved,8192,64L*1024*1024));pass("invalid UTF8 refused");
        Harness limited=new Harness();limited.responses.put(ID,DATA);JsonHistoricalReadSession ls=limited.open(b,sha(b),f.inner(),1,f.trusted,f.approved,2,b.length+DATA.length);ls.readObject(ADDRESS);reject(()->ls.readObject(ADDRESS));check(limited.opens==2);pass("root included in aggregate budget");
        for(int code:new int[]{429,500,502,503,504}){Harness q=new Harness();q.status=code;q.retry="120";reject(()->f.open(q));q.status=200;int count=q.opens;q.elapsed=119999;reject(()->f.open(q));check(q.opens==count);q.elapsed=120000;f.open(q);check(q.opens==count+1);pass("shared Retry-After HTTP "+code);}
        Harness q=new Harness();q.status=429;q.retry="malformed";reject(()->f.open(q));q.status=200;q.elapsed=59999;reject(()->f.open(q));q.elapsed=60000;f.open(q);pass("malformed header default pause");
        Harness date=new Harness();date.status=503;java.text.SimpleDateFormat formatter=new java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'",Locale.US);formatter.setTimeZone(TimeZone.getTimeZone("GMT"));date.retry=formatter.format(new Date(date.wall+90000));reject(()->f.open(date));date.status=200;date.wall+=10000000;date.elapsed=89999;reject(()->f.open(date));date.elapsed=90000;f.open(date);pass("HTTP date uses monotonic window despite wall clock jump");
        Harness objectQuota=new Harness();JsonHistoricalReadSession os=f.open(objectQuota);objectQuota.status=429;objectQuota.retry="60";reject(()->os.readObject(ADDRESS));objectQuota.status=200;reject(()->f.open(objectQuota));objectQuota.elapsed=60000;reject(()->os.readObject(ADDRESS));f.open(objectQuota);pass("object failure blocks reopened root; original stays stopped");
        System.out.println("TOTAL "+passed+" PASS");
        if(args.length==1)historical(Paths.get(args[0]));
    }
    // Optional fixture files are generated locally from separately verified R230/R233 receipts.
    static void historical(Path dir)throws Exception{
        Properties p=new Properties();try(InputStream in=Files.newInputStream(dir.resolve("pins.properties"))){p.load(in);}
        Harness h=new Harness();byte[] root=Files.readAllBytes(dir.resolve("wrapper.json"));Map<String,String> trusted=new HashMap<>();Set<String> approved=new HashSet<>();approved.add(ROOT);
        for(String name:NAMES)trusted.put(name,p.getProperty("table."+name.replace(' ','_')));
        Map<String,String> addresses=new HashMap<>();for(String key:p.stringPropertyNames())if(key.startsWith("object.")){String addr=key.substring(7),id=p.getProperty(key);approved.add(id);addresses.put(addr,id);h.responses.put(id,Files.readAllBytes(dir.resolve(addr)));}
        JsonHistoricalReadSession s=h.open(root,p.getProperty("wrapper"),p.getProperty("inner"),Long.parseLong(p.getProperty("revision")),trusted,approved,8192,64L*1024*1024);
        check(s.availableObjects().equals(addresses.keySet()));for(String addr:addresses.keySet())check(Arrays.equals(s.readObject(addr),Files.readAllBytes(dir.resolve(addr))));
        System.out.println("HISTORICAL FIXTURE PASS requests="+s.requests()+" bytes="+s.reservedBytes()+" fresh="+s.freshnessVerified());
    }
}

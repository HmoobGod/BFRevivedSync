package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.require;

/** Read-only, independently pinned historical connector mirror. No live-pointer semantics. */
final class JsonHistoricalManifest {
    private static final Set<String> TABLES = new HashSet<>(Arrays.asList("Current roster","Unit builds","Unit details","Equipment","Squads","Metadata","Sphere catalog","Sphere availability"));
    private static final Set<String> COPY = new HashSet<>(Arrays.asList("Current roster","Unit builds","Unit details","Equipment"));
    private static Set<String> requiredColumns(String n){
        switch(n){case "Current roster":return new HashSet<>(Arrays.asList("copy_id","unit_id","name"));
        case "Equipment":return new HashSet<>(Arrays.asList("copy_id","slot"));
        case "Unit details":return new HashSet<>(Arrays.asList("copy_id","field"));
        case "Unit builds":return Collections.singleton("copy_id");
        case "Squads":return new HashSet<>(Arrays.asList("deck_type","number","position","copy_id"));
        case "Sphere catalog":return new HashSet<>(Arrays.asList("sphere_id","field"));
        case "Sphere availability":return Collections.singleton("sphere_id");
        default:return Collections.singleton("key");}
    }
    private static final int CAP=JsonDriveReadTransport.MAX_OBJECT_BYTES;
    final Map<String,JsonDriveReadTransport.Descriptor> mapped;
    final long revision;
    final Map<?,?> tables;
    final List<?> index;
    private JsonHistoricalManifest(long revision,Map<String,JsonDriveReadTransport.Descriptor> mapped,Map<?,?> tables,List<?> index){this.revision=revision;this.mapped=Collections.unmodifiableMap(mapped);this.tables=tables;this.index=index;}
    private static Map<?,?> map(Object x,String... keys)throws IOException{
        require(x instanceof Map,"expected object");Map<?,?> m=(Map<?,?>)x;
        if(keys.length>0)require(m.keySet().equals(new HashSet<>(Arrays.asList(keys))),"object fields");return m;
    }
    private static List<?> list(Object x,int limit)throws IOException{require(x instanceof List && ((List<?>)x).size()<=limit,"array bound");return (List<?>)x;}
    private static String str(Object x)throws IOException{require(AiStageJson.literal(x),"literal");return (String)x;}
    private static long num(Object x,long lo,long hi)throws IOException{require(x instanceof Long && (Long)x>=lo && (Long)x<=hi,"integer bound");return (Long)x;}
    private static boolean file(String f){return f.matches("[0-9a-f]{64}\\.json");}
    static JsonHistoricalManifest decode(byte[] raw,String wrapperSha,String manifestSha,long revision,Map<String,String> trusted,Set<String> approved,String rootId)throws IOException{
        require(raw!=null && raw.length>0 && raw.length<=CAP && AiStageJson.validHash(wrapperSha) && AiStageJson.digest(raw).equals(wrapperSha),"wrapper pin");
        Map<?,?> w=map(new Decoder(raw).parse(),"schema","scope","freshness_verified","write_authorized","manifest","manifest_sha256","drive_ids");
        require("bf-grouped-historical-connector-mirror-v1".equals(w.get("schema")) && "PARTIAL_HISTORICAL_ONLY".equals(w.get("scope")) && Boolean.FALSE.equals(w.get("freshness_verified")) && Boolean.FALSE.equals(w.get("write_authorized")),"historical wrapper only");
        Map<?,?> m=map(w.get("manifest"),"schema","scope","revision","tables","index","objects","freshness_verified","write_authorized");
        require(AiStageJson.validHash(manifestSha) && manifestSha.equals(w.get("manifest_sha256")) && manifestSha.equals(AiStageJson.digest(AiStageJson.encode(m))),"manifest pin");
        require("bf-grouped-stable-historical-v3".equals(m.get("schema")) && "HISTORICAL_EXPORT_ONLY".equals(m.get("scope")) && num(m.get("revision"),1,Long.MAX_VALUE)==revision && Boolean.FALSE.equals(m.get("freshness_verified")) && Boolean.FALSE.equals(m.get("write_authorized")),"historical manifest only");
        require(trusted!=null && trusted.keySet().equals(TABLES),"trusted tables");
        Map<?,?> objects=map(m.get("objects"));require(!objects.isEmpty()&&objects.size()<=4096,"object count");
        Map<String,Integer> sizes=new HashMap<>();for(Map.Entry<?,?> e:objects.entrySet()){String f=str(e.getKey());require(file(f),"content address");sizes.put(f,(int)num(e.getValue(),1,CAP));}
        Map<?,?> tables=map(m.get("tables"));require(tables.keySet().equals(TABLES),"table set");
        Budget budget=new Budget(sizes);long cells=0;
        for(String name:TABLES){Map<?,?> t=map(tables.get(name),"header","rows","sha256","parts","order","runs");
            String sha=str(t.get("sha256"));require(AiStageJson.validHash(sha)&&sha.equals(trusted.get(name)),"trusted table digest");
            List<?> header=list(t.get("header"),128);Set<String> columns=new HashSet<>();for(Object h:header)require(!str(h).isEmpty()&&columns.add(str(h)),"header");require(columns.containsAll(requiredColumns(name)),"required header");
            long rows=num(t.get("rows"),1,500000);num(t.get("runs"),0,rows-1);cells+=rows*columns.size();require(cells<=2000000,"cell budget");
            parts(t.get("parts"),name,budget);for(Object f:list(t.get("order"),4096))budget.ref(str(f));
        }
        parts(m.get("index"),null,budget);require(budget.used.equals(sizes.keySet()),"descriptor coverage");
        Map<?,?> ids=map(w.get("drive_ids"));require(!ids.isEmpty()&&ids.size()<=4096,"mirror mapping count");
        require(approved!=null&&approved.size()<=4097&&approved.contains(rootId)&&TrackerTarget.isId(rootId),"root approval");
        Set<String> distinct=new HashSet<>();distinct.add(rootId);Map<String,JsonDriveReadTransport.Descriptor> result=new HashMap<>();
        for(Map.Entry<?,?> e:ids.entrySet()){
            String f=str(e.getKey()),id=str(e.getValue());require(sizes.containsKey(f)&&TrackerTarget.isId(id)&&approved.contains(id)&&distinct.add(id),"unapproved or duplicate file mapping");
            result.put(f,new JsonDriveReadTransport.Descriptor(id,f.substring(0,64),sizes.get(f)));
        }
        return new JsonHistoricalManifest(revision,result,tables,list(m.get("index"),4096));
    }
    private static final class Budget {
        final Map<String,Integer> sizes;final Set<String> used=new HashSet<>();long bytes;int refs;
        Budget(Map<String,Integer> sizes){this.sizes=sizes;}
        void ref(String f)throws IOException{require(sizes.containsKey(f),"missing object descriptor");bytes+=sizes.get(f);require(++refs<=8192&&bytes<=64L*1024*1024,"reference budget");used.add(f);}
    }
    private static void parts(Object value,String table,Budget budget)throws IOException{
        Map<String,TreeSet<String>> seen=new HashMap<>();
        for(Object p:list(value,4096)){
            Map<?,?> x=map(p,"group","prefix","file","entities");String g=str(x.get("group")),pre=str(x.get("prefix"));
            require(pre.matches("[0-9a-f]{0,64}")&&(table==null?g.matches("[0-9a-f]"):COPY.contains(table)?(g.equals("historical")||g.equals("unknown")||g.matches("unit-[0-9]{4,32}")):g.equals("shared")),"part routing");
            TreeSet<String> prefixes=seen.get(g);if(prefixes==null){prefixes=new TreeSet<>();seen.put(g,prefixes);}String lower=prefixes.floor(pre),higher=prefixes.ceiling(pre);require((lower==null||!pre.startsWith(lower))&&(higher==null||!higher.startsWith(pre)),"overlapping prefixes");prefixes.add(pre);
            num(x.get("entities"),1,500000);budget.ref(str(x.get("file")));
        }
    }
    /** Small bounded decoder for the canonical manifest grammar only; no dependency or lenient coercion. */
    static final class Decoder {
        final byte[] raw;final String s;int pos,nodes;
        Decoder(byte[] raw)throws IOException{this.raw=raw;s=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString();}
        char peek()throws IOException{require(pos<s.length(),"truncated JSON");return s.charAt(pos);}
        boolean take(char c){if(pos<s.length()&&s.charAt(pos)==c){pos++;return true;}return false;}
        void need(char c)throws IOException{require(take(c),"JSON syntax");}
        Object parse()throws IOException{Object v=value(0);require(pos==s.length()&&Arrays.equals(raw,AiStageJson.encode(v)),"canonical manifest JSON");return v;}
        Object value(int depth)throws IOException{
            require(depth<=16&&++nodes<=50000,"manifest parse budget");char c=peek();
            if(c=='{'){pos++;Map<String,Object> m=new TreeMap<>();if(!take('}')){do{String k=string();require(!m.containsKey(k),"duplicate key");need(':');m.put(k,value(depth+1));}while(take(','));need('}');}return m;}
            if(c=='['){pos++;List<Object> a=new ArrayList<>();if(!take(']')){do{a.add(value(depth+1));}while(take(','));need(']');}return a;}
            if(c=='"')return string();if(s.startsWith("true",pos)){pos+=4;return Boolean.TRUE;}if(s.startsWith("false",pos)){pos+=5;return Boolean.FALSE;}
            int start=pos;while(pos<s.length()&&s.charAt(pos)>='0'&&s.charAt(pos)<='9'){pos++;require(pos-start<=19,"integer length");}
            require(pos>start,"manifest token");try{return Long.valueOf(s.substring(start,pos));}catch(NumberFormatException ex){throw new IOException("integer range");}
        }
        String string()throws IOException{
            need('"');StringBuilder b=new StringBuilder();while(true){char c=peek();pos++;if(c=='"')break;require(c>=32,"string control");
                if(c=='\\'){c=peek();pos++;switch(c){case '"':case '\\':break;case 'b':c='\b';break;case 'f':c='\f';break;case 'n':c='\n';break;case 'r':c='\r';break;case 't':c='\t';break;case 'u':int v=0;for(int i=0;i<4;i++){char h=peek();pos++;int d=Character.digit(h,16);require(d>=0&&h<128,"escape");v=(v<<4)+d;}c=(char)v;break;default:throw new IOException("escape");}}
                b.append(c);require(b.length()<=40000,"string bound");}
            String v=b.toString();require(AiStageJson.literal(v),"literal encoding");return v;
        }
    }
}

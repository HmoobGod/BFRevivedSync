package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.require;

/** Exact ASCII name lookup against a separately pinned, independently verified
 * historical index. Partial mirror failure never implies absence. No live claims.
 * Result rows are grouped, not original global spreadsheet order.
 */
public final class JsonHistoricalQuery {
    public static final class Result {
        public final long revision;
        public final int copies;
        public final Map<String,List<List<String>>> rows;
        Result(long revision,int copies,Map<String,List<List<String>>> rows){this.revision=revision;this.copies=copies;this.rows=Collections.unmodifiableMap(rows);}
        public boolean freshnessVerified(){return false;}
    }
    private static final String[] COPY={"Current roster","Unit builds","Unit details","Equipment"};
    private static List<?> list(Object x)throws IOException{require(x instanceof List,"query array");return (List<?>)x;}
    private static Map<?,?> map(Object x)throws IOException{require(x instanceof Map,"query object");return (Map<?,?>)x;}
    private static String str(Object x)throws IOException{require(AiStageJson.literal(x),"query literal");return (String)x;}
    private static String keyHash(String key){return AiStageJson.digest(AiStageJson.encode(key));}
    private static Map<?,?> route(List<?> parts,String group,String hash)throws IOException {
        Map<?,?> found=null;
        for(Object p:parts){Map<?,?> part=map(p);if(group.equals(part.get("group"))&&hash.startsWith(str(part.get("prefix")))){require(found==null,"ambiguous query route");found=part;}}
        require(found!=null,"query route unavailable");return found;
    }
    private static final class Reads {
        final JsonHistoricalReadSession session;final Map<String,List<?>> cache=new HashMap<>();long bytes;int nodes;
        Reads(JsonHistoricalReadSession s){session=s;}
        List<?> read(Map<?,?> part)throws IOException {
            String f=str(part.get("file"));List<?> cached=cache.get(f);if(cached!=null){require(part.get("entities") instanceof Long&&cached.size()==(Long)part.get("entities"),"query entity count");return cached;}
            JsonDriveReadTransport.Descriptor d=session.manifest.mapped.get(f);require(d!=null,"query object unavailable in mirror");
            require(cache.size()<64&&bytes+d.bytes<=4L*1024*1024,"query budget");bytes+=d.bytes;
            JsonHistoricalManifest.Decoder decoder=new JsonHistoricalManifest.Decoder(session.readObject(f));List<?> data=list(decoder.parse());nodes+=decoder.nodes;require(nodes<=150000,"query node budget");
            require(part.get("entities") instanceof Long&&data.size()==(Long)part.get("entities"),"query entity count");cache.put(f,data);return data;
        }
    }
    private static Map<String,List<?>> entities(List<?> data,String prefix)throws IOException {
        Map<String,List<?>> result=new HashMap<>();for(Object x:data){List<?> e=list(x);require(e.size()==2,"query entity pair");String k=str(e.get(0));require(keyHash(k).startsWith(prefix),"query prefix");List<?> r=list(e.get(1));require(!r.isEmpty()&&result.put(k,r)==null,"query entity duplicate");}return result;
    }
    private static List<String> row(Object x,List<?> header)throws IOException {
        List<?> r=list(x);require(r.size()==header.size(),"query row width");List<String> result=new ArrayList<>();for(Object v:r)result.add(str(v));return Collections.unmodifiableList(result);
    }
    static Result find(JsonHistoricalReadSession s,String name)throws IOException {
        require(name!=null&&name.length()>0&&name.length()<=256&&name.matches("[\\x20-\\x7E]+"),"Exact ASCII name required");String normalized=name.toLowerCase(Locale.ROOT);String hash=keyHash(normalized);Reads reads=new Reads(s);
        Map<?,?> idx=route(s.manifest.index,hash.substring(0,1),hash);Map<String,List<?>> index=entities(reads.read(idx),str(idx.get("prefix")));
        List<?> links=index.get(normalized);require(links!=null&&!links.isEmpty()&&links.size()<=5000,"Name unavailable; absence not established");
        Map<String,String> copies=new TreeMap<>();for(Object x:links){List<?> link=list(x);require(link.size()==2,"index link");String id=str(link.get(0)),g=str(link.get(1));require(id.matches("[1-9][0-9]{0,31}")&&(g.equals("unknown")||g.matches("unit-[0-9]{4,32}"))&&copies.put(id,g)==null,"index copy link");}
        Map<String,List<List<String>>> result=new LinkedHashMap<>();
        for(String table:COPY){Map<?,?> t=map(s.manifest.tables.get(table));List<?> header=list(t.get("header"));List<?> parts=list(t.get("parts"));int copy=header.indexOf("copy_id"),nameCol=header.indexOf("name"),unit=header.indexOf("unit_id");List<List<String>> found=new ArrayList<>();
            Map<String,Map<String,List<?>>> decoded=new HashMap<>();
            for(Map.Entry<String,String> c:copies.entrySet()) {String id=c.getKey();Map<?,?> p=route(parts,c.getValue(),keyHash(id));String file=str(p.get("file"));Map<String,List<?>> e=decoded.get(file);if(e==null){e=entities(reads.read(p),str(p.get("prefix")));decoded.put(file,e);}List<?> rows=e.get(id);
                require(rows!=null,"indexed copy missing in routed table");if(table.equals("Current roster")||table.equals("Unit builds"))require(rows.size()==1,"copy multiplicity");Set<String> keys=new HashSet<>();
                for(Object x:rows){List<String> r=row(x,header);require(id.equals(r.get(copy)),"copy row identity");if(table.equals("Current roster")){require(nameCol>=0&&unit>=0&&r.get(nameCol).matches("[\\x20-\\x7E]+")&&r.get(nameCol).toLowerCase(Locale.ROOT).equals(normalized),"index/roster name mismatch");String u=r.get(unit);String g=u.matches("[0-9]{1,32}")?"unit-"+String.format(Locale.ROOT,"%04d",new java.math.BigInteger(u).divide(java.math.BigInteger.valueOf(1000))):"unknown";require(g.equals(c.getValue()),"index/roster group mismatch");}int key=table.equals("Equipment")?header.indexOf("slot"):table.equals("Unit details")?header.indexOf("field"):-1;if(key>=0)require(keys.add(r.get(key)),"duplicate copy field");found.add(r);}
            }
            result.put(table,Collections.unmodifiableList(found));
        }
        Map<?,?> t=map(s.manifest.tables.get("Squads"));List<?> header=list(t.get("header"));int copy=header.indexOf("copy_id");List<List<String>> squads=new ArrayList<>();Set<String> positions=new HashSet<>();for(Object p:list(t.get("parts"))){Map<?,?> part=map(p);for(Map.Entry<String,List<?>> e:entities(reads.read(part),str(part.get("prefix"))).entrySet())for(Object x:e.getValue()){List<String> r=row(x,header);require(e.getKey().equals(r.get(header.indexOf("deck_type"))),"squad group identity");String key=r.get(header.indexOf("deck_type"))+"/"+r.get(header.indexOf("number"))+"/"+r.get(header.indexOf("position"));require(positions.add(key),"duplicate squad position");if(copies.containsKey(r.get(copy)))squads.add(r);}}
        result.put("Squads",Collections.unmodifiableList(squads));return new Result(s.historicalRevision(),copies.size(),result);
    }
}

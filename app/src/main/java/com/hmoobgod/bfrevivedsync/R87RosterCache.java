package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;

/** Last independently confirmed capture, never a source for upload or live login. */
final class R87RosterCache {
    static final int LIMIT=2*1024*1024;
    private static final int MAGIC=0x42465237;
    final String tracker,scope,hash;
    final long at;
    final List<R73BulkData.Record> units;
    private R87RosterCache(String tracker,String scope,long at,String hash,List<R73BulkData.Record> units)throws IOException{
        if(tracker==null||!tracker.matches("[A-Za-z0-9_-]{15,200}"))throw new IOException("roster tracker");
        List<String> ids=new ArrayList<>();for(R73BulkData.Record r:units){if(!"UNITS".equals(r.category)||r.fields.size()>4)throw new IOException("roster unit");ids.add(r.id);}
        R86Membership m=new R86Membership(scope,at,ids);
        if(!m.hash.equals(hash))throw new IOException("roster membership");
        this.tracker=tracker;this.scope=scope;this.at=at;this.hash=hash;this.units=Collections.unmodifiableList(new ArrayList<>(units));
    }
    static R87RosterCache from(String tracker,ProvisionalUnitSnapshot snapshot)throws IOException{
        R86Membership m=R86Membership.from(snapshot);
        Map<String,Map<String,String>> fields=new TreeMap<>();
        for(List<String> r:snapshot.rows())if("UNITS".equals(r.get(2))&&"PROVISIONAL_FIELD".equals(r.get(11))&&allowed(r.get(7)))
            fields.computeIfAbsent(r.get(5).substring(5),k->new TreeMap<>()).put(r.get(7),r.get(8));
        List<R73BulkData.Record> units=new ArrayList<>();
        for(String id:m.copies)units.add(new R73BulkData.Record("UNITS",id,fields.get(id)));
        return new R87RosterCache(tracker,m.scope,m.at,m.hash,units);
    }
    private static boolean allowed(String k){return Arrays.asList("unit_id","name","level","omni_boost").contains(k);}
    String marker(){return tracker+":"+scope+":"+at+":"+hash;}
    boolean approved(String target,String marker){return tracker.equals(target)&&marker().equals(marker);}
    List<String> rows(){
        List<String> rows=new ArrayList<>();
        for(R73BulkData.Record r:units){Map<String,String> f=r.fields;rows.add(f.getOrDefault("name","Unknown name")+" | unit "+f.get("unit_id")+" | copy "+r.id+" | Lv "+f.getOrDefault("level","?")+" | Omni "+(f.containsKey("omni_boost")?"+"+f.get("omni_boost"):"unknown"));}
        return rows;
    }
    byte[] encode()throws IOException{
        ByteArrayOutputStream buf=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(buf);
        out.writeInt(MAGIC);out.writeUTF(tracker);out.writeUTF(scope);out.writeLong(at);out.writeUTF(hash);out.writeInt(units.size());
        for(R73BulkData.Record r:units){out.writeUTF(r.id);out.writeInt(r.fields.size());for(Map.Entry<String,String> e:r.fields.entrySet()){out.writeUTF(e.getKey());out.writeUTF(e.getValue());}if(buf.size()>LIMIT-32)throw new IOException("roster size");}
        out.flush();out.write(EvidenceStore.hash(buf.toByteArray()));out.flush();return buf.toByteArray();
    }
    static R87RosterCache decode(byte[] bytes)throws IOException{
        if(bytes==null||bytes.length<36||bytes.length>LIMIT)throw new IOException("roster size");
        byte[] body=Arrays.copyOf(bytes,bytes.length-32);
        if(!MessageDigest.isEqual(EvidenceStore.hash(body),Arrays.copyOfRange(bytes,bytes.length-32,bytes.length)))throw new IOException("roster checksum");
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(body));
        if(in.readInt()!=MAGIC)throw new IOException("roster schema");
        String tracker=in.readUTF(),scope=in.readUTF();long at=in.readLong();String hash=in.readUTF();
        int n=in.readInt();if(n<1||n>R86Membership.MAX)throw new IOException("roster count");
        List<R73BulkData.Record> units=new ArrayList<>();
        for(int i=0;i<n;i++){String id=in.readUTF();int count=in.readInt();if(count<1||count>4)throw new IOException("roster field count");Map<String,String> f=new TreeMap<>();
            for(int j=0;j<count;j++){String key=in.readUTF(),value=in.readUTF();if(!allowed(key)||f.put(key,value)!=null)throw new IOException("roster field");}
            units.add(new R73BulkData.Record("UNITS",id,f));}
        if(in.available()!=0)throw new IOException("roster trailing data");
        return new R87RosterCache(tracker,scope,at,hash,units);
    }
}

package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.util.*;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.regex.Pattern;

/** Private installation-local coverage and fingerprints. No session credentials. */
final class SyncReceipt {
    final Map<String,String> coverage=new TreeMap<>(), hashes=new TreeMap<>();
    // Keep evidence separate from literal field names and tracker hashes.
    final Set<String> unequipped=new HashSet<>();
    boolean covers(String key,String field){
        return coverage.get(key).contains(","+field+",")||
            ("spheres".equals(field)&&unequipped.contains(key));
    }
    boolean boxVerified;
    // Only populated during capture. Missing quantities cannot prove membership.
    static final class Box {
        private int used=-1, occupied;
        private boolean valid=true;
        private final Set<String> ids=new HashSet<>();
        void observe(String key,Map<String,String> f){
            try{
                if("ACCOUNT:bulk-current".equals(key)){
                    used=Integer.parseInt(f.get("item_box_used"));
                    if(used<1||used>Integer.parseInt(f.get("item_box_capacity")))valid=false;
                }else if(key.startsWith("ITEMS:")||key.startsWith("SPHERES:")){
                    long stock=Integer.parseInt(f.get("stock")), worn=Integer.parseInt(f.get("worn"));
                    long owned=Integer.parseInt(f.get("owned"));
                    if(stock<0||worn<0||owned<=0||stock+worn!=owned||
                       !ids.add(key.substring(key.indexOf(':')+1)))valid=false;
                    if(stock>0)occupied++;
                }
            }catch(NumberFormatException incomplete){valid=false;}
        }
        boolean verified(){return valid&&occupied==used;}
    }
    String scope,id,sha;
    long at,bytes;

    static SyncReceipt capture(ProvisionalUnitSnapshot snapshot)throws IOException{
        if(!snapshot.completeBulk()||!R74BulkDelta.eligible(snapshot))throw new IOException("scope");
        SyncReceipt r=new SyncReceipt();
        r.scope=snapshot.rows().get(0).get(1);
        r.at=Long.parseLong(snapshot.rows().get(0).get(3));
        String key=null;
        Map<String,String> fields=new TreeMap<>();
        Set<String> categories=new HashSet<>();
        Set<String> units=new HashSet<>(), slots=new HashSet<>();
        Box box=new Box();
        boolean count=false;
        for(List<String> row:snapshot.rows()){
            String category=row.get(2),record=row.get(5),field=row.get(7),value=row.get(8);
            if("PROVISIONAL_RECORD".equals(row.get(11))){
                if(key!=null){box.observe(key,fields);r.add(key,fields);}
                fields.clear();
                key=category+":"+record;
                categories.add(category);
                if(category.equals("UNITS"))units.add(record);
            }else if("PROVISIONAL_FIELD".equals(row.get(11))){
                fields.put(field,value);
                if(category.equals("UNITS")&&field.equals("dbb_partner_copy_id"))slots.add("bulk-"+value);
                if(category.equals("SQUADS")&&field.endsWith("_copy_id"))slots.add("bulk-"+value);
                if(category.equals("ACCOUNT")&&field.equals("unit_box_used"))
                    count=Integer.toString(snapshot.details).equals(value);
            }
        }
        if(key!=null){box.observe(key,fields);r.add(key,fields);}
        if(!count||units.size()!=snapshot.details||!units.containsAll(slots)||
           !categories.containsAll(Arrays.asList("UNITS","ITEMS","SPHERES","ACCOUNT","SQUADS")))
            throw new IOException("incomplete");
        r.boxVerified=box.verified();
        return r;
    }
    private void add(String key,Map<String,String> fields)throws IOException{
        if(fields.isEmpty()||coverage.containsKey(key))throw new IOException("invalid record");
        String partner=fields.get("dbb_partner_copy_id");
        if(partner!=null&&(!"true".equals(fields.get("dbb_unlocked"))||key.equals("UNITS:bulk-"+partner)))
            throw new IOException("partner conflict");
        String skills=fields.get("sp_skill_ids");
        if(skills!=null&&!String.valueOf(skills.split(",",-1).length).equals(fields.get("sp_selected_count")))
            throw new IOException("SP count conflict");
        if(key.startsWith("UNITS:")){
            String slots=fields.get("sphere_by_slot"),count=fields.get("sphere_slots");
            if(slots!=null&&slots.matches("empty(,empty){0,7}")){
                if(fields.containsKey("spheres"))throw new IOException("sphere conflict");
                if(Integer.toString(slots.split(",").length).equals(count))unequipped.add(key);
            }
        }
        StringBuilder keys=new StringBuilder(",");
        for(String name:fields.keySet())keys.append(name).append(',');
        coverage.put(key,keys.toString());
        hashes.put(key,AiStageJson.digest(AiStageJson.encode(fields)));
    }
    int changes(SyncReceipt prior)throws IOException{
        if(!scope.equals(prior.scope)||at<=prior.at)throw new IOException("scope or freshness");
        for(Map.Entry<String,String> e:prior.coverage.entrySet()){
            String now=coverage.get(e.getKey());
            if(now==null)throw new IOException("missing record");
            for(String field:e.getValue().split(",")){
                if(!field.isEmpty()&&!covers(e.getKey(),field))throw new IOException("missing field");
            }
        }
        int changes=0;
        for(String k:hashes.keySet())if(!hashes.get(k).equals(prior.hashes.get(k)))changes++;
        return changes;
    }
    String breakdown(SyncReceipt prior,int changed){
        int added=0;
        for(String k:hashes.keySet())if(!prior.hashes.containsKey(k))added++;
        return added+" new, "+(changed-added)+" updated";
    }
    String changedCategories(SyncReceipt prior){
        Map<String,Integer> totals=new TreeMap<>();
        for(Map.Entry<String,String> entry:hashes.entrySet()){
            String key=entry.getKey();
            if(entry.getValue().equals(prior.hashes.get(key)))continue;
            String category=key.substring(0,key.indexOf(':'));
            totals.put(category,totals.getOrDefault(category,0)+1);
        }
        StringBuilder out=new StringBuilder();
        for(Map.Entry<String,Integer> e:totals.entrySet()){
            if(out.length()>0)out.append(", ");
            out.append(e.getKey().toLowerCase(Locale.ROOT)).append(' ').append(e.getValue());
        }
        return out.toString();
    }

    // Legacy R266 starts with the scope. Versioned files require a complete trailer.
    private static final String FORMAT="BF-SYNC-4", PREVIOUS="BF-SYNC-2";
    private static final Pattern KEY=Pattern.compile(
        "(?:UNITS|ITEMS|SPHERES):bulk-[1-9][0-9]{0,31}|SQUADS:bulk-[0-9]{1,16}-[0-9]{1,16}|ACCOUNT:bulk-current");
    private static final Pattern FIELD=Pattern.compile("[a-z][a-z0-9_]{0,63}");
    private static final Pattern HASH=Pattern.compile("[0-9a-f]{64}");

    private void validate()throws IOException{
        if(scope==null||!R74BulkDelta.validScope(scope)||at<=0||bytes<=0||bytes>AiExport.MAX_BYTES||
           id==null||!id.matches("[A-Za-z0-9_-]{1,200}")||!AiStageJson.validHash(sha)||
           hashes.size()<5||hashes.size()>7601||!hashes.keySet().equals(coverage.keySet()))
            throw new IOException("receipt metadata");
        Set<String> categories=new HashSet<>();
        for(Map.Entry<String,String> e:coverage.entrySet()){
            String k=e.getKey(),v=e.getValue(),hash=hashes.get(k);
            if(!KEY.matcher(k).matches()||hash==null||!HASH.matcher(hash).matches()||
               v==null||v.length()>3251||!v.startsWith(",")||!v.endsWith(","))
                throw new IOException("receipt record");
            String category=k.substring(0,k.indexOf(':'));
            categories.add(category);
            String[] fields=v.split(",");
            if(fields.length<2||fields.length>51||v.endsWith(",,"))throw new IOException("receipt coverage");
            for(int i=1;i<fields.length;i++)
                if(!FIELD.matcher(fields[i]).matches()||fields[i-1].compareTo(fields[i])>=0)
                    throw new IOException("receipt coverage");
            if(category.equals("UNITS")&&!v.contains(",unit_id,")||
               category.equals("ACCOUNT")&&!v.contains(",unit_box_used,")||
               category.equals("SQUADS")&&(!v.contains(",deck_type,")||!v.contains(",number,"))||
               (category.equals("ITEMS")||category.equals("SPHERES"))&&
                  !(v.contains(",stock,")||v.contains(",owned,")||v.contains(",worn,")))
                throw new IOException("receipt coverage");
        }
        for(String key:unequipped){
            String fields=coverage.get(key);
            if(!key.startsWith("UNITS:")||fields==null||!fields.contains(",sphere_by_slot,")||
               !fields.contains(",sphere_slots,")||fields.contains(",spheres,"))throw new IOException("sphere evidence");
        }
        if(categories.size()!=5)throw new IOException("receipt categories");
    }
    void checkStaged(int copies,R210VerifiedExport file)throws IOException{
        int units=0;
        for(String key:hashes.keySet())if(key.startsWith("UNITS:"))units++;
        if(!"staged".equals(id)||copies!=units||bytes!=file.bytes||!file.sha256.equals(sha))
            throw new IOException("staged mismatch");
    }
    static SyncReceipt read(File path)throws IOException{
        if(!path.exists())return null;
        SyncReceipt r=new SyncReceipt();
        if(path.length()>32L*1024*1024)throw new IOException("receipt size");
        try(DigestInputStream stream=new DigestInputStream(new BufferedInputStream(new FileInputStream(path)),AiStageJson.sha256());
            DataInputStream in=new DataInputStream(stream)){
            String first=in.readUTF();
            boolean extended=FORMAT.equals(first)||"BF-SYNC-3".equals(first),sealed=extended||PREVIOUS.equals(first);
            r.scope=sealed?in.readUTF():first;r.at=in.readLong();r.id=in.readUTF();r.sha=in.readUTF();r.bytes=in.readLong();
            int n=in.readInt();
            if(n<5||n>7601||!r.id.matches("[A-Za-z0-9_-]{1,200}")||!AiStageJson.validHash(r.sha))throw new IOException();
            for(int i=0;i<n;i++){
                String key=in.readUTF();
                r.coverage.put(key,in.readUTF());r.hashes.put(key,in.readUTF());
            }
            if(extended){
                int size=in.readInt();
                if(size<0||size>n)throw new IOException("sphere evidence");
                for(int i=0;i<size;i++)if(!r.unequipped.add(in.readUTF()))throw new IOException("sphere evidence");
            }
            if(FORMAT.equals(first))r.boxVerified=in.readBoolean();
            if(sealed){
                stream.on(false);
                byte[] stored=new byte[32];
                in.readFully(stored);
                if(!MessageDigest.isEqual(stored,stream.getMessageDigest().digest()))
                    throw new IOException("receipt checksum");
            }
            if(r.hashes.size()!=n||in.read()!=-1)throw new IOException();
        }
        r.validate();
        return r;
    }
    void save(File path)throws IOException{
        validate();
        File tmp=File.createTempFile("sync",".tmp",path.getParentFile());
        try{
            try(FileOutputStream raw=new FileOutputStream(tmp);
                DigestOutputStream stream=new DigestOutputStream(new BufferedOutputStream(raw),AiStageJson.sha256());
                DataOutputStream out=new DataOutputStream(stream)){
                out.writeUTF(FORMAT);
                out.writeUTF(scope);out.writeLong(at);out.writeUTF(id);out.writeUTF(sha);out.writeLong(bytes);
                out.writeInt(hashes.size());
                for(String k:hashes.keySet()){
                    out.writeUTF(k);out.writeUTF(coverage.get(k));out.writeUTF(hashes.get(k));
                }
                out.writeInt(unequipped.size());
                for(String key:new TreeSet<>(unequipped))out.writeUTF(key);
                out.writeBoolean(boxVerified);
                stream.on(false);
                out.write(stream.getMessageDigest().digest());
                out.flush();raw.getFD().sync();
            }
            if(!tmp.renameTo(path))throw new IOException("receipt");
        }finally{tmp.delete();}
    }
}

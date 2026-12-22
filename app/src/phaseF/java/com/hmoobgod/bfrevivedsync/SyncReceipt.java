package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.util.*;

/** Private installation-local coverage and fingerprints. No session credentials. */
final class SyncReceipt {
    final Map<String,String> coverage=new TreeMap<>(), hashes=new TreeMap<>();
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
        boolean count=false;
        for(List<String> row:snapshot.rows()){
            String category=row.get(2),record=row.get(5),field=row.get(7),value=row.get(8);
            if("PROVISIONAL_RECORD".equals(row.get(11))){
                if(key!=null)r.add(key,fields);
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
        if(key!=null)r.add(key,fields);
        if(!count||units.size()!=snapshot.details||!units.containsAll(slots)||
           !categories.containsAll(Arrays.asList("UNITS","ITEMS","SPHERES","ACCOUNT","SQUADS")))
            throw new IOException("incomplete");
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
                if(!field.isEmpty()&&!now.contains(","+field+","))throw new IOException("missing field");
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
    static SyncReceipt read(File path)throws IOException{
        if(!path.exists())return null;
        SyncReceipt r=new SyncReceipt();
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(path)))){
            r.scope=in.readUTF();r.at=in.readLong();r.id=in.readUTF();r.sha=in.readUTF();r.bytes=in.readLong();
            int n=in.readInt();
            if(n<5||n>7601||!r.id.matches("[A-Za-z0-9_-]{1,200}")||!AiStageJson.validHash(r.sha))throw new IOException();
            for(int i=0;i<n;i++){
                String key=in.readUTF();
                r.coverage.put(key,in.readUTF());r.hashes.put(key,in.readUTF());
            }
            if(r.hashes.size()!=n||in.read()!=-1)throw new IOException();
        }
        return r;
    }
    void save(File path)throws IOException{
        File tmp=File.createTempFile("sync",".tmp",path.getParentFile());
        try{
            try(FileOutputStream raw=new FileOutputStream(tmp);
                DataOutputStream out=new DataOutputStream(new BufferedOutputStream(raw))){
                out.writeUTF(scope);out.writeLong(at);out.writeUTF(id);out.writeUTF(sha);out.writeLong(bytes);
                out.writeInt(hashes.size());
                for(String k:hashes.keySet()){
                    out.writeUTF(k);out.writeUTF(coverage.get(k));out.writeUTF(hashes.get(k));
                }
                out.flush();raw.getFD().sync();
            }
            if(!tmp.renameTo(path))throw new IOException("receipt");
        }finally{tmp.delete();}
    }
}

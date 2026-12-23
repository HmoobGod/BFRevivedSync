package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.util.*;

/** Local observations only. Never authorizes deletion or supplies a publication baseline. */
final class InventoryReview {
    final int absent, repeated, returned, otherMissing, lostFields, added, updated;
    private final SyncReceipt current;
    private final String binding;
    private final SyncReceipt earlier;

    static File path(File baseline){
        return new File(baseline.getParentFile(),baseline.getName()+".review");
    }

    InventoryReview(SyncReceipt base,SyncReceipt now,SyncReceipt prior)throws IOException{
        if(!base.scope.equals(now.scope)||now.at<=base.at)throw new IOException("scope or freshness");
        binding="review_"+base.sha;
        current=now;
        if(prior!=null&&(!binding.equals(prior.id)||!base.scope.equals(prior.scope)||prior.at<=base.at))
            prior=null;
        if(prior!=null&&now.at<=prior.at)throw new IOException("stale review");
        earlier=prior;
        int missing=0,again=0,back=0,other=0,fields=0,newRows=0,changed=0;
        for(Map.Entry<String,String> e:base.coverage.entrySet()){
            String key=e.getKey(),seen=now.coverage.get(key);
            boolean unit=key.startsWith("UNITS:");
            boolean wasAbsent=unit&&prior!=null&&!prior.coverage.containsKey(key);
            if(seen==null){
                if(unit){missing++;if(wasAbsent)again++;}
                else other++;
                continue;
            }
            if(wasAbsent)back++;
            for(String field:e.getValue().split(","))
                if(!field.isEmpty()&&!now.covers(key,field))fields++;
            if(!base.hashes.get(key).equals(now.hashes.get(key)))changed++;
        }
        for(String key:now.hashes.keySet())if(!base.hashes.containsKey(key))newRows++;
        absent=missing;repeated=again;returned=back;otherMissing=other;
        lostFields=fields;added=newRows;updated=changed;
    }

    boolean incomplete(){return absent+otherMissing+lostFields>0;}

    // Scope, chronology and published digest were checked by the constructor.
    // Require identical membership and coverage from two distinct observations.
    boolean ready(SyncReceipt base,String nextSha){
        if(earlier==null||absent==0||absent!=repeated||otherMissing!=0||lostFields!=0||
           earlier.sha.equals(nextSha)||base.sha.equals(nextSha)||base.sha.equals(earlier.sha)||
           !earlier.unequipped.equals(current.unequipped)||!earlier.coverage.equals(current.coverage))return false;
        // A repeat of the same observation time is rejected by the constructor.
        // An unchanged unit count may still represent a swap.
        return true;
    }

    String summary(){
        return "Absent copies "+absent+" ("+repeated+" repeated), returned IDs "+returned+
            " • other records missing "+otherMissing+", fields missing "+lostFields+
            " • "+added+" new, "+updated+" changed";
    }

    // Call only after successful history readback or a verified unchanged return.
    void remember(File target,R210VerifiedExport file)throws IOException{
        SyncReceipt marker=new SyncReceipt();
        marker.scope=current.scope;marker.at=current.at;marker.id=binding;
        marker.sha=file.sha256;marker.bytes=file.bytes;
        marker.unequipped.addAll(current.unequipped);
        marker.coverage.putAll(current.coverage);marker.hashes.putAll(current.hashes);
        marker.save(target);
    }
}

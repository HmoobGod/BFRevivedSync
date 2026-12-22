package com.hmoobgod.bfrevivedsync;

import java.io.*;

final class DrivePublication {
    static synchronized String sync(File receipt,R210VerifiedExport file,String token,
                                    ProvisionalUnitSnapshot snapshot)throws Exception{
        return deliver(receipt,file,token,snapshot,null,snapshot==null?0:snapshot.details);
    }
    static synchronized String deliver(File receipt,R210VerifiedExport file,String token,
        ProvisionalUnitSnapshot snapshot,SyncReceipt captured,int copies)throws Exception{
        DriveSnapshot.begin();
        String parent;
        try{parent=DriveSnapshot.destination(token);}
        catch(IOException e){
            if(!DriveSnapshot.canFallback(e))throw e;
            return "Verified My Drive snapshot • folder lookup "+DriveSnapshot.reason(e)+" • "+
                DriveSnapshot.create(file,token);
        }
        if(parent==null)return (DriveSnapshot.metadata.get()==null?"Project folder unavailable.":DriveSnapshot.metadata.get().note())+
            " Verified My Drive snapshot only • "+
            DriveSnapshot.create(file,token);
        String history;
        try{history=DriveSnapshot.history(token,parent);}
        catch(IOException e){
            if(!DriveSnapshot.canFallback(e))throw e;
            history=null;
        }
        if(history==null&&DriveSnapshot.metadata.get()!=null)
            return DriveSnapshot.metadata.get().note()+" Verified Account Data snapshot only • "+DriveSnapshot.create(file,token,parent);
        String archive=history==null?parent:history;
        SyncReceipt now,old;
        int changes;
        try{
            if(snapshot==null&&captured==null)throw new IOException("incomplete capture");
            now=captured==null?SyncReceipt.capture(snapshot):captured;
            if(captured!=null)now.checkStaged(copies,file);
            old=SyncReceipt.read(receipt);
            changes=old==null?now.hashes.size():now.changes(old);
        }catch(IOException incomplete){
            String reason=incomplete.getMessage();
            if(!java.util.Arrays.asList("missing field","missing record","scope or freshness","partner conflict","SP count conflict","receipt checksum","staged mismatch").contains(reason))
                reason="coverage or baseline";
            return "Review "+reason+". Latest preserved. Verified snapshot • "+
                DriveSnapshot.create(file,token,archive);
        }
        String prior=old==null?"":old.id;
        String tag=null;
        boolean eligible=false;
        try{
            eligible=prior.equals(DriveSnapshot.current(token,parent));
            if(eligible&&old!=null)tag=DriveSnapshot.verifyCurrent(token,prior,old.bytes,old.sha);
        }catch(IOException unavailable){eligible=false;}
        if(eligible&&changes==0)return "Verified unchanged • "+copies+" copies • no upload";
        String name=DriveSnapshot.create(file,token,archive);
        if(name.startsWith("My Drive fallback"))return "Verified "+name+" • latest skipped";
        String saved="Verified "+(history==null?"Account Data":"Historical Snapshots")+" • "+name;
        if(!eligible)return saved+" • latest conflict, update skipped";
        try{
            boolean v2=old!=null&&!DriveSnapshot.strong(tag);
            if(v2)tag=DriveSnapshot.stableRevision(token,prior,old.bytes,old.sha);
            now.id=DriveSnapshot.publishLatest(file,token,parent,prior,tag,v2);
            now.sha=file.sha256;now.bytes=file.bytes;
            try{now.save(receipt);}catch(IOException local){return saved+" • latest verified, local receipt failed";}
            return "Verified latest-account.json • "+copies+" copies • "+
                (old==null?"initial publication":changes+" changed records ("+now.breakdown(old,changes)+") • "+now.changedCategories(old))+" • "+saved;
        }catch(Exception failed){return saved+" • latest update unverified • "+DriveSnapshot.latestReason(failed);}
    }
}

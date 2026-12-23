package com.hmoobgod.bfrevivedsync;

import android.content.Context;
import androidx.work.*;
import com.google.android.gms.auth.api.identity.*;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Tasks;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** A unique private spool. No OAuth material is serialized. */
public final class UploadWorker extends Worker {
    static final String FILE="https://www.googleapis.com/auth/drive.file";
    private static final Map<String,String> tokens=new ConcurrentHashMap<>();
    static AuthorizationRequest request(){
        return AuthorizationRequest.builder().setRequestedScopes(Collections.singletonList(new Scope(FILE)))
            .setOptOutIncludingGrantedScopes(true).build();
    }
    static boolean granted(AuthorizationResult r){
        return !r.hasResolution()&&r.getAccessToken()!=null&&!r.getAccessToken().isEmpty()
            &&r.getGrantedScopes()!=null&&r.getGrantedScopes().size()==1&&r.getGrantedScopes().contains(FILE);
    }
    static File part(Context c,String id,String suffix){
        return new File(c.getNoBackupFilesDir(),"upload-"+UUID.fromString(id)+suffix);
    }
    static void remove(Context c,String id){
        tokens.remove(id);
        for(String s:new String[]{".json",".index",".sent",".guide"})part(c,id,s).delete();
    }
    public UploadWorker(Context c,WorkerParameters p){super(c,p);}

    static void queue(Context c,String id,R210VerifiedExport file,ProvisionalUnitSnapshot snapshot,String token){
        try{
            if(!SyncService.owns(c,id))return;
            SyncService.update(c,id,"Securing private snapshot",40);
            File target=part(c,id,".json");
            try(InputStream in=new FileInputStream(file.file);FileOutputStream out=new FileOutputStream(target)){
                R163ArchiveExport.verify(in,file.bytes,file.sha256,out);out.getFD().sync();
            }
            SyncReceipt index=null;
            try{index=SyncReceipt.capture(snapshot);}catch(IOException incomplete){/* history only */}
            if(index!=null){
                index.id="staged";index.sha=file.sha256;index.bytes=file.bytes;
                index.save(part(c,id,".index"));
            }
            if(index!=null)try{
                byte[] view=AccountGuide.collect(snapshot.rows()).put("sourceCoverage",snapshot.sourceCoverage).put("staged",file.sha256).toString().getBytes("UTF-8");
                HybridSheet.check(view.length<=4194304);
                try(FileOutputStream out=new FileOutputStream(part(c,id,".guide"))){out.write(view);out.getFD().sync();}
            }catch(Exception ignored){part(c,id,".guide").delete();}
            String owner="";
            try{owner=DriveSnapshot.account(token);}catch(IOException unavailable){/* in-memory authorization only */}
            Data data=new Data.Builder().putBoolean("reviewBuild",snapshot.sourceCoverage!=null&&snapshot.sourceCoverage.startsWith("Squad review")).putBoolean("partialSquad",snapshot.sourceCoverage!=null&&snapshot.sourceCoverage.startsWith("Squad details incomplete")).putString("owner",owner).putString("sha",file.sha256)
                .putLong("bytes",file.bytes).putInt("copies",snapshot.details).putLong("created",System.currentTimeMillis()).build();
            OneTimeWorkRequest task=new OneTimeWorkRequest.Builder(UploadWorker.class)
                .setId(UUID.fromString(id)).setInputData(data)
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build();
            if(!SyncService.owns(c,id)){remove(c,id);return;}
            tokens.put(id,token);
            SyncService.update(c,id,"Waiting for network and Drive upload",45);
            WorkManager.getInstance(c).enqueue(task).getResult().get(30,TimeUnit.SECONDS);
            if(SyncService.owns(c,id))SyncService.state(c).edit().putBoolean("queued",true).commit();
        }catch(Exception failed){
            SyncService.finish(c,id,"Could not queue the export. Check storage and retry.");
            remove(c,id);
        }finally{file.discard();}
    }
    @Override public Result doWork(){
        Context c=getApplicationContext();String id=getId().toString();
        Data d=getInputData();File sent=part(c,id,".sent");
        boolean keep=false;
        try{
            if(!SyncService.owns(c,id))return Result.failure();
            if(sent.exists()){
                SyncService.finish(c,id,"Transfer interrupted. Check Drive before retrying.");
                return Result.failure();
            }
            if(getRunAttemptCount()>=5||System.currentTimeMillis()-d.getLong("created",0)>86400000L)
                throw new IOException("expired");
            SyncService.update(c,id,"Verifying saved capture",48);
            String token=tokens.get(id);
            if(token==null){
                String owner=d.getString("owner");
                AuthorizationResult auth=Tasks.await(Identity.getAuthorizationClient(c).authorize(request()),25,TimeUnit.SECONDS);
                if(owner==null||owner.isEmpty()||!granted(auth)||!owner.equals(DriveSnapshot.account(auth.getAccessToken()))){
                    SyncService.finish(c,id,"Open the app to reconnect the original Drive account.");
                    return Result.failure();
                }
                token=auth.getAccessToken();
            }
            R210VerifiedExport file=R210VerifiedExport.reopen(part(c,id,".json"),d.getLong("bytes",0),d.getString("sha"));
            SyncReceipt index=SyncReceipt.read(part(c,id,".index"));
            if(index!=null&&(!index.sha.equals(file.sha256)||index.bytes!=file.bytes))throw new IOException();
            DriveSnapshot.progress.set((label,pct,writing)->{
                if(isStopped()||!SyncService.owns(c,id))throw new InterruptedIOException();
                if(writing&&!sent.exists()&&!sent.createNewFile())throw new IOException();
                SyncService.update(c,id,label,pct);
            });
            DriveSnapshot.metadata.set(new DriveFolders(c));
            String result=DrivePublication.deliver(new File(c.getNoBackupFilesDir(),"sync-v1"),
                file,token,null,index,d.getInt("copies",0));
            if(result.startsWith("Verified latest-account.json")||result.startsWith("Verified unchanged")){
                try{GuideView.promote(c,part(c,id,".guide"),SyncReceipt.read(new File(c.getNoBackupFilesDir(),"sync-v1")),index);}
                catch(Exception e){result+=" • Guide pending";}
            }
            if(HybridSheet.ENABLED&&HybridSheet.linked(c)&&(result.startsWith("Verified latest-account.json")||result.startsWith("Verified unchanged"))){
                try{result=HybridSheet.publish(c,token,file,index,SyncReceipt.read(new File(c.getNoBackupFilesDir(),"sync-v1")))+" • "+result;}
                catch(Exception pending){result="Tracker pending • "+HybridSheet.error(pending)+" • "+result;}
            }
            if(index!=null){
                String timing="Captured "+new java.text.SimpleDateFormat("HH:mm:ss",Locale.US).format(new Date(index.at))
                    +" • Source time unknown";
                if(result.contains("Verified latest-account.json")||result.contains("Verified unchanged"))
                    timing+=" • Drive checked "+new java.text.SimpleDateFormat("HH:mm:ss",Locale.US).format(new Date());
                result+=" • "+timing+(d.getBoolean("partialSquad",false)?" • Squad details incomplete":d.getBoolean("reviewBuild",false)?" • Squad review: level 150 with zero SP and empty spheres":"");
            }
            SyncService.finish(c,id,result);
            return Result.success();
        }catch(Exception e){
            if(SyncService.owns(c,id)&&DriveSnapshot.retryAllowed(sent.exists(),getRunAttemptCount(),isStopped()?new java.net.SocketException():e)){
                keep=true;
                SyncService.update(c,id,"Network interrupted. Waiting to retry",45);
                return Result.retry();
            }
            SyncService.finish(c,id,DriveSnapshot.failure(e));
            return Result.failure();
        }finally{
            DriveSnapshot.clear();
            if(!keep&&!isStopped()||!SyncService.owns(c,id))remove(c,id);
        }
    }
}

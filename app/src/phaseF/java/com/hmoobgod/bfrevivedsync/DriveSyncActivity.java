package com.hmoobgod.bfrevivedsync;

import android.content.*;
import android.os.*;
import android.content.pm.PackageManager;
import androidx.core.content.ContextCompat;
import com.google.android.gms.auth.api.identity.*;
import java.util.UUID;

public final class DriveSyncActivity extends CaptureOnlyActivity {
    private static final int AUTH=255, NOTIFY=258;
    private R210VerifiedExport staged;
    private ProvisionalUnitSnapshot pendingSnapshot;
    private String job;
    private boolean handedOff,asked,afterPermission;
    private AuthorizationResult prompt;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(prefs,key)->{
        if(destroyed)return;
        if(!SyncService.owns(this,job)&&job!=null){
            cancelCapture();release();busy=false;job=null;
        }
        render();
    };
    private void render(){
        SharedPreferences p=SyncService.state(this);
        String value=p.getString("status","");
        if(!value.isEmpty())status.setText((p.contains("id")?p.getInt("pct",0)+"% • ":"")+value);
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        SharedPreferences p=SyncService.state(this);
        String prior=p.getString("id",null);
        if(prior!=null&&!prior.equals(SyncService.live)&&!p.getBoolean("queued",false)){
            SyncService.finish(this,prior,"Capture interrupted before upload. Start Sync All again.");
            UploadWorker.remove(this,prior);
        }
        p.registerOnSharedPreferenceChangeListener(listener);
        render();
    }
    @Override protected boolean driveMode(){return true;}
    @Override protected boolean continuing(){return SyncService.owns(this,job);}
    @Override protected void startCapture(){
        if(SyncService.state(this).contains("id")){render();return;}
        if(Build.VERSION.SDK_INT>=33&&!asked&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED){
            asked=true;
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},NOTIFY);return;
        }
        super.startCapture();
    }
    @Override public void onRequestPermissionsResult(int request,String[] names,int[] grants){
        super.onRequestPermissionsResult(request,names,grants);
        if(request==NOTIFY){if(foreground)startCapture();else afterPermission=true;}
    }
    @Override protected boolean beginSync(){
        if(SyncService.state(this).contains("id"))return false;
        job=UUID.randomUUID().toString();handedOff=false;SyncService.live=job;
        SyncService.state(this).edit().putString("id",job).putInt("pct",5)
            .putString("status","Reading My Summoner").remove("queued").commit();
        try{
            ContextCompat.startForegroundService(this,new Intent(this,SyncService.class).putExtra("id",job));
            return true;
        }catch(RuntimeException e){endSync("Cannot start background sync. Reopen and retry.");return false;}
    }
    @Override protected void endSync(String message){
        if(!handedOff)SyncService.finish(this,job,message);
    }
    @Override protected void preparing(){SyncService.update(this,job,"Validating captured account",25);}
    @Override protected void publish(R210VerifiedExport file,ProvisionalUnitSnapshot snapshot){
        if(!continuing()){file.discard();busy=false;return;}
        staged=file;pendingSnapshot=snapshot;
        SyncService.update(this,job,"Connecting to Google Drive",35);
        String expected=job;
        try{
            Identity.getAuthorizationClient(this).authorize(UploadWorker.request())
                .addOnSuccessListener(r->{if(expected.equals(job))authorized(r);})
                .addOnFailureListener(e->{if(expected.equals(job))cancel();});
        }catch(RuntimeException e){cancel();}
    }
    private void release(){
        if(staged!=null)staged.discard();
        staged=null;pendingSnapshot=null;prompt=null;
    }
    private void cancel(){
        release();busy=false;endSync("Drive sign-in required. Open the app and retry.");
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=AUTH||staged==null)return;
        if(result==RESULT_OK&&data!=null){
            try{authorized(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data));return;}
            catch(Exception ignored){}
        }
        cancel();
    }
    private void authorized(AuthorizationResult result){
        if(destroyed||staged==null||!continuing())return;
        if(result.hasResolution()){
            if(!foreground){prompt=result;SyncService.update(this,job,"Reopen BF Sync to approve Google access",35);return;}
            try{startIntentSenderForResult(result.getPendingIntent().getIntentSender(),AUTH,null,0,0,0);}
            catch(Exception e){cancel();}
            return;
        }
        if(!UploadWorker.granted(result)){cancel();return;}
        R210VerifiedExport file=staged;ProvisionalUnitSnapshot snapshot=pendingSnapshot;
        pendingSnapshot=null;staged=null;handedOff=true;
        Context app=getApplicationContext();String id=job;
        worker.execute(()->UploadWorker.queue(app,id,file,snapshot,result.getAccessToken()));
    }
    @Override protected void onResume(){
        super.onResume();render();
        if(afterPermission){afterPermission=false;startCapture();}
        if(prompt!=null){AuthorizationResult p=prompt;prompt=null;authorized(p);}
    }
    @Override protected void onDestroy(){
        SyncService.state(this).unregisterOnSharedPreferenceChangeListener(listener);
        if(continuing()&&!handedOff)endSync("Capture closed before transfer. Retry Sync All.");
        release();super.onDestroy();
    }
}

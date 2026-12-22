package com.hmoobgod.bfrevivedsync;

import android.content.*;
import android.os.*;
import android.content.pm.PackageManager;
import androidx.core.content.ContextCompat;
import com.google.android.gms.auth.api.identity.*;
import java.util.UUID;

public final class DriveSyncActivity extends CaptureOnlyActivity {
    private static final int PICK=259;
    private android.widget.Button folders,tracker;
    private static final int TRACKER=262;
    private void trackerLabel(){
        tracker.setText(HybridSheet.linked(this)?"Master tracker linked • Review":"Link master tracker");
    }
    private void selectTracker(){
        if(busy||clearing||SyncService.state(this).contains("id")){render();return;}
        busy=true;tracker.setEnabled(false);folders.setEnabled(false);
        status.setText("Select BF Revived — Master Player Tracker");
        try{
            AuthorizationRequest req=AuthorizationRequest.builder()
                .setRequestedScopes(java.util.Collections.singletonList(new com.google.android.gms.common.api.Scope(UploadWorker.FILE)))
                .setOptOutIncludingGrantedScopes(true).setPrompt(AuthorizationRequest.Prompt.CONSENT)
                .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_OAUTH_TRIGGER,"true")
                .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_MIMETYPES,HybridSheet.MIME).build();
            Identity.getAuthorizationClient(this).authorize(req).addOnSuccessListener(this::trackerPicked)
                .addOnFailureListener(e->pickerStatus("Tracker picker unavailable."));
        }catch(RuntimeException e){pickerStatus("Could not open tracker picker.");}
    }
    private void trackerPicked(AuthorizationResult result){
        if(destroyed)return;
        if(result.hasResolution()){
            try{startIntentSenderForResult(result.getPendingIntent().getIntentSender(),TRACKER,null,0,0,0);}
            catch(Exception e){pickerStatus("Cannot open tracker picker.");}
            return;
        }
        if(!UploadWorker.granted(result)){pickerStatus("Tracker authorization unavailable.");return;}
        String id=result.getTokenResponseParams()==null?null:result.getTokenResponseParams().getString("picked_file_ids");
        status.setText("Verifying master tracker without writing…");
        worker.execute(()->{
            String answer;
            try{answer=HybridSheet.link(this,id,result.getAccessToken());}
            catch(Exception e){answer="Tracker link failed • "+HybridSheet.error(e);}
            String message=answer;
            runOnUiThread(()->pickerStatus(message));
        });
    }
    private void pickerStatus(String message){
        if(destroyed)return;
        busy=false;
        folders.setEnabled(true);tracker.setEnabled(true);trackerLabel();
        folders.setText(new DriveFolders(this).ready()?"Sync folders linked • Review":"Select sync folder");
        SyncService.state(this).edit().putString("status",message).apply();
        status.setText(message);
    }
    private void selectFolders(){
        if(busy||clearing||SyncService.state(this).contains("id")){render();return;}
        busy=true;folders.setEnabled(false);
        status.setText("Select 03 - Account Data and Historical Snapshots in Google Drive.");
        try{
            AuthorizationRequest req=AuthorizationRequest.builder()
                .setRequestedScopes(java.util.Collections.singletonList(new com.google.android.gms.common.api.Scope(UploadWorker.FILE)))
                .setOptOutIncludingGrantedScopes(true).setPrompt(AuthorizationRequest.Prompt.CONSENT)
                .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_OAUTH_TRIGGER,"true")
                .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_ALLOW_FOLDER_SELECTION,"true")
                .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_ALLOW_MULTIPLE,"true")
                .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_MIMETYPES,DriveFolders.MIME).build();
            Identity.getAuthorizationClient(this).authorize(req)
                .addOnSuccessListener(this::picked)
                .addOnFailureListener(e->pickerStatus("Google Picker unavailable. Check Google account and Picker API configuration."));
        }catch(RuntimeException e){pickerStatus("Cannot start Google Picker.");}
    }
    private void picked(AuthorizationResult result){
        if(destroyed)return;
        if(result.hasResolution()){
            try{startIntentSenderForResult(result.getPendingIntent().getIntentSender(),PICK,null,0,0,0);}
            catch(Exception e){pickerStatus("Could not open the Google folder picker.");}
            return;
        }
        if(!UploadWorker.granted(result)){pickerStatus("Drive authorization unavailable. Folder settings unchanged.");return;}
        String ids=result.getTokenResponseParams()==null?null:result.getTokenResponseParams().getString("picked_file_ids");
        status.setText("Checking folder identity, privacy and write access…");
        worker.execute(()->{
            String answer;
            try{answer=new DriveFolders(this).accept(result.getAccessToken(),ids);}
            catch(Exception e){answer="Folder check failed • "+DriveSnapshot.reason(e)+". Retry folder selection.";}
            String message=answer;
            runOnUiThread(()->pickerStatus(message));
        });
    }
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
        folders=new android.widget.Button(this);
        folders.setAllCaps(false);
        folders.setText(new DriveFolders(this).ready()?"Sync folders linked • Review":"Select sync folder");
        folders.setOnClickListener(v->selectFolders());
        ((android.widget.LinearLayout)status.getParent()).addView(folders,2);
        tracker=new android.widget.Button(this);tracker.setAllCaps(false);trackerLabel();
        tracker.setOnClickListener(v->selectTracker());
        android.widget.LinearLayout root=(android.widget.LinearLayout)status.getParent();
        android.widget.LinearLayout tools=new android.widget.LinearLayout(this);
        root.addView(tools,3);
        tools.addView(tracker,new android.widget.LinearLayout.LayoutParams(0,-2,1));
        android.widget.Button guide=new android.widget.Button(this);
        guide.setText("Squads & spheres");guide.setAllCaps(false);
        guide.setOnClickListener(v->GuideView.open(this,false));
        tools.addView(guide,new android.widget.LinearLayout.LayoutParams(0,-2,1));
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
        if(request==TRACKER){
            if(result!=RESULT_OK||data==null){pickerStatus("Selection cancelled. Existing settings retained.");return;}
            try{trackerPicked(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data));}
            catch(Exception e){pickerStatus("Tracker authorization failed.");}
            return;
        }
        if(request==PICK){
            if(result!=RESULT_OK||data==null){pickerStatus("Selection cancelled. Existing folders retained.");return;}
            try{picked(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data));}
            catch(Exception e){pickerStatus("Folder authorization failed. Existing folders retained.");}
            return;
        }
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

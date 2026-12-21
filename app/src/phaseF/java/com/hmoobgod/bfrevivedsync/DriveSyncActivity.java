package com.hmoobgod.bfrevivedsync;

import android.content.Intent;
import com.google.android.gms.auth.api.identity.*;
import com.google.android.gms.common.api.Scope;
import java.util.Collections;

/** Only the phaseF launcher connects a completed capture to Drive. */
public final class DriveSyncActivity extends CaptureOnlyActivity {
    private static final int AUTH=255;
    private static final String FILE="https://www.googleapis.com/auth/drive.file";
    private R210VerifiedExport staged;
    private ProvisionalUnitSnapshot pendingSnapshot;

    @Override protected boolean driveMode(){return true;}

    @Override protected void publish(R210VerifiedExport file,ProvisionalUnitSnapshot snapshot){
        resolving=false;staged=file;
        pendingSnapshot=snapshot;
        status.setText("Connecting to Google Drive…");
        try {
            AuthorizationRequest request=AuthorizationRequest.builder()
                .setRequestedScopes(Collections.singletonList(new Scope(FILE)))
                .setOptOutIncludingGrantedScopes(true).build();
            Identity.getAuthorizationClient(this).authorize(request)
                .addOnSuccessListener(this,this::authorized)
                .addOnFailureListener(this,e->cancel());
        } catch(RuntimeException e){cancel();}
    }

    private void cancel(){
        if(staged==null)return;
        staged.discard();pendingSnapshot=null;
        staged=null;
        busy=false;
        if(!destroyed)status.setText("Drive disconnected. Retry Sync All and approve Google access. No upload started.");
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=AUTH||staged==null)return;
        resolving=false;
        if(result==RESULT_OK&&data!=null){
            try {
                authorized(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data));
                return;
            } catch(Exception ignored){}
        }
        cancel();
    }

    private void authorized(AuthorizationResult result){
        if(destroyed||staged==null)return;
        if(result.hasResolution()){
            try{resolving=true;startIntentSenderForResult(result.getPendingIntent().getIntentSender(),AUTH,null,0,0,0);}
            catch(Exception e){cancel();}
            return;
        }
        String token=result.getAccessToken();
        if(token==null||token.isEmpty()||result.getGrantedScopes()==null||
            result.getGrantedScopes().size()!=1||!result.getGrantedScopes().contains(FILE)){
            cancel();return;
        }
        R210VerifiedExport file=staged;
        ProvisionalUnitSnapshot snapshot=pendingSnapshot;pendingSnapshot=null;
        int copies=snapshot.details;
        staged=null;
        status.setText("Uploading and verifying "+copies+" owned copies…");
        worker.execute(()->{
            String message;
            try{
                message=DrivePublication.sync(new java.io.File(getNoBackupFilesDir(),"sync-v1"),file,token,snapshot);
            } catch(Exception e){
                message="Drive upload unverified. A new file may exist. Check My Drive before retrying Sync All.";
            } finally {file.discard();}
            String label=message;
            runOnUiThread(()->{busy=false;if(!destroyed)status.setText(label);});
        });
    }

    @Override protected void onStop(){super.onStop();if(!isChangingConfigurations()&&!isFinishing()&&!resolving)cancel();}
    private boolean resolving;
    @Override protected void onDestroy(){cancel();super.onDestroy();}
}

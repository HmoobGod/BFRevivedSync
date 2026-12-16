package com.hmoobgod.bfrevivedsync;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.*;
import com.google.android.gms.auth.api.identity.*;
import com.google.android.gms.common.api.Scope;
import java.io.IOException;
import java.util.Collections;
import javax.net.ssl.HttpsURLConnection;

/** Non-exported diagnostic screen. Never accepts a target ID or game data. */
public final class JsonCasDiagnosticActivity extends Activity {
    private static final int AUTH=2490;
    private final JsonCasAttempt attempt=new JsonCasAttempt();
    private boolean pending, busy, workerStarted, destroyed;
    private EditText confirm;
    private Button run,cancel;
    private TextView status;
    private SharedPreferences prefs;
    private JsonCasAttempt.Store store;
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        prefs=getApplicationContext().getSharedPreferences("bf_disposable_cas_attempt_v1",MODE_PRIVATE);
        store=new JsonCasAttempt.Store(){
            public boolean spent()throws IOException{try{return prefs.getBoolean("spent",false);}catch(RuntimeException e){throw new IOException("Attempt store unavailable");}}
            public void reserve()throws IOException{
                if(!prefs.edit().putBoolean("spent",true).putString("receipt","Reserved; outcome unknown. No automatic retry.").commit())throw new IOException("Reservation failed");
            }
            public void saveReceipt(String receipt)throws IOException{if(!prefs.edit().putString("receipt",receipt).commit())throw new IOException("Receipt persistence failed");}
        };
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);layout.setPadding(24,24,24,24);
        status=new TextView(this);status.setTextIsSelectable(true);layout.addView(status);
        confirm=new EditText(this);confirm.setSingleLine(true);confirm.setHint(JsonCasAttempt.CONFIRM);confirm.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});layout.addView(confirm);
        run=new Button(this);run.setText("Run one disposable test");run.setOnClickListener(v->authorize());layout.addView(run);
        cancel=new Button(this);cancel.setText("Cancel");cancel.setOnClickListener(v->{attempt.cancel();pending=false;run.setEnabled(false);cancel.setEnabled(false);status.setText("Canceled. An in-flight request may have completed. If reserved, review the saved receipt before any further test.");});layout.addView(cancel);
        ScrollView scroll=new ScrollView(this);scroll.addView(layout);setContentView(scroll);
        try{
            boolean spent=store.spent();run.setEnabled(!spent);confirm.setEnabled(!spent);cancel.setEnabled(false);
            status.setText(spent?prefs.getString("receipt","Reserved; outcome unknown."):"Creates one private synthetic JSON file in your Drive, tests two conditional updates, and leaves the file in place. No tracker or game access. Type CREATE DISPOSABLE FIXTURE to authorize this one test. The same drive.file scope is requested; no file Picker.");
        }catch(Exception e){run.setEnabled(false);confirm.setEnabled(false);status.setText("Attempt store unavailable. No request made.");}
    }
    private boolean active(){if(destroyed||!busy)return false;try{attempt.check();return true;}catch(IOException e){return false;}}
    private void stop(String message){if(destroyed)return;busy=false;pending=false;run.setEnabled(false);confirm.setEnabled(false);cancel.setEnabled(false);status.setText(message);}
    private void authorize(){
        if(busy||destroyed)return;
        if(!JsonCasAttempt.CONFIRM.equals(confirm.getText().toString())){status.setText("Type the exact confirmation phrase first. No request made.");return;}
        try{if(store.spent()){stop("Attempt already reserved. Review its saved receipt.");return;}}catch(IOException e){stop("Attempt store unavailable.");return;}
        busy=true;run.setEnabled(false);confirm.setEnabled(false);cancel.setEnabled(true);status.setText("Authorizing the existing drive.file scope for one synthetic file.");
        AuthorizationRequest req=AuthorizationRequest.builder().setRequestedScopes(Collections.singletonList(new Scope(TrackerGrant.SCOPE))).setOptOutIncludingGrantedScopes(true).build();
        Identity.getAuthorizationClient(this).authorize(req).addOnSuccessListener(this,r->{
            if(!active())return;
            if(r.hasResolution())try{pending=true;startIntentSenderForResult(r.getPendingIntent().getIntentSender(),AUTH,null,0,0,0);}catch(Exception e){stop("Authorization unavailable. No fixture request made.");}
            else start(r);
        }).addOnFailureListener(this,e->{if(active())stop("Authorization unavailable. No fixture request made.");});
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=AUTH||!pending||!active())return;
        pending=false;
        if(result!=RESULT_OK||data==null){stop("Authorization canceled. No fixture request made.");return;}
        try{start(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data));}catch(Exception e){stop("Authorization refused. No fixture request made.");}
    }
    private void start(AuthorizationResult result){
        if(!active()||workerStarted)return;workerStarted=true;
        status.setText("Running isolated conditional-media test. No production file is selected.");
        new Thread(()->{
            String receipt="NOT_RUN; grant, cooldown or reservation refused. Review any previous reserved attempt.";
            try{
                if(result==null)throw new IOException();
                Bundle params=result.getTokenResponseParams();
                String picked=params==null?null:params.getString("picked_file_ids");
                String token=result.getAccessToken();
                JsonDriveCooldown quota=JsonHistoricalGrant.cooldown(getApplicationContext());
                quota.check();
                attempt.claim(store,JsonCasAttempt.CONFIRM,result.getGrantedScopes(),result.hasResolution(),token,picked);
                JsonDisposableCas cas=new JsonDisposableCas(result.getGrantedScopes(),()->token,attempt,url->(HttpsURLConnection)url.openConnection(),quota);
                receipt=JsonCasAttempt.receipt(cas.run(true));
                try{store.saveReceipt(receipt);}catch(Exception e){receipt+="\nReceipt could not be persisted; reservation retained.";}
            }catch(Exception e){/* No provider exception or token in receipt. */}
            final String report=receipt;runOnUiThread(()->{if(!destroyed)stop(report);});
        },"bf-disposable-cas").start();
    }
    @Override protected void onDestroy(){destroyed=true;attempt.cancel();super.onDestroy();}
}

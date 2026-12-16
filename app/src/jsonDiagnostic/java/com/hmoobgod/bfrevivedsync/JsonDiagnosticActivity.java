package com.hmoobgod.bfrevivedsync;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.*;
import android.view.View;
import com.google.android.gms.auth.api.identity.*;
import com.google.android.gms.common.api.Scope;
import java.io.*;
import java.util.Collections;

/** Dedicated diagnostic variant; no production activities; disposable test uses a separate screen. */
public final class JsonDiagnosticActivity extends Activity {
    private static final int IMPORT=901; private int nextAuth=1000,pendingAuth=-1,pendingEpoch;
    private Button choose,run,cancel,cas;private EditText trustedPin;private TextView status;private JsonDiagnosticPlan plan;
    private volatile boolean destroyed;private volatile int epoch;private boolean busy;
    @Override public void onCreate(Bundle state){super.onCreate(state);LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);layout.setPadding(24,24,24,24);
        status=new TextView(this);status.setText("Historical JSON diagnostic only. Import the independently prepared private test plan. No tracker writes, game access or live freshness claims.");status.setTextIsSelectable(true);layout.addView(status);
        choose=new Button(this);choose.setText("Import private diagnostic plan");choose.setOnClickListener(v->{if(busy)return;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,IMPORT);});layout.addView(choose);
        trustedPin=new EditText(this);trustedPin.setSingleLine(true);trustedPin.setHint("Paste trusted checkpoint SHA-256");trustedPin.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);trustedPin.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(64)});layout.addView(trustedPin);
        run=new Button(this);run.setText("Authorize exact files and verify");run.setOnClickListener(v->authorize());layout.addView(run);
        cancel=new Button(this);cancel.setText("Cancel");cancel.setOnClickListener(v->{epoch++;pendingAuth=-1;setBusy(false);status.setText("Canceled. No write performed.");});layout.addView(cancel);
        cas=new Button(this);cas.setText("Separate disposable write-protection test");cas.setOnClickListener(v->{if(!busy)startActivity(new Intent(this,JsonCasDiagnosticActivity.class));});layout.addView(cas);
        ScrollView scroll=new ScrollView(this);scroll.addView(layout);setContentView(scroll);setBusy(false);
    }
    private void setBusy(boolean b){busy=b;choose.setEnabled(!b);trustedPin.setEnabled(!b);run.setEnabled(!b&&plan!=null);cancel.setEnabled(b);cas.setEnabled(!b);}
    private boolean active(int e){return !destroyed&&epoch==e;}
    private void finish(int e,String message){if(active(e)){setBusy(false);status.setText(message);}}
    private void authorize(){if(busy||plan==null||destroyed)return;if(!plan.matchesPin(trustedPin.getText().toString())){status.setText("Trusted checkpoint SHA-256 must match the imported plan before Google authorization. No request made.");return;}if(nextAuth>=60000){status.setText("Restart diagnostic before retrying.");return;}final int e=++epoch;final int request=nextAuth++;setBusy(true);status.setText("Select all and only the "+plan.approved.size()+" pinned historical files in Google Picker.");
        AuthorizationRequest req=AuthorizationRequest.builder().setRequestedScopes(Collections.singletonList(new Scope(TrackerGrant.SCOPE))).setOptOutIncludingGrantedScopes(true)
            .setPrompt(AuthorizationRequest.Prompt.CONSENT).addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_OAUTH_TRIGGER,"true")
            .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_MIMETYPES,"application/json")
            .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_FILE_IDS,plan.pickerIds()).addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_ALLOW_MULTIPLE,"true").build();
        Identity.getAuthorizationClient(this).authorize(req).addOnSuccessListener(this,r->{if(!active(e)||!busy)return;if(r.hasResolution())try{pendingAuth=request;pendingEpoch=e;startIntentSenderForResult(r.getPendingIntent().getIntentSender(),request,null,0,0,0);}catch(Exception ex){finish(e,"Could not open Google Picker.");}else start(e,r);}).addOnFailureListener(this,x->finish(e,"Google authorization unavailable. Check diagnostic OAuth registration."));
    }
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(destroyed)return;
        if(request==IMPORT&&!busy){plan=null;trustedPin.setText("");try{if(result!=RESULT_OK||data==null||data.getData()==null)throw new IOException();byte[] raw;try(InputStream in=getContentResolver().openInputStream(data.getData())){if(in==null)throw new IOException();ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1){if(n==0||out.size()+n>16384)throw new IOException();out.write(buf,0,n);}raw=out.toByteArray();}plan=JsonDiagnosticPlan.decode(raw);status.setText("Historical revision "+plan.revision+"; "+plan.approved.size()+" pinned files.\nPlan SHA-256: "+plan.sha+"\nPaste the independently trusted checkpoint hash in the field before authorizing.");}catch(Exception ex){status.setText("Plan unavailable or invalid. No request made.");}setBusy(false);}
        else if(request==pendingAuth&&busy){int e=pendingEpoch;pendingAuth=-1;if(!active(e))return;if(result!=RESULT_OK||data==null){finish(e,"Google authorization canceled.");return;}try{start(e,Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data));}catch(Exception ex){finish(e,"Google authorization failed.");}}
    }
    private void start(int e,AuthorizationResult r){if(!active(e)||!busy||plan==null)return;final JsonDiagnosticPlan pinned=plan;
        Bundle params=r==null?null:r.getTokenResponseParams();String picked=params==null?null:params.getString("picked_file_ids");
        if(r==null||r.hasResolution()||!pinned.pickedExactly(r.getGrantedScopes(),picked)){finish(e,"Exact Picker file set and drive.file scope not confirmed. No object requests made.");return;}
        status.setText("Verifying historical files (read only)...");new Thread(()->{try{JsonHistoricalReadSession s=JsonHistoricalGrant.open(this,r,pinned.approved,pinned.root,pinned.innerSha,pinned.revision,pinned.trusted,()->{if(!active(e))throw new IOException("Canceled");});pinned.verifyBinding(s);JsonHistoricalQuery.Result result=s.findExactAsciiName(pinned.name);pinned.verify(result);String receipt="PASS: historical revision "+result.revision+"; "+result.copies+" copies; "+s.requests()+" GETs; "+s.reservedBytes()+" bytes. Exact result hash verified.\nPlan SHA-256: "+pinned.sha+"\nResult SHA-256: "+pinned.resultSha+"\nNot live account data.";runOnUiThread(()->finish(e,receipt));}catch(Exception ex){runOnUiThread(()->finish(e,"Read verification stopped. Check exact grant, pins, connection and retry window. No write performed."));}},"bf-json-diagnostic").start();
    }
    @Override protected void onDestroy(){destroyed=true;epoch++;plan=null;super.onDestroy();}
}

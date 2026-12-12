package com.hmoobgod.bfrevivedsync;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import com.google.android.gms.auth.api.identity.*;
import com.google.android.gms.common.api.Scope;
import java.io.*;
import java.util.Collections;

/** Explicit read-only archive screen, shared by the normal package and isolated diagnostic. */
public final class ArchiveOnlyActivity extends Activity {
    private static final int AUTH=761,SAVE=762;
    private TextView status; private Button acquire,check,save;
    private volatile boolean destroyed; private boolean busy,readinessRequested;
    // While a local export is running, its worker owns the source file cleanup.
    private boolean exporting;
    private File verified; private String verifiedHash,verifiedName,verifiedMime; private long verifiedBytes;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(24,24,24,24);
        status=new TextView(this);status.setText("Read-only tracker archive. No game access or spreadsheet changes. Two complete scans may take several minutes. Keep this screen open.");root.addView(status);
        acquire=new Button(this);acquire.setAllCaps(false);acquire.setText("Authorize and verify archive");acquire.setOnClickListener(v->authorize(false));root.addView(acquire);
        check=new Button(this);check.setAllCaps(false);check.setText("Check cleanup readiness");check.setOnClickListener(v->authorize(true));if(!BuildConfig.ARCHIVE_ONLY)root.addView(check);
        save=new Button(this);save.setAllCaps(false);save.setText("Save verified ZIP");save.setEnabled(false);save.setOnClickListener(v->choose());root.addView(save);
        setContentView(root);
    }
    private void working(boolean value){busy=value;acquire.setEnabled(!value);check.setEnabled(!value);save.setEnabled(!value&&verified!=null);}
    private void authorize(boolean readiness){
        if(busy||destroyed||readiness&&BuildConfig.ARCHIVE_ONLY)return;readinessRequested=readiness;working(true);status.setText("Select only your designated tracker in Google authorization.");
        AuthorizationRequest req=AuthorizationRequest.builder()
            .setRequestedScopes(Collections.singletonList(new Scope(TrackerGrant.SCOPE)))
            .setOptOutIncludingGrantedScopes(true)
            .setPrompt(AuthorizationRequest.Prompt.CONSENT)
            .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_OAUTH_TRIGGER,"true")
            .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_MIMETYPES,"application/vnd.google-apps.spreadsheet")
            .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_FILE_IDS,TrackerBinding.APPROVED)
            .addResourceParameter(AuthorizationRequest.ResourceParameter.PICKER_ALLOW_MULTIPLE,"false").build();
        Identity.getAuthorizationClient(this).authorize(req).addOnSuccessListener(this,r->{
            if(destroyed)return;
            if(r.hasResolution())try{startIntentSenderForResult(r.getPendingIntent().getIntentSender(),AUTH,null,0,0,0);}catch(Exception e){failed("Google authorization could not open.");}
            else start(r);
        }).addOnFailureListener(this,e->failed("Google authorization unavailable. No tracker changes."));
    }
    private void failed(String message){if(!destroyed){working(false);status.setText(message);}}
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==AUTH){if(result!=RESULT_OK||data==null){failed("Authorization canceled.");return;}try{start(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data));}catch(Exception e){failed("Authorization failed.");}}
        else if(request==SAVE){if(result==RESULT_OK&&data!=null&&data.getData()!=null)export(data.getData());else failed("Save canceled. Verified file retained for this session.");}
    }
    private void start(AuthorizationResult result){
        if(!busy||destroyed)return;Bundle p=result.getTokenResponseParams();String picked=p==null?null:p.getString("picked_file_ids");
        final GoogleSheetsTransport transport;
        try{transport=GoogleSheetsTransport.approvedArchive(TrackerBinding.APPROVED,result.getAccessToken(),result.getGrantedScopes(),picked);}catch(IOException e){failed("Exact designated tracker grant not confirmed.");return;}
        transport.guardRequests(()->{if(destroyed)throw new IOException("Archive screen closed");});
        if(readinessRequested){startReadiness(transport);return;}
        status.setText("Reading and independently verifying literal history. No tracker writes.");
        new Thread(()->{
            File file=new File(getNoBackupFilesDir(),"ledger-"+java.util.UUID.randomUUID()+".zip");
            try{R161LedgerArchive.Receipt r=acquireWithStorageLock(transport,file);if(destroyed){file.delete();return;}
                runOnUiThread(()->{if(destroyed){file.delete();return;}setVerified(file,r.bytes,r.sha256,"BF-ledger-rev-"+r.source.get("revision")+".zip","application/zip");status.setText("Verified rows: "+r.source.get("rows")+"\nRevision: "+r.source.get("revision")+"\nSHA-256: "+r.sha256+"\nSave to a private destination. This receipt authorizes no deletion.");});
            }catch(IOException|RuntimeException e){file.delete();runOnUiThread(()->failed("Archive verification stopped. No new verified archive or tracker changes."));}
        },"read-only-ledger-archive").start();
    }
    static R161LedgerArchive.Receipt acquireWithStorageLock(GoogleSheetsTransport transport,File file)throws IOException{
        return MainActivity.withArchiveStorageLock(()->transport.archiveLiteralLedger(file));
    }
    private void setVerified(File file,long bytes,String hash,String name,String mime){
        if(verified!=null)verified.delete();verified=file;verifiedBytes=bytes;verifiedHash=hash;verifiedName=name;verifiedMime=mime;
        save.setText("application/zip".equals(mime)?"Save verified ZIP":"Save readiness report");working(false);
    }
    private void startReadiness(GoogleSheetsTransport transport){
        status.setText("Inspecting native ownership, pointer and local writer state. No tracker writes.");
        new Thread(()->{
            File file=new File(getNoBackupFilesDir(),"cleanup-"+java.util.UUID.randomUUID()+".json");
            try{
                byte[] bytes=MainActivity.withArchiveStorageLock(()->{
                    java.util.Map<String,Boolean> before=R173LocalEvidence.inspect(this,TrackerBinding.APPROVED);
                    R173CleanupEvidence.Observation a=transport.cleanupObservation(),b=transport.cleanupObservation();
                    java.util.Map<String,Boolean> after=R173LocalEvidence.inspect(this,TrackerBinding.APPROVED);
                    return R173CleanupEvidence.report(TrackerBinding.APPROVED,getPackageName(),BuildConfig.VERSION_CODE,a,b,before,after);
                });
                try(FileOutputStream out=new FileOutputStream(file)){out.write(bytes);out.getFD().sync();}
                String hash=AiStageJson.digest(bytes);
                try(InputStream in=new FileInputStream(file)){R163ArchiveExport.verify(in,bytes.length,hash,null);}
                if(destroyed){file.delete();return;}
                runOnUiThread(()->{if(destroyed){file.delete();return;}
                    setVerified(file,bytes.length,hash,"BF-cleanup-readiness.json","application/json");
                    status.setText("Readiness report collected. Save privately for independent review. This report does not authorize deletion or Sync All.\nSHA-256: "+hash);
                });
            }catch(IOException|RuntimeException e){file.delete();runOnUiThread(()->failed("Readiness verification stopped. No tracker changes. Previously verified file retained."));}
        },"read-only-cleanup-readiness").start();
    }
    private void choose(){if(busy||verified==null||destroyed)return;working(true);try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(verifiedMime).putExtra(Intent.EXTRA_TITLE,verifiedName),SAVE);}catch(Exception e){failed("Document picker unavailable.");}}
    private void export(Uri target){
        final File f=verified;final long bytes=verifiedBytes;final String hash=verifiedHash;final boolean zip="application/zip".equals(verifiedMime);if(f==null||hash==null){failed("No verified file available.");return;}
        exporting=true;
        new Thread(()->{try{R163ArchiveExport.save(f,bytes,hash,new R163ArchiveExport.Destination(){
            public OutputStream openWrite()throws IOException{return getContentResolver().openOutputStream(target,"wt");}
            public InputStream openRead()throws IOException{return getContentResolver().openInputStream(target);}
        });runOnUiThread(()->failed((zip?"ZIP":"Readiness report")+" saved and exact SHA-256 readback verified. No tracker changes.\n"+hash));}
        catch(IOException|RuntimeException e){runOnUiThread(()->failed("Save/readback failed. Selected file may be incomplete; do not rely on it. Retry Save."));}finally{runOnUiThread(()->{exporting=false;if(destroyed)f.delete();});}
        },"verify-archive-export").start();
    }
    @Override protected void onDestroy(){destroyed=true;if(!exporting&&verified!=null)verified.delete();super.onDestroy();}
}

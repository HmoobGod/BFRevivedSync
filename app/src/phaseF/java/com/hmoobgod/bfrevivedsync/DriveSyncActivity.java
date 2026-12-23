package com.hmoobgod.bfrevivedsync;

import android.content.*;
import android.os.*;
import android.content.pm.PackageManager;
import androidx.core.content.ContextCompat;
import com.google.android.gms.auth.api.identity.*;
import java.util.UUID;
import android.widget.*;
import android.view.Gravity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.app.AlertDialog;

public final class DriveSyncActivity extends CaptureOnlyActivity {
    private String lastSquadReview="";
    private long reviewGeneration;
    private SquadReview previousReview;
    private static final int PICK=259;
    private static final int TRACKER=262;
    private void selectTracker(){
        if(busy||clearing||SyncService.state(this).contains("id")){render();return;}
        busy=true;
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
        SyncService.state(this).edit().putString("status",message).apply();
        status.setText(message);
    }
    private void selectFolders(){
        if(busy||clearing||SyncService.state(this).contains("id")){render();return;}
        busy=true;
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
        if("id".equals(key)&&!prefs.contains("id")&&SyncService.session==null)
            status.postDelayed(this::restoreAuto,1700);
    };
    private boolean enabling,automatic,starting;
    private long retryAfter,readyAt;
    @Override protected void confirmedClear(){reviewGeneration++;previousReview=null;lastSquadReview="";SyncService.disable(this);}
    boolean readyForCheck(){
        if(busy||clearing||destroyed)return false;
        long now=SystemClock.elapsedRealtime();
        if(failed&&now>=retryAfter&&retryPage()){
            retryAfter=now+60000;
            return false;
        }
        if(!loaded||failed){readyAt=0;return false;}
        if(readyAt==0){readyAt=now+2000;return false;}
        return now>=readyAt;
    }
    private void restoreAuto(){
        if(!foreground||destroyed||starting||!SyncService.enabled(this))return;
        if(SyncService.session!=null){SyncService.session.recheck();return;}
        if(SyncService.state(this).contains("id"))return;
        starting=true;
        try{
            ContextCompat.startForegroundService(this,new Intent(this,SyncService.class).putExtra("restore",true));
        }catch(RuntimeException e){
            SyncService.disable(this);
            status.setText("Could not start auto sync. Reopen BF Sync.");
        }finally{status.postDelayed(()->starting=false,1500);}
    }
    void autoCapture(){
        if(destroyed||busy||clearing||SyncService.session==null||SyncService.state(this).contains("id"))return;
        automatic=true;
        try{
            captureFromPage(true);
            if(!SyncService.state(this).contains("id")){
                String problem=status.getText().toString();
                if(problem.startsWith("Open a loaded")||problem.startsWith("Capture engine")){
                    SyncService.state(this).edit().putString("status",problem).apply();
                    SyncService.disable(this);
                }
            }
        }finally{automatic=false;}
    }
    void render(){
        SharedPreferences p=SyncService.state(this);
        String value=p.getString("status","");
        if(p.contains("id")){status.setText(p.getInt("pct",0)+"% • "+value);return;}
        SyncService active=SyncService.session;
        long last=p.getLong("lastVerified",0L);
        String line=AutoPolicy.summary(value);
        if(last>0&&AutoPolicy.verified(value))line+=" "+android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(last));
        if(active!=null){
            long seconds=(active.cadence.remaining(SystemClock.elapsedRealtime())+999)/1000;
            if(active.offline){status.setText("Auto sync • Waiting for internet");return;}
            if(line.isEmpty())line="Auto sync on";
            line+=" • Next "+(seconds<60?"<1 min":((seconds+59)/60)+" min");
        }
        if(!line.isEmpty())status.setText(line);else if(active==null&&!SyncService.enabled(this))status.setText("Auto sync off • Tap Sync All");
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}

    @Override protected void addControls(LinearLayout root,Runnable home,Runnable clear){
        FrameLayout banner=new FrameLayout(this);
        banner.setBackgroundColor(0xff030928);
        ImageView art=new ImageView(this);
        art.setImageResource(R.drawable.selena);
        // Preserve the original 6:1 frame. The controls can require more height
        // on compact displays, but must never stretch the artwork to fill it.
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        art.setAdjustViewBounds(true);
        art.setMaxHeight(dp(76));
        art.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        banner.addView(art,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));

        Button sync=new Button(this);
        sync.setAllCaps(false);
        sync.setText("Sync All");
        sync.setTextColor(0xffffe4a0);
        sync.setTypeface(Typeface.SERIF,Typeface.BOLD);
        sync.setTextSize(17);
        sync.setPadding(dp(14),0,dp(14),0);
        sync.setMinWidth(dp(112));
        sync.setMinimumHeight(dp(48));
        GradientDrawable plate=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0xff1559ba,0xff071d53,0xff020822});
        plate.setCornerRadius(dp(12));
        plate.setStroke(dp(2),0xffefc369);
        sync.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x55ffffff),plate,null));
        sync.setOnClickListener(v->startCapture());
        FrameLayout.LayoutParams center=new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER);
        center.setMargins(dp(52),dp(8),dp(52),dp(8));
        banner.addView(sync,center);

        Button more=new Button(this);
        more.setText("⋮");
        more.setContentDescription("More options");
        more.setPadding(0,0,0,0);
        more.setTextSize(26);
        more.setTextColor(0xffffde87);
        more.setBackgroundResource(android.R.drawable.list_selector_background);
        more.setOnClickListener(v->{
            PopupMenu menu=new PopupMenu(this,v);
            boolean idle=!busy&&!clearing&&!SyncService.state(this).contains("id");
            boolean enabled=SyncService.enabled(this);
            menu.getMenu().add(enabled?"Stop auto sync":"Start auto sync")
                .setEnabled(enabled||idle).setOnMenuItemClickListener(item->{
                    if(enabled)SyncService.disable(this);
                    else new AlertDialog.Builder(this).setTitle("Start auto sync?")
                        .setMessage("Check My Summoner about every 5 minutes, including while using other apps. Resume automatically when you reopen BF Sync. Android may delay checks or close the app. Stop from this menu or the ongoing notification.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Start",(d,w)->{enabling=true;startCapture();}).show();
                    return true;
                });
            menu.getMenu().add("My Summoner").setEnabled(idle).setOnMenuItemClickListener(item->{home.run();return true;});
            menu.getMenu().add("Last squad capture").setOnMenuItemClickListener(item->{
                new AlertDialog.Builder(this).setTitle("Last capture on this screen")
                    .setMessage(lastSquadReview.isEmpty()?"Run Sync All to inspect this session's source data.":lastSquadReview)
                    .setPositiveButton("Close",null).show();return true;});
            menu.getMenu().add("Units & gear").setOnMenuItemClickListener(item->{GuideView.open(this,false);return true;});
            menu.getMenu().add(new DriveFolders(this).ready()?"Sync folders linked • Review":"Select sync folder")
                .setEnabled(idle).setOnMenuItemClickListener(item->{selectFolders();return true;});
            menu.getMenu().add(HybridSheet.linked(this)?"Master tracker linked • Review":"Link master tracker")
                .setEnabled(idle).setOnMenuItemClickListener(item->{selectTracker();return true;});
            menu.getMenu().add(ReleaseCenter.available(this)?"About & Updates • New version":"About & Updates")
                .setOnMenuItemClickListener(item->{ReleaseCenter.show(this);return true;});
            menu.getMenu().add("Clear session").setEnabled(idle).setOnMenuItemClickListener(item->{clear.run();return true;});
            menu.show();
        });
        banner.addView(more,new FrameLayout.LayoutParams(dp(52),dp(52),Gravity.RIGHT|Gravity.CENTER_VERTICAL));
        root.addView(banner,0,new LinearLayout.LayoutParams(-1,-2));
        status.setText("My Summoner • Sign in, then tap Sync All");
        status.setBackgroundColor(0xff030928);
        status.setTextColor(0xffffe8b5);
        status.setPadding(dp(10),dp(3),dp(10),dp(5));
        status.setSingleLine(true);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Sync status")
            .setMessage(SyncService.state(this).getString("status",status.getText().toString())).setPositiveButton("Close",null).show());
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        SyncService.page=new java.lang.ref.WeakReference<>(this);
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
        if(SyncService.state(this).contains("id")){enabling=false;render();return;}
        if(Build.VERSION.SDK_INT>=33&&!asked&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED){
            asked=true;
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},NOTIFY);return;
        }
        if(enabling){
            enabling=false;
            SyncService.state(this).edit().putBoolean("autoEnabled",true).apply();
            restoreAuto();
            return;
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
            SyncService active=SyncService.session;
            if(active!=null)active.track(job);
            else if(automatic){endSync("Auto sync stopped");return false;}
            else ContextCompat.startForegroundService(this,new Intent(this,SyncService.class).putExtra("id",job));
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
        final long generation=++reviewGeneration;
        final SquadReview previous=previousReview;
        previousReview=null;
        final String time=java.text.DateFormat.getTimeInstance().format(new java.util.Date());
        lastSquadReview="";
        worker.execute(()->{
            try{
                SquadReview current=new SquadReview(snapshot.rows(),previous);
                String view="Read at "+time+" • Source update time unknown. Check Sync status for upload results.\n"+current.text;
                runOnUiThread(()->{if(!destroyed&&generation==reviewGeneration){previousReview=current;lastSquadReview=view;}});
            }catch(Exception unavailable){ /* Review must never block publication. */ }
        });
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
            if(SyncService.session!=null&&!foreground){cancel();return;}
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
        super.onResume();render();restoreAuto();ReleaseCenter.check(this,null);
        if(afterPermission){afterPermission=false;startCapture();}
        if(prompt!=null){AuthorizationResult p=prompt;prompt=null;authorized(p);}
    }
    @Override protected void onDestroy(){
        if(SyncService.page.get()==this){
            if(SyncService.session!=null)SyncService.session.stopAuto();
            SyncService.page.clear();
        }
        SyncService.state(this).unregisterOnSharedPreferenceChangeListener(listener);
        if(continuing()&&!handedOff)endSync("Capture closed before transfer. Retry Sync All.");
        release();super.onDestroy();
    }
}

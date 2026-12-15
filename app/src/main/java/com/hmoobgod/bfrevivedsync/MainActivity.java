package com.hmoobgod.bfrevivedsync;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceError;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public final class MainActivity extends Activity {
    private static final String HOME = "https://bfrevive.net/my-summoner/";
    private static final String BULK_TRACKER = TrackerBinding.APPROVED;
    private static final String SYNC_ALL_LABEL = "Sync All";
    private static final String SCAN_PAGE_LABEL = "Scan page";
    private WebView web;
    private boolean bulkProbeActive;
    private long bulkProbeEpoch;
    private R73BulkCapture bulkCapture;
    private enum BulkIntent { SYNC, LOCAL_EXPORT }
    private BulkIntent activeBulkIntent;
    private R50DomUnitHost domHost;
    private R52ItemHost itemHost;
    private boolean domFlow,domHistorical,domReviewAfter,domPassiveOpened;
    private final R57OpenedVisit openedVisit=new R57OpenedVisit();
    private long domNav,domGeneration,domCategoryEpoch;
    private String domUrl;
    private AlertDialog domDialog;
    private LinearLayout[] domToolBars;
    private Button domCancelButton;
    private boolean domLayoutPending,domScanLayout;
    // Consent is foreground-only, never persisted, and never substitutes for upload review.
    private boolean batchCaptureConfirmed;
    private String lastUploadDetails="";
    private long bulkCaptureStartMs,bulkCaptureDurationMs,bulkAuthorizationStartMs;
    private TextView status, dashboardState, dashboardCounts, dashboardLast;
    private LinearLayout dashboardHeader;
    private boolean currentProfileObserved;
    private ProvisionalUnitSnapshot currentVerifiedRoster;
    private String currentBulkSummary="";
    private boolean clearing;
    private long navigation;
    private long bulkFailureNavigation=-1;
    private boolean loaded;
    private boolean mainFrameLoadFailed;
    private String pendingTracker;
    private boolean checkingSheets;
    private boolean checkingUpdates;
    private boolean destroyed;
    private GuidedUnitCollection collection;
    private static final java.util.concurrent.ExecutorService CHECKPOINT_IO=java.util.concurrent.Executors.newSingleThreadExecutor();
    private boolean checkpointBusy,checkpointError;
    private long checkpointAction;
    private int savedCount,savedListCount;
    private byte[] lastSavedUnitHash;
    private boolean unitPublishDialog,unitSweepActive,unitSweepPublish;
    private final UnitBrowseSession unitBrowse=new UnitBrowseSession();
    private int unitSweepDirection,unitSweepSteps;
    private double unitSweepTop,unitSweepExtent;
    private String unitSweepNote="";
    private CategorySweepScope categorySweep;
    private boolean categorySweepPublish,categoryBrowseScanEnabled;
    private final java.util.Set<String> categoryBrowseVisits=new java.util.HashSet<>();
    private int categorySweepDirection,categorySweepSteps;
    private double categorySweepTop,categorySweepExtent;
    private long collectionGeneration;
    private boolean foreground;
    // Ephemeral candidate continuity only; never logged, persisted or exported.
    private String previousDetailPath;
    private String pendingUploadAccount;
    private ProvisionalUnitSnapshot pendingProvisional;
    private final java.util.Map<String,ProvisionalCategorySnapshot> categoryDrafts=new java.util.LinkedHashMap<>();
    private java.util.List<ProvisionalCategorySnapshot> pendingCategories;
    private boolean categoriesLoaded,categoryBusy,automaticCategories;
    private long passiveCategoryTicket,categorySignalEpoch;
    private boolean categorySignalArmed,categorySignalInstalled,categorySignalSuspended;
    private final Runnable categorySignalTick=()->pollCategoryWindowSignal();
    private enum CaptureMode { MANUAL, SYNC, PASSIVE, RENDERED_CATEGORY_SYNC, RENDERED_CATEGORY_UPLOAD }
    private ProvisionalUnitSnapshot lastDurableUnits;
    private String historicalUnitNote="";
    private long unitWriteEpoch;
    private long categoryEpoch;
    private static final java.util.concurrent.atomic.AtomicBoolean STORE_WORK=new java.util.concurrent.atomic.AtomicBoolean();
    static boolean tryAcquireBackgroundStorage(){return STORE_WORK.compareAndSet(false,true);}
    static void releaseBackgroundStorage(){STORE_WORK.set(false);}
    static <T> T withArchiveStorageLock(R164ArchiveLease.Work<T> work)throws java.io.IOException{
        return R164ArchiveLease.run(STORE_WORK,work);
    }
    private static final int AUTH_REQUEST=604, COMPANION_REQUEST=605, AI_EXPORT_REQUEST=606;
    private R210VerifiedExport pendingAiExport;
    private String pendingAiMarker;
    private boolean pendingLocalCaptureExport;
    private long pendingLocalCaptureNavigation=-1;
    private CompanionReference companionReference;
    private R63AbilityIndex abilityReference;
    private boolean companionBusy;
    private boolean companionCacheError;
    private static final String DRIVE_FILE="https://www.googleapis.com/auth/drive.file";

    static boolean trusted(Uri uri) {
        return uri != null && "https".equalsIgnoreCase(uri.getScheme())
            && "bfrevive.net".equalsIgnoreCase(uri.getHost())
            && (uri.getPort() == -1 || uri.getPort() == 443)
            && uri.getUserInfo() == null;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if(!STORE_WORK.get()){
            java.io.File[] abandoned=getCacheDir().listFiles((dir,name)->name.startsWith("bf-ai-export-")&&name.endsWith(".json"));
            if(abandoned!=null)for(java.io.File file:abandoned)file.delete();
        }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        dashboardHeader=new LinearLayout(this);
        dashboardHeader.setOrientation(LinearLayout.VERTICAL);
        dashboardHeader.setPadding(dp(12),dp(6),dp(12),dp(2));
        TextView title=new TextView(this);title.setText("BF Revived Sync");
        title.setTextSize(20);title.setTypeface(null,android.graphics.Typeface.BOLD);
        dashboardHeader.addView(title);
        dashboardState=new TextView(this);dashboardState.setTextSize(12);
        dashboardCounts=new TextView(this);dashboardCounts.setTextSize(14);
        dashboardLast=new TextView(this);dashboardLast.setTextSize(12);
        dashboardHeader.addView(dashboardState);dashboardHeader.addView(dashboardCounts);dashboardHeader.addView(dashboardLast);
        root.addView(dashboardHeader);
        status = new TextView(this);
        status.setPadding(dp(12),dp(4),dp(12),dp(4));
        status.setTextSize(13);status.setMaxLines(3);status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setText("Open My Summoner to sign in, then Sync All.");
        status.setOnClickListener(v->showDashboardText("Current status",status.getText().toString()));
        root.addView(status);
        LinearLayout syncBar=new LinearLayout(this);root.addView(syncBar);
        add(syncBar,SYNC_ALL_LABEL,this::syncAllCaptured);
        ((Button)syncBar.getChildAt(0)).setTextSize(18);
        syncBar.getChildAt(0).setMinimumHeight(dp(50));
        LinearLayout bar=new LinearLayout(this);root.addView(bar);
        add(bar,"My Summoner",()->{if(!clearing)web.loadUrl(HOME);});
        add(bar,"Collection",this::dashboardCollection);
        add(bar,"History",this::dashboardHistory);
        add(bar,"Settings",this::dashboardSettings);
        domToolBars=new LinearLayout[]{syncBar,bar};
        refreshDashboard();
        domCancelButton=new Button(this);domCancelButton.setText("Cancel scan");domCancelButton.setVisibility(android.view.View.GONE);
        domCancelButton.setOnClickListener(v->{if(bulkCapture.active())bulkCapture.fail("Bulk sync cancelled.");else cancelDomFlow();});root.addView(domCancelButton);
        web = new WebView(this);
        bulkCapture = new R73BulkCapture(web,CHECKPOINT_IO,new R73BulkCapture.Listener(){
            @Override public void complete(ProvisionalUnitSnapshot snapshot,String summary){
                BulkIntent intent=activeBulkIntent;activeBulkIntent=null;
                if(intent==BulkIntent.LOCAL_EXPORT)reviewLocalCapture(snapshot,summary);
                else if(intent==BulkIntent.SYNC)reviewBulk(snapshot,summary);
                else {setDomScanLayout(false);status.setText("Capture intent expired. Start again.");}
            }
            @Override public void stopped(String message){
                activeBulkIntent=null;
                setDomScanLayout(false);
                categorySignalSuspended=false;
                bulkFailureNavigation=navigation;
                if(!destroyed)status.setText(message);
            }
        });
        domHost=new R50DomUnitHost(this,web,new R50DomUnitHost.Listener(){
            public void progress(int saved,int expected){if(domCurrent())status.setText("Saving Units: "+saved+"/"+expected);}
            public void finished(java.io.File checkpoint,R50DomUnitSweep.Saved result,String changes){if(domCurrent())reviewDomResult(result,changes);else cancelDomFlow();}
            public void stopped(String code,java.io.File partialCheckpoint){
                if(!domFlow)return;endDomFlow();if(!destroyed)status.setText("Units scan stopped: "+code+". Private observations retained; use Scan page to retry or review a completed scan.");
            }
        });
        itemHost=new R52ItemHost(this,web,new R52ItemHost.Listener(){
            public void progress(int n,int total){if(itemCurrent())status.setText("Scanning item tab: "+n+"/"+total);}
            public void complete(ProvisionalCategorySnapshot snapshot){if(!itemCurrent()){cancelDomFlow();return;}String url=domUrl;boolean review=domReviewAfter;endDomFlow();categorySignalSuspended=true;if(review)keepCategory(snapshot,navigation,collectionGeneration,url,CaptureMode.RENDERED_CATEGORY_UPLOAD);else keepCategory(snapshot,navigation,collectionGeneration,url,CaptureMode.RENDERED_CATEGORY_SYNC);}
            public void stopped(String code){if(!domFlow)return;endDomFlow();if(!destroyed)status.setText("Item scan stopped: "+code+". Prior saved drafts retained.");}
        });
        web.setOnTouchListener((view,event)->{if(domFlow){cancelDomFlow();return false;}if(bulkCapture.active())bulkCapture.fail("Bulk sync cancelled by touch.");if(R54OpenedEvidence.allowed(web.getUrl()))passiveCategoryTicket++;if(R52ItemHost.allowedUrl(web.getUrl()))passiveCategoryTicket++;if(unitBrowse.cancelPending()){collectionGeneration++;categorySignalSuspended=false;updateCategoryWindowSignals();}if(unitSweepActive)stopUnitSweep("Unit scan stopped by touch. Saved observations retained.");if(categorySweep!=null)stopCategorySweep("Category scan stopped by touch. Saved observations retained.");return false;});
        web.setOnScrollChangeListener((view,x,y,oldX,oldY)->{if(x!=oldX||y!=oldY)schedulePassiveUnitWindow();});
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportMultipleWindows(false);
        s.setSaveFormData(false);
        WebView.setWebContentsDebuggingEnabled(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) return !trusted(request.getUrl());
                return route(request.getUrl());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) { return route(Uri.parse(url)); }
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                cancelDomFlow();
                stopBulkProbe();bulkCapture.pageStarted(url);unitBrowse.cancelPending();cancelCategorySweep();cancelUnitSweep();stopUnitWindowSignals(false);stopCategoryWindowSignals(false);categorySignalSuspended=false;
                navigation++; loaded=false; mainFrameLoadFailed=false; collectionGeneration++;openedVisit.observe(url,navigation,categoryEpoch);
                if(collectionPath(url)==null&&!R54OpenedEvidence.squad(url))detachCategories();
                checkCollectionRoute(url);
                if(!trusted(Uri.parse(url)))previousDetailPath=null;
            }
            @Override public void onPageFinished(WebView view, String url) {
                if (!clearing && !mainFrameLoadFailed && url.equals(view.getUrl()) && trusted(Uri.parse(url))) {
                    loaded=true;
                    CookieManager.getInstance().flush();
                    if(bulkCapture.active()){
                        bulkCapture.pageFinished(url);
                        return;
                    }
                    if(bulkCapture.rateLimited())status.setText("My Summoner is rate limiting requests. Wait for Retry-After.");
                    else if(bulkFailureNavigation!=navigation)
                        status.setText("Revived page loaded. Confirm login visually; account status unverified.");
                    scheduleCollectionCapture();schedulePassiveUnitWindow();updateUnitWindowSignals();updateCategoryWindowSignals();schedulePassiveCategoryCapture();
                }
            }
            @Override public void doUpdateVisitedHistory(WebView view,String url,boolean reload){
                cancelDomFlow();bulkCapture.history(url);openedVisit.observe(url,navigation,categoryEpoch);
                if(unitBrowse.cancelPending())collectionGeneration++;if(unitSweepActive)cancelUnitSweep();cancelCategorySweep();
                if(url.equals(web.getUrl())&&collectionPath(url)==null&&!R54OpenedEvidence.squad(url))detachCategories();
                if(url.equals(web.getUrl())){
                    categorySignalSuspended=false;
                    if(collection!=null)checkCollectionRoute(url);
                    if(loaded&&!bulkCapture.active()&&!bulkCapture.rateLimited()){scheduleCollectionCapture();schedulePassiveUnitWindow();updateUnitWindowSignals();updateCategoryWindowSignals();schedulePassiveCategoryCapture();}
                }
            }
            @Override public void onReceivedHttpError(WebView view,WebResourceRequest request,android.webkit.WebResourceResponse response){
                String path=request.getUrl().getEncodedPath();
                if(trusted(request.getUrl())&&path!=null&&path.startsWith("/companion/api/"))
                    bulkCapture.httpError(response.getStatusCode(),response.getResponseHeaders());
                if(bulkProbeActive&&trusted(request.getUrl())&&(response.getStatusCode()==429||response.getStatusCode()==401||response.getStatusCode()==403)){stopBulkProbe();status.setText("Bulk probe stopped by HTTP error. No automatic retry; respect server retry guidance.");}
                if(domFlow&&trusted(request.getUrl())&&response.getStatusCode()==429){cancelDomFlow();status.setText("Rate limited. Scan stopped; no automatic retry. Private observations retained.");}
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (!request.isForMainFrame()) return;
                mainFrameLoadFailed = true;
                loaded = false;
                bulkCapture.fail("Items did not load. Use Scan page or retry when connected.");
                cancelDomFlow();
                unitBrowse.cancelPending();
                cancelCategorySweep();
                cancelUnitSweep();
                navigation++;
                collectionGeneration++;
                if (collection != null) collection.fail(collectionPath(request.getUrl().toString()));
                status.setText("Page failed to load. Retry My Summoner or Browser.");
            }
        });
        restoreCompanion();
        web.loadUrl(HOME);
    }
    // Diagnostic only. No account values, raw responses, persistent state or Sheets writes.
    private void stopBulkProbe(){
        bulkProbeEpoch++;
        if(!bulkProbeActive)return;
        bulkProbeActive=false;
        if(web!=null&&!destroyed)web.evaluateJavascript("(function(){if(window.__bfR71BulkProbe)window.__bfR71BulkProbe.stop();})()",null);
    }
    private static final java.util.Set<String> BULK_KEYS=new java.util.HashSet<>(java.util.Arrays.asList(
        "profileSeen","boxSeen","stopped","profile","box","recognized","envelope","rows","columns","names","units","items","squads","tooLarge","unique","invalid","duplicates","fields","expected",
        "user_unit_id","unit_id","level","type","typing","rarity","locked","bb","sbb","bb_level","sbb_level","imps","sp","sphere_by_slot","spheres","elgif","elgif_id","omni","omni_boost","evolution",
        "missing","nulls","arrays","objects","numbers","strings","booleans","other","emptyArrays","emptyObjects","zero","emptyStrings","slotNulls","slotZero"));
    private static boolean safeBulkSummary(org.json.JSONObject o,int depth){
        if(depth>4||o.length()>64)return false;
        java.util.Iterator<String> keys=o.keys();
        while(keys.hasNext()){
            String k=keys.next();if(!BULK_KEYS.contains(k))return false;
            Object v=o.opt(k);
            if(v instanceof org.json.JSONObject){if(!safeBulkSummary((org.json.JSONObject)v,depth+1))return false;}
            else if(v instanceof Number){double d=((Number)v).doubleValue();if(Double.isNaN(d)||Double.isInfinite(d)||d<0||d>1000000||d!=Math.floor(d))return false;}
            else return false;
        }
        return true;
    }
    private void bulkProbe(){
        if(!foreground||!summonerPage()||domFlow||bulkCapture.active()||bulkCapture.rateLimited()||checkingSheets||categoryBusy||checkpointBusy||STORE_WORK.get())return;
        if(bulkProbeActive){
            final long epoch=++bulkProbeEpoch;bulkProbeActive=false;
            web.evaluateJavascript("(function(){return window.__bfR71BulkProbe?window.__bfR71BulkProbe.finish():null;})()",raw->{
                if(destroyed||!foreground||epoch!=bulkProbeEpoch||!summonerPage())return;
                try{
                    if(raw==null||raw.length()>32768)throw new IllegalArgumentException();
                    org.json.JSONObject o=new org.json.JSONObject(raw);
                    if(!safeBulkSummary(o,0))throw new IllegalArgumentException();
                    android.widget.ScrollView scroll=new android.widget.ScrollView(this);TextView body=new TextView(this);
                    body.setText("Candidate response schema only. No ownership or completeness assertion. Compare row count with rendered Units. A zero observation may mean cached data or an unsupported path/parser.\n\n"+o.toString(2));scroll.addView(body);
                    new AlertDialog.Builder(this).setTitle("Bulk probe — local counts").setView(scroll).setPositiveButton("Close",null).show();
                }catch(org.json.JSONException|RuntimeException e){status.setText("No safe bulk evidence available. Existing DOM sync unchanged.");}
            });return;
        }
        final String script;try{script=collectionScript("r71_bulk_probe.js");}catch(java.io.IOException e){status.setText("Bulk probe asset unavailable.");return;}
        final long epoch=++bulkProbeEpoch;bulkProbeActive=true;
        web.evaluateJavascript(script,raw->{
            if(destroyed||!foreground||epoch!=bulkProbeEpoch||!bulkProbeActive)return;
            if(!"1".equals(raw)){stopBulkProbe();status.setText("Bulk probe unavailable.");return;}
            status.setText("Bulk probe active for up to 3 minutes. Open Items or Units normally; tap Bulk probe again for local counts.");
        });
    }
    private void add(LinearLayout bar, String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);b.setTextSize(12);b.setPadding(dp(2),0,dp(2),0);
        b.setOnClickListener(v -> dispatchAction(text,action));
        bar.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
    }
    private void dispatchAction(String text,Runnable action){
            if(SYNC_ALL_LABEL.equals(text)){action.run();return;}
            if(domFlow){cancelDomFlow();return;}
            if(unitBrowse.cancelPending()){collectionGeneration++;categorySignalSuspended=false;updateCategoryWindowSignals();}
            boolean scanPage=SCAN_PAGE_LABEL.equals(text);
            if(unitSweepActive){
                if(scanPage&&!unitSweepPublish){
                    unitSweepPublish=true;
                    status.setText("Finishing the current Units page scan for review.");
                }else stopUnitSweep("Unit scan cancelled. Saved observations retained.");
                return;
            }
            if(categorySweep!=null){
                if(scanPage&&!categorySweepPublish){
                    categorySweepPublish=true;
                    status.setText("Finishing the current category page scan for review.");
                }else stopCategorySweep("Category scan cancelled. Saved observations retained.");
                return;
            }
            action.run();
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private void showDashboardText(String title,String value){
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        TextView body=new TextView(this);body.setPadding(dp(20),dp(12),dp(20),dp(12));body.setText(value);scroll.addView(body);
        new AlertDialog.Builder(this).setTitle(title).setView(scroll).setPositiveButton("Close",null).show();
    }
    private void dashboardMenu(String title,String[] names,Runnable... actions){
        if(checkingSheets||STORE_WORK.get()||bulkCapture.active()||domFlow){status.setText("Sync or scan in progress.");return;}
        new AlertDialog.Builder(this).setTitle(title).setItems(names,(d,i)->dispatchAction(names[i],actions[i])).setNegativeButton("Close",null).show();
    }
    private void dashboardCollection(){
        dashboardMenu("Collection",new String[]{"Current verified roster","Capture profile locally","Export AI inventory","Current and historical spreadsheet roster","Historical synced roster","Open synced equipment","Last bulk coverage","Guided collection","Unit ability reference","Public item catalog"},
            this::showCurrentRoster,()->startBulkCapture(true),this::prepareAiExport,this::openMaterializedRoster,this::openManagedRoster,this::openManagedEquipment,this::showBulkCoverage,this::collectionMenu,this::openAbilityReference,this::openPublicCatalog);
    }
    private void prepareAiExport(){prepareAiExport(false);}
    private void prepareChangeExport(){prepareAiExport(true);}
    private void prepareAiExport(boolean changeReport){
        final String target=getPreferences(MODE_PRIVATE).getString("approved_tracker","");
        final String marker=getPreferences(MODE_PRIVATE).getString("r87_roster_marker","");
        if(!BULK_TRACKER.equals(target)||marker.isEmpty()){
            status.setText("Run Sync All to save a verified inventory before exporting.");
            return;
        }
        if(pendingAiExport!=null||!STORE_WORK.compareAndSet(false,true))return;
        status.setText(changeReport?"Preparing a historical verified change report...":"Preparing an AI inventory from saved observations...");
        new Thread(()->{
            R210VerifiedExport staged=null;
            try{
                staged=R210VerifiedExport.stage(getCacheDir(),changeReport,out->{
                    if(changeReport){
                        R87RosterCache roster=R87RosterCache.decode(ProvisionalCheckpointFile.verifiedRoster(getApplicationContext()).read());
                        if(!roster.approved(target,marker))throw new java.io.IOException("change export scope");
                        R192ChangeReceipt.export(ProvisionalCheckpointFile.changeReceipt(getApplicationContext()).read(),
                            ProvisionalCheckpointFile.changeJournal(getApplicationContext()).read(),target,roster.scope,out);
                    }else AiInventorySnapshot.write(ProvisionalCheckpointFile.bulkIndex(getApplicationContext()).read(),
                        ProvisionalCheckpointFile.verifiedRoster(getApplicationContext()).read(),target,marker,out);
                });
            }catch(java.io.IOException|RuntimeException unavailable){/* incomplete staging is discarded */}
            final R210VerifiedExport file=staged;
            runOnUiThread(()->{
                STORE_WORK.set(false);
                if(file==null||destroyed||!foreground||!target.equals(getPreferences(MODE_PRIVATE).getString("approved_tracker",""))||!marker.equals(getPreferences(MODE_PRIVATE).getString("r87_roster_marker",""))){
                    if(file!=null)file.discard();
                    if(!destroyed)status.setText(changeReport?"No bound change report for this account. Sync All may establish a new verified report.":"The verified local inventory is unavailable. Run Sync All and retry.");
                    return;
                }
                pendingAiExport=file;
                pendingAiMarker=marker;
                pendingLocalCaptureExport=false;pendingLocalCaptureNavigation=-1;
                Intent destination=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/json").putExtra(Intent.EXTRA_TITLE,changeReport?"BF Revived verified changes.json":"BF Revived inventory.json");
                status.setText(changeReport?"Choose a private destination for your historical change report.":"Choose where to save your private inventory JSON.");
                try{startActivityForResult(destination,AI_EXPORT_REQUEST);}
                catch(android.content.ActivityNotFoundException unavailable){
                    discardAiExport();
                    status.setText("No document picker is available to save the export.");
                }
            });
        },"ai-export-prepare").start();
    }

    /** Explicit local capture is independent of tracker approval and one-click upload consent. */
    private void reviewLocalCapture(ProvisionalUnitSnapshot snapshot,String summary){
        setDomScanLayout(false);
        if(destroyed||!foreground||clearing||!summonerPage()||!R73BulkCapture.ITEMS.equals(web.getUrl())||
            bulkCapture.rateLimited()||checkingSheets||STORE_WORK.get()||!snapshot.completeBulk())return;
        final long ticket=navigation;
        status.setText("Local profile ready for review. No Sheets upload.");
        showUnitConsent(new AlertDialog.Builder(this).setTitle("Review local profile")
            .setMessage(summary+"\n\nOnly observed fields will be saved. This capture does not contact Sheets or confirm a spreadsheet publication.")
            .setNegativeButton("Cancel",null).setPositiveButton("Save local JSON",(d,w)->prepareLocalCaptureExport(snapshot,ticket)));
    }
    private void prepareLocalCaptureExport(ProvisionalUnitSnapshot snapshot,long ticket){
        if(destroyed||!foreground||clearing||ticket!=navigation||!R73BulkCapture.ITEMS.equals(web.getUrl())||
            checkingSheets||pendingAiExport!=null||!STORE_WORK.compareAndSet(false,true))return;
        status.setText("Preparing private local capture...");
        new Thread(()->{
            R210VerifiedExport staged=null;
            try{staged=R211CaptureExport.stage(getCacheDir(),snapshot);}
            catch(java.io.IOException|RuntimeException unavailable){/* staging discarded by verifier */}
            final R210VerifiedExport file=staged;
            runOnUiThread(()->{
                STORE_WORK.set(false);
                if(file==null||destroyed||!foreground||clearing||ticket!=navigation||!R73BulkCapture.ITEMS.equals(web.getUrl())){
                    if(file!=null)file.discard();
                    if(!destroyed)status.setText("Local capture export unavailable. Capture again.");return;
                }
                pendingAiExport=file;pendingAiMarker=null;pendingLocalCaptureExport=true;pendingLocalCaptureNavigation=ticket;
                Intent destination=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/json").putExtra(Intent.EXTRA_TITLE,"BF Revived profile capture.json");
                status.setText("Choose where to save your private provisional capture.");
                try{startActivityForResult(destination,AI_EXPORT_REQUEST);}
                catch(android.content.ActivityNotFoundException unavailable){discardAiExport();status.setText("No document picker is available to save the export.");}
            });
        },"local-capture-export-prepare").start();
    }
    private void finishAiExport(Uri destination){
        final R210VerifiedExport file=pendingAiExport;
        final String marker=pendingAiMarker;
        final boolean local=pendingLocalCaptureExport;
        final long localTicket=pendingLocalCaptureNavigation;
        pendingAiExport=null;pendingAiMarker=null;pendingLocalCaptureExport=false;pendingLocalCaptureNavigation=-1;
        if(file==null){if(destination!=null)status.setText("The prepared export expired. Open the export again.");return;}
        final String label=local?"Local profile capture":file.changes?"Verified change report":"AI inventory";
        if(destination==null){file.discard();status.setText(label+" export canceled.");return;}
        boolean invalid=local?(destroyed||clearing||localTicket!=navigation||!R73BulkCapture.ITEMS.equals(web.getUrl())):
            (marker==null||!BULK_TRACKER.equals(getPreferences(MODE_PRIVATE).getString("approved_tracker",""))||!marker.equals(getPreferences(MODE_PRIVATE).getString("r87_roster_marker","")));
        if(invalid||!"content".equals(destination.getScheme())||!STORE_WORK.compareAndSet(false,true)){
            file.discard();status.setText(local?"Local capture expired or destination unavailable. Capture again.":"The saved inventory changed. Open the export again.");return;
        }
        status.setText("Saving and independently verifying "+label+" JSON...");
        new Thread(()->{
            boolean saved=false;
            try{
                file.save(new R163ArchiveExport.Destination(){
                    public java.io.OutputStream openWrite()throws java.io.IOException{return getContentResolver().openOutputStream(destination,"wt");}
                    public java.io.InputStream openRead()throws java.io.IOException{return getContentResolver().openInputStream(destination);}
                });
                saved=true;
            }catch(java.io.IOException|RuntimeException unavailable){saved=false;}
            finally{file.discard();}
            final boolean complete=saved;
            runOnUiThread(()->{
                STORE_WORK.set(false);
                if(!destroyed)status.setText(complete?label+" JSON saved. Exact SHA-256 readback verified. "+(local?"Provisional observations; no Sheets publication.":"Historical data, not current game freshness."):label+" save/readback failed. Selected file may be incomplete or unverified. Retry export.");
            });
        },"ai-export-save").start();
    }

    private void discardAiExport(){
        if(pendingAiExport!=null)pendingAiExport.discard();
        pendingAiExport=null;
        pendingAiMarker=null;pendingLocalCaptureExport=false;pendingLocalCaptureNavigation=-1;
    }

    private void showCurrentRoster(){
        if(currentVerifiedRoster==null){
            if(!STORE_WORK.compareAndSet(false,true))return;
            final String target=getPreferences(MODE_PRIVATE).getString("approved_tracker","");
            final String marker=getPreferences(MODE_PRIVATE).getString("r87_roster_marker","");
            if(!BULK_TRACKER.equals(target)||marker.isEmpty()){STORE_WORK.set(false);showDashboardText("Current roster","No saved verified roster. Use Sync All.");return;}
            new Thread(()->{
                R87RosterCache saved=null;
                try{R87RosterCache candidate=R87RosterCache.decode(ProvisionalCheckpointFile.verifiedRoster(getApplicationContext()).read());if(candidate.approved(target,marker))saved=candidate;}
                catch(java.io.IOException|RuntimeException ignored){}
                final R87RosterCache result=saved;
                runOnUiThread(()->{STORE_WORK.set(false);if(destroyed||clearing||!foreground)return;
                    if(result==null||!result.approved(getPreferences(MODE_PRIVATE).getString("approved_tracker",""),getPreferences(MODE_PRIVATE).getString("r87_roster_marker",""))){showDashboardText("Current roster","Saved roster unavailable or invalid. Use Sync All.");return;}
                    displayRoster(result.rows(),result.at,true);
                });
            },"verified-roster-read").start();return;
        }
        displayRoster(R86Roster.rows(currentVerifiedRoster),Long.parseLong(currentVerifiedRoster.rows().get(0).get(3)),false);
    }
    private void displayRoster(final java.util.List<String> entries,long at,boolean saved){
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(12),dp(8),dp(12),dp(8));
        TextView count=new TextView(this);count.setText(entries.size()+" copies at last verified capture\n"+android.text.format.DateFormat.getDateFormat(this).format(new java.util.Date(at))+" "+android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(at))+(saved?"\nSaved snapshot; not a new sign-in or live capture.":""));panel.addView(count);
        android.widget.EditText search=new android.widget.EditText(this);search.setSingleLine(true);search.setHint("Filter name, copy ID, unit ID or boost");panel.addView(search);
        android.widget.ListView list=new android.widget.ListView(this);
        android.widget.ArrayAdapter<String> adapter=new android.widget.ArrayAdapter<>(this,android.R.layout.simple_list_item_1,new java.util.ArrayList<>(entries));
        list.setAdapter(adapter);panel.addView(list,new LinearLayout.LayoutParams(-1,dp(360)));
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){adapter.getFilter().filter(s);}
            public void afterTextChanged(android.text.Editable s){}
        });
        new AlertDialog.Builder(this).setTitle("Current verified roster").setView(panel).setPositiveButton("Close",null).show();
    }
    private void showBulkCoverage(){
        showDashboardText("Last bulk coverage",getPreferences(MODE_PRIVATE).getString("bulk_last_coverage","No bulk coverage captured yet."));
    }
    private void showLastUpload(){
        showDashboardText("Last upload result",lastUploadDetails.isEmpty()?getPreferences(MODE_PRIVATE).getString("bulk_last_progress","No upload result in this session."):lastUploadDetails);
    }
    private void dashboardHistory(){
        dashboardMenu("History",new String[]{"Last upload result","Export verified changes","Last bulk coverage","Open synced roster","Open synced equipment","Saved categories"},
            this::showLastUpload,this::prepareChangeExport,this::showBulkCoverage,this::openManagedRoster,this::openManagedEquipment,this::categoryMenu);
    }
    private void dashboardSettings(){
        dashboardMenu("Settings",new String[]{"Check Sheets","AI spreadsheet publication","Disable one-click Sync All","Clear session","Advanced","Diagnostics","Recovery","Updates"},
            this::chooseTracker,this::chooseAiPublication,()->{getPreferences(MODE_PRIVATE).edit().remove("bulk_one_click").apply();status.setText("One-click disabled. Sync All will ask for review.");refreshDashboard();},
            this::confirmClear,this::dashboardAdvanced,this::dashboardDiagnostics,this::dashboardRecovery,this::checkUpdates);
    }
    private void chooseAiPublication(){
        boolean enabled=getPreferences(MODE_PRIVATE).getBoolean("foreground_ai_publication",false);
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("AI spreadsheet publication")
            .setMessage(enabled?"Sync All publishes AI tables to the approved, configured workbook.":
                "Enable only for an approved workbook configured with a managed AI pointer. Sync All will publish verified inventory to its managed AI tabs.")
            .setNegativeButton("Cancel",null).setPositiveButton(enabled?"Disable":"Enable on Sync All",(d,w)->{
                getPreferences(MODE_PRIVATE).edit().putBoolean("foreground_ai_publication",!enabled).apply();
                if(enabled)AiBackgroundPublication.disable(getApplicationContext());
            });
        if(enabled)dialog.setNeutralButton("Background retry",(d,w)->chooseAiBackground());
        dialog.show();
    }
    private void chooseAiBackground(){
        Context context=getApplicationContext();
        String tracker=getPreferences(MODE_PRIVATE).getString("approved_tracker","");
        if(!BULK_TRACKER.equals(tracker)){status.setText("Use Check Sheets to approve the designated tracker first.");return;}
        boolean enabled=AiBackgroundPublication.enabled(context,tracker);
        new AlertDialog.Builder(this).setTitle("Background AI upload retry")
            .setMessage("Retry an interrupted verified upload when connected and Google authorization is already available. My Summoner capture and sign-in happen through Sync All.")
            .setNegativeButton("Cancel",null).setPositiveButton(enabled?"Disable":"Enable retries",(d,w)->{
                if(enabled)AiBackgroundPublication.disable(context);
                else AiBackgroundPublication.enable(context,tracker);
            }).show();
    }
    private void dashboardAdvanced(){
        dashboardMenu("Advanced",new String[]{"Browser","Capture units",SCAN_PAGE_LABEL,"Capture category","Saved categories","Guided collection"},
            ()->openExternal(Uri.parse(HOME)),this::captureUnits,this::syncRenderedPage,this::captureCategory,this::categoryMenu,this::collectionMenu);
    }
    private void dashboardDiagnostics(){
        dashboardMenu("Diagnostics",new String[]{"Inspect page","Bulk probe","Last bulk coverage","Last upload result"},
            this::inspectPage,this::bulkProbe,this::showBulkCoverage,this::showLastUpload);
    }
    private void dashboardRecovery(){
        dashboardMenu("Recovery",new String[]{"Upload saved","Upload batch","Saved categories","Archive tracker (read-only)"},
            this::chooseSavedAccount,this::syncCategories,this::categoryMenu,this::openArchiveScreen);
    }
    private void openArchiveScreen(){
        if(checkingSheets||STORE_WORK.get()){status.setText("Finish the current operation before opening the read-only archive.");return;}
        // The explicit internal screen performs its own exact designated-file grant.
        // No stored access token or game session is passed between activities.
        startActivity(new Intent(this,ArchiveOnlyActivity.class));
    }
    private void refreshDashboard(){
        android.content.SharedPreferences prefs=getPreferences(MODE_PRIVATE);
        dashboardState.setText((currentProfileObserved?"Profile observed in this session":"Sign-in not yet verified")+
            (BULK_TRACKER.equals(prefs.getString("approved_tracker",""))?" · Tracker approved":" · Tracker setup needed"));
        String counts=prefs.getString("r84_confirmed_counts","");
        dashboardCounts.setText(counts.isEmpty()?"Inventory counts: no confirmed R84 sync":counts);
        long last=prefs.getLong("r84_confirmed_at",0);
        dashboardLast.setText(last==0?"Last verified sync: —":"Last verified sync: "+android.text.format.DateFormat.getDateFormat(this).format(new java.util.Date(last))+" "+android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(last)));
    }
    private boolean route(Uri uri) {
        if (clearing) return true;
        if (trusted(uri)) return false;
        currentProfileObserved=false;refreshDashboard();
        bulkCapture.fail("Bulk sync stopped before external navigation.");
        stopBulkProbe();previousDetailPath=null; discardCollection(); detachCategories();
        if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null) {
            status.setText("External sign-in opens in browser. Browser session may not transfer to this app.");
            openExternal(uri);
        } else status.setText("Unsupported navigation blocked.");
        return true;
    }
    private void openExternal(Uri uri) {
        currentProfileObserved=false;refreshDashboard();
        bulkCapture.fail("Bulk sync stopped before external navigation.");stopBulkProbe();discardCollection(); detachCategories();
        try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); }
        catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(this, "No browser available", Toast.LENGTH_SHORT).show();
        }
    }
    private void revokeSavedRoster(){
        getPreferences(MODE_PRIVATE).edit().remove("r87_roster_marker").commit();
        GoogleSheetsTransport.clearBulkIndex();
        try{ProvisionalCheckpointFile.bulkIndex(getApplicationContext()).delete();}catch(java.io.IOException|RuntimeException ignored){}
        try{ProvisionalCheckpointFile.verifiedRoster(getApplicationContext()).delete();}
        catch(java.io.IOException|RuntimeException ignored){}
    }
    private void confirmClear() {
        if (clearing||checkingSheets||STORE_WORK.get()||categoryBusy) return;
        new AlertDialog.Builder(this).setTitle("Clear app session?")
            .setMessage("Removes this app's local website cookies, storage and saved provisional collection; does not log out your browser or game.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear", (d,w) -> {
                if(checkingSheets||!STORE_WORK.compareAndSet(false,true)){status.setText("Wait for the active upload to finish.");return;}
                try{
                GoogleSheetsTransport.clearBulkIndex();
                discardAiExport();
                currentProfileObserved=false;currentVerifiedRoster=null;currentBulkSummary="";lastUploadDetails="";
                revokeSavedRoster();
                clearAiPublicationSettings();
                }finally{STORE_WORK.set(false);}
                getPreferences(MODE_PRIVATE).edit().remove("bulk_last_progress").remove("bulk_one_click").remove("bulk_last_coverage").remove("r84_confirmed_counts").remove("r84_confirmed_at").apply();
                refreshDashboard();
                bulkCapture.stop();activeBulkIntent=null;stopBulkProbe();clearing = true; loaded=false; navigation++;if(domHost!=null)domHost.clearCheckpoints(); previousDetailPath=null; discardCollection(); deleteCategoryDrafts(); deleteCheckpoint();
                web.stopLoading();
                web.loadUrl("about:blank");
                web.clearHistory();
                web.clearCache(true);
                android.webkit.WebStorage.getInstance().deleteAllData();
                CookieManager.getInstance().removeAllCookies(ok -> {
                    CookieManager.getInstance().flush();
                    clearing = false;
                    status.setText("Local session cleared. Open My Summoner to sign in.");
                });
            }).show();
    }
    private void clearAiPublicationSettings(){
        Context context=getApplicationContext();
        getPreferences(MODE_PRIVATE).edit().remove("foreground_ai_publication").apply();
        AiBackgroundPublication.disable(context);
        try{ProvisionalCheckpointFile.changeJournal(context).delete();}catch(java.io.IOException ignored){}
        try{ProvisionalCheckpointFile.changeReceipt(context).delete();}catch(java.io.IOException ignored){}
        try{AiForegroundStage.clearPrivateState(context);}catch(java.io.IOException ignored){}
    }
    private boolean summonerPage() {
        Uri u=Uri.parse(web.getUrl()==null?"":web.getUrl());
        return !clearing && loaded && trusted(u) && u.getPath()!=null && u.getPath().startsWith("/my-summoner/");
    }
    private static String collectionPath(String url){
        if(url==null)return null;
        Uri u=Uri.parse(url);
        String p=u.getEncodedPath();
        return trusted(u)&&u.getEncodedQuery()==null&&u.getEncodedFragment()==null&&GuidedUnitCollection.validListPath(p)?p:null;
    }
    private void discardCollection(){
        cancelDomFlow();
        unitBrowse.cancelPending();cancelUnitSweep();stopUnitWindowSignals(true);historicalUnitNote="";lastSavedUnitHash=null;savedCount=0;savedListCount=0;lastDurableUnits=null;unitWriteEpoch++;
        collectionGeneration++;
        if(collection!=null)collection.cancel();
        collection=null;
    }
    private void checkCollectionRoute(String url){
        if(collection!=null&&collection.active()){
            String path=collectionPath(url);
            if(path==null||!collection.isList(path)&&!collection.isKnown(path)){collectionGeneration++;collection.pauseRenderedWindow();}
        }
    }
    private String collectionScript(String asset)throws java.io.IOException{
        try(java.io.InputStream in=getAssets().open(asset);java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
            byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>32768)throw new java.io.IOException("asset limit");out.write(b,0,n);}
            return new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8);
        }
    }
    private void collectionMenu(){collectionMenu(false);}
    private void collectionMenu(boolean syncAfterRestore){
        if(checkingSheets||STORE_WORK.get()||checkpointBusy)return;
        if(collection==null){
            if(!summonerPage()){status.setText("Open your Units inventory first.");return;}
            final String url=web.getUrl();final long ticket=navigation;
            new AlertDialog.Builder(this).setTitle("Start or resume guided collection?")
                .setMessage("Confirm you are using the same Revived account as any saved collection. Legacy drafts require an exact match; accumulated drafts require a shared route and matching labels on the same list. Rendered list rows are saved automatically as provisional observations, with catalog candidates when supported. Unit detail visits are optional. Sync All on Units can scroll the opened list in bounded foreground steps to collect overlapping rendered windows; touch the page or tap an app button to stop. No unit-detail requests, tab clicks or direct game API requests. Delete saved collection before switching accounts.")
                .setNegativeButton("Cancel",null).setNeutralButton("Delete saved",(d,w)->confirmDeleteCheckpoint()).setPositiveButton("Start / resume",(d,w)->{
                    if(ticket==navigation&&url.equals(web.getUrl()))scanCollectionList(false,false,false,syncAfterRestore);
                }).show();return;
        }
        final GuidedUnitCollection current=collection;
        new AlertDialog.Builder(this).setTitle("Guided collection — "+current.captured()+"/"+current.size())
            .setItems(new String[]{"Review results","Recheck current Units list","Retry current detail","Reload Units list","Open next uncaptured unit","Return to Units list","Discard collection"},(d,i)->{
                if(current!=collection)return;
                if(i==0)showCapturePreview(current.summary()+"\nSaved provisional details: "+savedCount+(checkpointError?" (latest save failed)":"") ,current.preview()+unitCompanionPreview(current));
                else if(i==1)scanCollectionList();
                else if(i==2)scheduleCollectionCapture();
                else if(i==3){
                    if((current.active()||current.windowPaused())&&summonerPage()&&current.isList(collectionPath(web.getUrl()))){web.reload();}
                    else status.setText("Return to the original Units list first.");
                }
                else if(i==4)scanCollectionList(true);
                else if(i==5){
                    if(current.active()&&summonerPage()&&current.isKnown(collectionPath(web.getUrl())))web.loadUrl("https://bfrevive.net"+current.listPath());
                    else status.setText("Open a known detail page first.");
                }
                else confirmDeleteCheckpoint();
            }).setNegativeButton("Close",null).show();
    }
    private long passiveWindowTicket;
    private long signalEpoch;
    private boolean signalArmed,signalInstalled;
    private final Runnable unitSignalTick=()->pollUnitWindowSignal();
    private boolean signalEligible(){
        return !domFlow&&web!=null&&!destroyed&&!unitSweepActive&&categorySweep==null&&foreground&&collection!=null&&(collection.active()||collection.windowPaused())&&summonerPage()&&collection.isList(collectionPath(web.getUrl()));
    }
    private void stopUnitWindowSignals(boolean disconnect){
        signalEpoch++;signalArmed=false;
        if(web==null)return;web.removeCallbacks(unitSignalTick);
        boolean installed=signalInstalled;signalInstalled=false;
        if(disconnect&&installed&&!destroyed&&summonerPage())try{web.evaluateJavascript(collectionScript("unit_window_signal.js").replace("false /* R40_STOP */","true"),null);}catch(java.io.IOException|RuntimeException ignored){}
    }
    private void updateUnitWindowSignals(){
        if(!signalEligible()){stopUnitWindowSignals(true);return;}
        if(!signalArmed){signalArmed=true;web.postDelayed(unitSignalTick,1200);}
    }
    private void pollUnitWindowSignal(){
        signalArmed=false;
        if(!signalEligible()){stopUnitWindowSignals(true);return;}
        if(unitPublishDialog||categoryBusy||checkingSheets||STORE_WORK.get()||checkpointBusy){updateUnitWindowSignals();return;}
        final long epoch=signalEpoch,nav=navigation,gen=collectionGeneration;
        final String url=web.getUrl(),script;
        try{script=collectionScript("unit_window_signal.js");}catch(java.io.IOException e){stopUnitWindowSignals(true);return;}
        signalInstalled=true;
        web.evaluateJavascript(script,raw->{
            if(epoch!=signalEpoch||destroyed)return;
            if(signalEligible()&&nav==navigation&&gen==collectionGeneration&&url.equals(web.getUrl())&&!unitPublishDialog&&"1".equals(raw))schedulePassiveUnitWindow();
            updateUnitWindowSignals();
        });
    }
    private void showUnitConsent(AlertDialog.Builder builder){
        unitPublishDialog=true;AlertDialog dialog=builder.create();
        dialog.setOnDismissListener(d->{unitPublishDialog=false;categorySignalSuspended=false;updateUnitWindowSignals();updateCategoryWindowSignals();});dialog.show();
    }
    /** Only observes the currently rendered DOM following ordinary owner navigation/scroll.
     * No scroll commands, clicks, reloads, background loops or extra network requests. */
    private void schedulePassiveUnitWindow(){
        final GuidedUnitCollection current=collection;
        if(domFlow||categorySweep!=null||unitSweepActive||unitPublishDialog||current==null||(!current.active()&&!current.windowPaused())||destroyed||!foreground||!summonerPage()||!current.isList(collectionPath(web.getUrl())))return;
        final long passive=++passiveWindowTicket,nav=navigation,gen=collectionGeneration;
        final String url=web.getUrl();
        web.postDelayed(()->{
            if(domFlow||categorySweep!=null||unitSweepActive||passive!=passiveWindowTicket||unitPublishDialog||destroyed||!foreground||categoryBusy||checkingSheets||STORE_WORK.get()||checkpointBusy||nav!=navigation||gen!=collectionGeneration||collection!=current||(!current.active()&&!current.windowPaused())||!summonerPage()||!url.equals(web.getUrl()))return;
            if(categoryBrowseScanEnabled&&unitBrowse.claim())scanCollectionList(false,false,false,false,true);
            else scanCollectionList(false,false);
        },850);
    }
    private java.util.List<GuidedUnitCollection.ListIdentity> candidateListIdentities(org.json.JSONObject obj,int count){
        java.util.List<GuidedUnitCollection.ListIdentity> result=new java.util.ArrayList<>();org.json.JSONArray all=obj.optJSONArray("candidateEvidence");
        for(int i=0;i<count;i++){
            GuidedUnitCollection.ListIdentity identity=null;
            if(all!=null&&all.length()==count)try{
                org.json.JSONObject item=all.getJSONObject(i);Object id=item.get("publicId"),ambiguous=item.get("ambiguous");org.json.JSONArray labels=item.getJSONArray("altLabels");
                if(id instanceof String&&ambiguous instanceof Boolean&&labels.length()<=8){
                    java.util.List<String> alts=new java.util.ArrayList<>();boolean valid=true;
                    for(int j=0;j<labels.length();j++){Object label=labels.get(j);if(!(label instanceof String)||((String)label).length()>256){valid=false;break;}alts.add((String)label);}
                    if(valid)identity=GuidedUnitCollection.resolveListIdentity((String)id,alts,(Boolean)ambiguous,companionReference);
                }
            }catch(org.json.JSONException|IllegalArgumentException ignored){}
            result.add(identity);
        }return result;
    }
    private void scanCollectionList(){scanCollectionList(false,false);}
    private void scanCollectionList(boolean openNext){scanCollectionList(openNext,false);}
    private void scanCollectionList(boolean openNext,boolean upload){scanCollectionList(openNext,upload,false);}
    private void scanCollectionList(boolean openNext,boolean upload,boolean all){scanCollectionList(openNext,upload,all,false);}
    private void scanCollectionList(boolean openNext,boolean upload,boolean all,boolean syncAfterRestore){scanCollectionList(openNext,upload,all,syncAfterRestore,false);}
    private void scanCollectionList(boolean openNext,boolean upload,boolean all,boolean syncAfterRestore,boolean browse){
        if(browse&&(!unitBrowse.pending()||!categoryBrowseScanEnabled||!categoriesLoaded))return;
        if(domFlow||destroyed||!foreground||!summonerPage()||unitPublishDialog||categoryBusy||checkingSheets||STORE_WORK.get()||checkpointBusy){if(browse)unitBrowse.cancelPending();if(unitSweepActive)stopUnitSweep("Unit scan interrupted. Saved observations retained.");return;}
        final String url=web.getUrl(),path=collectionPath(url);
        final GuidedUnitCollection current=collection;
        if(upload&&current==null){collectionMenu(true);return;}
        if(path==null||current!=null&&(!current.isList(path)||!current.active()&&!current.windowPaused())){if(browse)unitBrowse.cancelPending();status.setText("Return to the original Units list. Saved observations are retained.");return;}
        final long ticket=navigation,gen=++collectionGeneration;
        final String script;
        try{script=collectionScript("unit_capture.js").replace("false /* R14_COLLECT_PATHS */","true");}
        catch(java.io.IOException e){if(browse){unitBrowse.cancelPending();categorySignalSuspended=false;updateCategoryWindowSignals();}status.setText("Collection unavailable.");return;}
        web.evaluateJavascript(script,raw->{
            if(destroyed||!foreground||ticket!=navigation||gen!=collectionGeneration||!summonerPage()||!url.equals(web.getUrl())||current!=collection||browse&&!unitBrowse.pending())return;
            try{
                if(raw==null||raw.length()>3200000)throw new org.json.JSONException("size");
                org.json.JSONObject obj=new org.json.JSONObject(raw);
                if(obj.getInt("version")!=1||!"list".equals(obj.getString("kind")))throw new org.json.JSONException("not list");
                org.json.JSONArray rows=obj.getJSONArray("rows"),routes=obj.getJSONArray("candidatePaths");
                int count=rows.length();
                if(count<1||count>2500||routes.length()!=count||obj.getInt("linked")!=count||obj.getInt("distinctTargets")!=count||obj.getInt("unlabeled")!=0)throw new org.json.JSONException("manifest");
                java.util.List<String> paths=new java.util.ArrayList<>(),labels=new java.util.ArrayList<>();
                for(int i=0;i<count;i++){paths.add(routes.getString(i));labels.add(rows.getString(i));}
                if(current==null){restoreOrStart(new GuidedUnitCollection(path,paths,labels),ticket,gen,url,syncAfterRestore,browse);return;}
                if(!current.accumulateObservedWindow(path,paths,labels,candidateListIdentities(obj,count),System.currentTimeMillis())){if(browse){unitBrowse.cancelPending();categorySignalSuspended=false;updateCategoryWindowSignals();}if(unitSweepActive){stopUnitSweep("Unit scan paused: matching route and label required. Saved observations retained.");return;}status.setText(collectionStatus(current)+" Matching route/label and nonconflicting catalog evidence required; saved data retained.");updateUnitWindowSignals();return;}
                status.setText(collectionStatus(collection));updateUnitWindowSignals();
                if(!upload&&!browse)saveCheckpoint(current);
                if((upload||browse)&&current!=null&&current.active()){
                    if(all||browse){
                        if(!unitSweepActive){if(browse&&!unitBrowse.beginSweep())return;unitSweepPublish=!browse;unitSweepActive=true;unitSweepDirection=-1;unitSweepSteps=0;unitSweepTop=-1;unitSweepExtent=-1;unitSweepNote="";passiveWindowTicket++;passiveCategoryTicket++;categorySignalSuspended=true;stopUnitWindowSignals(true);stopCategoryWindowSignals(true);}
                        persistSweepWindow(current,ticket,gen,url,script,raw);return;
                    }
                    persistBeforeUnitUpload(current,ticket,gen,url,false);return;
                }
                if(openNext&&current!=null&&current.active()){
                    if(!current.exactWindow()){status.setText("Collection paused; matching rendered window required.");return;}
                    String next=current.nextPath();
                    if(next==null)status.setText("Current window details collected. Other windows and ownership remain unverified.");
                    else if(current.isKnown(next)&&GuidedUnitCollection.validListPath(next))web.loadUrl("https://bfrevive.net"+next);
                }
            }catch(org.json.JSONException|IllegalArgumentException e){
                if(browse){unitBrowse.cancelPending();categorySignalSuspended=false;updateCategoryWindowSignals();}if(current!=null)current.pauseRenderedWindow();
                if(unitSweepActive){stopUnitSweep("Unit scan paused: visible route manifest unsupported. Prior observations retained.");return;}updateUnitWindowSignals();
                status.setText("No supported unique route manifest. Collection paused; prior saved observations retained. Recheck the original Units list.");
            }
        });
    }
    /** Sequential foreground scroll: each step starts from an independently validated rendered manifest.
     * No background task, tab clicks, navigation, direct network calls or hidden data.
     * A normal website scroll can cause ordinary lazy loading; growing extent stops this sweep.
     * Bound is not a completeness assertion. */
    private void cancelUnitSweep(){if(unitSweepActive){unitSweepActive=false;unitSweepPublish=false;unitSweepNote="";collectionGeneration++;}}
    private void stopUnitSweep(String why){
        cancelUnitSweep();categorySignalSuspended=false;status.setText(why);updateUnitWindowSignals();updateCategoryWindowSignals();
    }
    private boolean validUnitSweep(GuidedUnitCollection current,long ticket,long gen,String url){
        return unitSweepActive&&!destroyed&&foreground&&current==collection&&current.active()&&ticket==navigation&&gen==collectionGeneration&&summonerPage()&&url.equals(web.getUrl())&&!unitPublishDialog&&!categoryBusy&&!checkingSheets&&!STORE_WORK.get()&&!checkpointBusy;
    }
    private void finishUnitSweep(GuidedUnitCollection current,long ticket,long gen,String url,String note){
        if(!validUnitSweep(current,ticket,gen,url))return;
        boolean publish=unitSweepPublish;unitSweepActive=false;unitSweepPublish=false;unitSweepNote=note;
        if(publish){persistBeforeUnitUpload(current,ticket,gen,url,true);return;}
        categorySignalSuspended=false;status.setText(note+" Observations saved locally. Use Scan page to review the Units page.");updateUnitWindowSignals();updateCategoryWindowSignals();
    }
    /** A single in-flight sweep checkpoint. Do not move until the exact bytes
     * have passed AtomicFile readback. Cancellation never resumes scrolling. */
    private void persistSweepWindow(GuidedUnitCollection current,long ticket,long gen,String url,String capture,String raw){
        if(!validUnitSweep(current,ticket,gen,url)){if(unitSweepActive)stopUnitSweep("Unit scan interrupted before save.");return;}
        final byte[] bytes,hash;
        final int count=current.captured(),listCount=current.listObservations();
        final ProvisionalUnitSnapshot ready;
        try{bytes=current.checkpoint();hash=EvidenceStore.hash(bytes);ready=current.provisionalInventorySnapshot();}
        catch(java.io.IOException|RuntimeException e){checkpointError=true;stopUnitSweep("Unit window could not be prepared. Prior saved observations retained.");return;}
        checkpointBusy=true;
        final long action=++checkpointAction,write=++unitWriteEpoch;
        lastDurableUnits=null;
        final ProvisionalCheckpointFile disk=new ProvisionalCheckpointFile(getApplicationContext());
        status.setText("Saving Units window — "+listCount+" observed candidates. Touch to stop.");
        CHECKPOINT_IO.execute(()->{
            boolean ok=false;try{disk.write(bytes);ok=true;}catch(java.io.IOException|RuntimeException ignored){}
            final boolean saved=ok;
            runOnUiThread(()->{
                if(destroyed||action!=checkpointAction)return;
                checkpointBusy=false;
                if(collection!=current||write!=unitWriteEpoch)return;
                checkpointError=!saved;
                if(saved){savedCount=count;savedListCount=listCount;lastSavedUnitHash=hash;lastDurableUnits=ready;historicalUnitNote="";}
                if(!validUnitSweep(current,ticket,gen,url)){if(unitSweepActive)stopUnitSweep("Unit scan interrupted. Confirmed observations retained.");return;}
                if(!saved){stopUnitSweep("Unit checkpoint write/readback failed. Scan stopped; retry before continuing.");return;}
                try{
                    if(!java.util.Arrays.equals(hash,EvidenceStore.hash(current.checkpoint()))){
                        stopUnitSweep("Unit ledger changed during save. Recheck before continuing.");return;
                    }
                }catch(java.io.IOException|RuntimeException e){stopUnitSweep("Unit checkpoint recheck failed. Scan stopped.");return;}
                advanceUnitSweep(current,ticket,gen,url,capture,raw);
            });
        });
    }
    private void advanceUnitSweep(GuidedUnitCollection current,long ticket,long gen,String url,String capture,String raw){
        if(!validUnitSweep(current,ticket,gen,url)){if(unitSweepActive)stopUnitSweep("Unit scan interrupted. Saved observations retained.");return;}
        if(unitSweepSteps>=120||raw.length()>524288){finishUnitSweep(current,ticket,gen,url,"Automatic scroll bound reached; only observed windows included.");return;}
        final String step;
        try{step=collectionScript("unit_sweep.js").replace("-1 /* R44_DIRECTION */",Integer.toString(unitSweepDirection)).replace("-1 /* R44_TOP */",Double.toString(unitSweepTop)).replace("-1 /* R44_EXTENT */",Double.toString(unitSweepExtent));}
        catch(java.io.IOException e){finishUnitSweep(current,ticket,gen,url,"Scroll controller unavailable; only observed windows included.");return;}
        // Repeat the exact existing parser in the same JS evaluation before the local scroll.
        // This prevents movement on a stale or changed manifest.
        final String combined="(function(){if(location.href!=="+org.json.JSONObject.quote(url)+")return {kind:'STOP'};const c="+capture+";if(JSON.stringify(c)!==JSON.stringify(JSON.parse("+org.json.JSONObject.quote(raw)+")))return {kind:'STOP'};return "+step+";})()";
        status.setText("Scanning Units — "+current.listObservations()+" observed candidates, step "+unitSweepSteps+"/120. Touch to stop.");
        web.evaluateJavascript(combined,result->{
            if(!validUnitSweep(current,ticket,gen,url)){if(unitSweepActive)stopUnitSweep("Unit scan interrupted. Saved observations retained.");return;}
            try{
                if(result==null||result.length()>256)throw new org.json.JSONException("scroll result");
                org.json.JSONObject state=new org.json.JSONObject(result);String kind=state.getString("kind");
                if("END".equals(kind)||"LIMIT".equals(kind)){
                    finishUnitSweep(current,ticket,gen,url,"END".equals(kind)?"Opened Units list scroll boundary reached. Coverage and owned-copy identity remain unverified.":"No unique safe scroll container. Only currently observed windows included.");return;
                }
                if(!"TOP".equals(kind)&&!"MOVED".equals(kind))throw new org.json.JSONException("scroll stopped");
                double top=state.getDouble("top"),extent=state.getDouble("extent");
                if(!Double.isFinite(top)||!Double.isFinite(extent)||top<0||extent<0||top>extent+2||extent>10000000||("TOP".equals(kind)&&(unitSweepDirection!=-1||top>2)))throw new org.json.JSONException("scroll geometry");
                unitSweepTop=top;unitSweepExtent=extent;if("TOP".equals(kind))unitSweepDirection=1;else unitSweepSteps++;
                web.postDelayed(()->{
                    if(validUnitSweep(current,ticket,gen,url))scanCollectionList(false,true,true);
                    else if(unitSweepActive)stopUnitSweep("Unit scan interrupted. Saved observations retained.");
                },900);
            }catch(org.json.JSONException|RuntimeException e){stopUnitSweep("Unit scan stopped: rendered view or scroll geometry changed. Saved observations retained.");}
        });
    }
    /** Explicit current-page capture; never navigates, guesses fields or establishes identity. */
    private void detachCategories(){
        batchCaptureConfirmed=false;lastUploadDetails="";
        cancelDomFlow();
        unitBrowse.disable();cancelCategorySweep();cancelUnitSweep();stopCategoryWindowSignals(true);categorySignalSuspended=false;categoryEpoch++; passiveCategoryTicket++; categoriesLoaded=false; automaticCategories=false; categoryBrowseScanEnabled=false;categoryBrowseVisits.clear(); categoryDrafts.clear(); historicalUnitNote="";lastDurableUnits=null;unitWriteEpoch++;
    }
    private void companionMenu(){
        if(destroyed||companionBusy||checkingSheets||STORE_WORK.get())return;
        String state=companionReference==null?"No private reference loaded.":companionReference.size()+" private catalog entries loaded.";
        if(companionCacheError)state+=" Saved reference unreadable or not verified. Choose APK again or clear it.";
        new AlertDialog.Builder(this).setTitle("Companion reference").setMessage(state+"\nSelect your own BF Companion 5.6.110 APK in the Android file picker. The exact SHA256 is checked; only catalog metadata and reference ability descriptions are read, never installed or executed. Reference is saved in private no-backup storage and restored locally on restart. It is never sent to Sheets.")
            .setNegativeButton("Close",null).setNeutralButton("Clear reference",(d,w)->clearCompanion())
            .setPositiveButton("Choose APK",(d,w)->{
                if(companionBusy||checkingSheets||STORE_WORK.get())return;
                Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT);pick.addCategory(Intent.CATEGORY_OPENABLE);pick.setType("*/*");pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try{startActivityForResult(pick,COMPANION_REQUEST);}catch(android.content.ActivityNotFoundException e){status.setText("Android file picker unavailable.");}
            }).show();
    }
    private void importCompanion(Uri uri){
        if(destroyed||companionBusy||checkingSheets||STORE_WORK.get()||uri==null||!"content".equals(uri.getScheme()))return;
        companionBusy=true;status.setText("Verifying private Companion APK locally...");
        final android.content.Context ctx=getApplicationContext();
        CHECKPOINT_IO.execute(()->{
            CompanionReference loadedRef=null;
            final R63AbilityIndex[] loadedAbility={null};
            try(java.io.InputStream in=ctx.getContentResolver().openInputStream(uri)){
                if(in==null)throw new java.io.IOException("No input");
                loadedRef=CompanionReference.loadWithAbilities(in,ctx.getCacheDir(),(v,u,i,details)->{
                    CompanionReference ref=CompanionJson.decode(v,u,i);
                    R63AbilityIndex abilities=R63AbilityJson.decode(details,ref);
                    new CompanionCacheFile(ctx).write(CompanionCache.pack(v,u,i));
                    new CompanionCacheFile(ctx,true).write(details);loadedAbility[0]=abilities;
                    return ref;
                });
            }catch(java.io.IOException|RuntimeException ignored){}
            final CompanionReference result=loadedRef;
            runOnUiThread(()->{if(destroyed)return;companionBusy=false;
                if(result==null){companionCacheError=true;status.setText("Companion import or private save not verified; existing in-memory reference retained.");return;}
                companionCacheError=false;companionReference=result;abilityReference=loadedAbility[0];status.setText("Private Companion reference saved: "+result.size()+" entries and "+abilityReference.size()+" unit ability records. No tracker changes.");
            });
        });
    }
    private void restoreCompanion(){
        companionBusy=true;
        final CompanionCacheFile disk=new CompanionCacheFile(getApplicationContext());
        CHECKPOINT_IO.execute(()->{
            CompanionReference restored=null;boolean error=false;
            try{byte[] bytes=disk.read();if(bytes!=null)restored=CompanionCache.restore(bytes,CompanionJson::decode);}
            catch(java.io.IOException|RuntimeException e){error=true;}
            final CompanionReference ref=restored;final boolean failed=error;
            R63AbilityIndex ability=null;boolean abilityError=false;
            if(ref!=null)try{byte[] bytes=new CompanionCacheFile(getApplicationContext(),true).read();if(bytes!=null)ability=R63AbilityJson.decode(bytes,ref);}catch(java.io.IOException|RuntimeException e){abilityError=true;}
            final R63AbilityIndex restoredAbility=ability;final boolean failedAbility=abilityError;
            runOnUiThread(()->{if(destroyed)return;companionReference=ref;abilityReference=restoredAbility;companionCacheError=failed||failedAbility;companionBusy=false;});
        });
    }
    private void clearCompanion(){
        if(destroyed||companionBusy||checkingSheets||STORE_WORK.get())return;
        companionBusy=true;final CompanionCacheFile disk=new CompanionCacheFile(getApplicationContext());
        CHECKPOINT_IO.execute(()->{
            boolean ok=false;try{new CompanionCacheFile(getApplicationContext(),true).delete();disk.delete();ok=true;}catch(java.io.IOException|RuntimeException ignored){}
            final boolean deleted=ok;runOnUiThread(()->{if(destroyed)return;companionBusy=false;companionCacheError=!deleted;
                if(deleted){companionReference=null;abilityReference=null;}
                status.setText(deleted?"Private Companion reference cleared. Inventory drafts unchanged.":"Private reference deletion not verified.");
            });
        });
    }
    private String companionPreview(java.util.List<java.util.List<String>> rows){
        return companionReference==null?"":companionReference.preview(rows);
    }
    private String unitCompanionPreview(GuidedUnitCollection current){
        if(companionReference==null)return "";
        try{return companionPreview(current.provisionalInventorySnapshot().rows());}
        catch(java.io.IOException|RuntimeException e){return "\n\nReference preview needs a freshly rechecked collection list.";}
    }
    private void categoryMenu(){
        if(categoryBusy||checkingSheets||STORE_WORK.get()||!summonerPage())return;
        new AlertDialog.Builder(this).setTitle("Private provisional category drafts")
            .setItems(new String[]{"Resume / initialize drafts","Review saved drafts","Sync non-unit categories","Sync captured units only","Open public item catalog","Companion reference","Latest quantity evidence","Delete saved category drafts","Last upload result","Open synced roster","Sync opened + upload","Open synced equipment","Unit ability reference","Sync saved roster + categories","Disable one-click Sync All","Last bulk coverage"},(d,i)->{
                if(i==0)resumeCategories(false);
                else if(i==1){
                    if(!categoriesLoaded){resumeCategories(false);return;}
                    StringBuilder summary=new StringBuilder("Saved provisional categories: ");
                    for(ProvisionalCategorySnapshot c:categoryDrafts.values())summary.append("\n").append(c.draftKey()).append(": ").append(c.records).append(" observed rows");
                    new AlertDialog.Builder(this).setTitle("Private category drafts").setMessage(summary.toString()+"\nAccount identity is unverified.").setPositiveButton("Close",null).show();
                }else if(i==2)syncCategories();
                else if(i==3)scanCollectionList(false,true);
                else if(i==4)openPublicCatalog();
                else if(i==5)companionMenu();
                else if(i==6){
                    if(!categoriesLoaded){resumeCategories(false);return;}
                    android.widget.ScrollView scroll=new android.widget.ScrollView(this);
                    TextView review=new TextView(this);review.setText(QuantityEvidence.review(categoryDrafts.values()));scroll.addView(review);
                    new AlertDialog.Builder(this).setTitle("Latest recorded quantity evidence").setView(scroll).setPositiveButton("Close",null).show();
                }
                else if(i==9){openManagedRoster();}
                else if(i==10){syncOpenedAndReview();}
                else if(i==11){openManagedEquipment();}
                else if(i==12){openAbilityReference();}
                else if(i==13){syncSavedAll();}
                else if(i==14){
                    getPreferences(MODE_PRIVATE).edit().remove("bulk_one_click").apply();
                    status.setText("One-click disabled. Sync All will ask for review.");
                }
                else if(i==15){
                    new AlertDialog.Builder(this).setTitle("Last bulk coverage").setMessage(getPreferences(MODE_PRIVATE).getString("bulk_last_coverage","No bulk coverage captured yet.")).setPositiveButton("Close",null).show();
                }
                else if(i==8){
                    new AlertDialog.Builder(this).setTitle("Last upload result").setMessage(lastUploadDetails.isEmpty()?getPreferences(MODE_PRIVATE).getString("bulk_last_progress","No upload result in this session."):lastUploadDetails).setPositiveButton("Close",null).show();
                }
                else new AlertDialog.Builder(this).setTitle("Delete local category drafts?").setMessage("This clears only private provisional category observations, not game data or tracker history.").setNegativeButton("Cancel",null).setPositiveButton("Delete",(x,y)->deleteCategoryDrafts()).show();
            }).setNegativeButton("Close",null).show();
    }
    /** Open only the already approved tracker in a normal external browser. No OAuth token or game data is passed. */
    private void openMaterializedRoster(){
        if(!foreground||domFlow||categoryBusy||checkpointBusy||checkingSheets||STORE_WORK.get())return;
        if(!BULK_TRACKER.equals(getPreferences(MODE_PRIVATE).getString("approved_tracker",""))){status.setText("Approve the designated tracker first.");return;}
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://docs.google.com/spreadsheets/d/"+BULK_TRACKER+"/edit#gid="+R88Projection.ID)));}
        catch(android.content.ActivityNotFoundException e){status.setText("No browser available to open the tracker.");}
    }
    private void openManagedRoster(){
        if(!foreground||domFlow||categoryBusy||checkpointBusy||checkingSheets||STORE_WORK.get())return;
        String target=getPreferences(MODE_PRIVATE).getString("approved_tracker","");
        final String link;
        try{link=TrackerTarget.managedRosterUrl(target)+(BULK_TRACKER.equals(target)?"&range=O1":"");}catch(IllegalArgumentException e){status.setText("Approve the designated tracker with Check Sheets first.");return;}
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(link)));}
        catch(android.content.ActivityNotFoundException e){status.setText("No browser available to open the tracker.");}
    }
    private void openAbilityReference(){
        if(companionBusy||abilityReference==null){status.setText("Import your original pinned Companion APK from Companion reference to enable local ability lookup.");return;}
        final R63AbilityIndex ref=abilityReference;android.widget.EditText query=new android.widget.EditText(this);query.setSingleLine(true);query.setHint("Unit name");
        new AlertDialog.Builder(this).setTitle("Search private unit abilities").setView(query).setNegativeButton("Cancel",null).setPositiveButton("Search",(d,w)->{
            if(destroyed||ref!=abilityReference)return;android.widget.ScrollView scroll=new android.widget.ScrollView(this);TextView body=new TextView(this);body.setText(ref.lookup(query.getText().toString()));scroll.addView(body);
            new AlertDialog.Builder(this).setTitle("Reference abilities — not owned upgrades").setView(scroll).setPositiveButton("Close",null).show();
        }).show();
    }
    private void openManagedEquipment(){
        if(!foreground||domFlow||categoryBusy||checkpointBusy||checkingSheets||STORE_WORK.get())return;
        String target=getPreferences(MODE_PRIVATE).getString("approved_tracker","");
        final String link;
        try{link=TrackerTarget.managedEquipmentUrl(target)+(BULK_TRACKER.equals(target)?"&range=R1":"");}catch(IllegalArgumentException e){status.setText("Approve the designated tracker with Check Sheets first.");return;}
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(link)));}
        catch(android.content.ActivityNotFoundException e){status.setText("No browser available to open the tracker.");}
    }
    private void resumeCategories(boolean captureAfter){resumeCategories(captureAfter,false);}
    private void resumeCategories(boolean captureAfter,boolean syncAfter){resumeCategories(captureAfter,syncAfter,false);}
    private void resumeCategories(boolean captureAfter,boolean syncAfter,boolean syncOpenedAfter){resumeCategories(captureAfter,syncAfter,syncOpenedAfter,false);}
    private void resumeCategories(boolean captureAfter,boolean syncAfter,boolean syncOpenedAfter,boolean syncSavedAfter){
        if(categoryBusy||checkpointBusy||unitPublishDialog||checkingSheets||STORE_WORK.get()||!summonerPage())return;
        final long ticket=navigation;final String url=web.getUrl();
        new AlertDialog.Builder(this).setTitle("Resume or initialize categories?")
            .setMessage("Confirm this is the same intended Revived account as any saved unit and category drafts. Saved observations, including recovered unit history, keep their original timestamps and are not verified account inventory. During this foreground session, supported unambiguous inventory views you open normally are saved automatically, including settled same-page tab and list changes. Each recognized category/tab and the Units list can scroll automatically once while visible; touch stops scrolling. The same-account confirmation also allows restoring or starting the provisional Units collection when its visible manifest is recognized. Normally opened squad formations and unit details are also saved once per eligible foreground visit when their rendered layout is recognized. No automatic tab changes or detail requests. Scan page on Items, Account, squad detail or unit detail saves the opened view privately. Use Upload batch when ready. On Units, Scan page opens the roster review and upload workflow. Nothing is uploaded without your approval. Delete saved drafts before switching accounts.")
            .setNegativeButton("Cancel",null).setPositiveButton("Confirm",(d,w)->{
                if(destroyed||checkingSheets||categoryBusy||checkpointBusy||unitPublishDialog||!foreground||ticket!=navigation||!summonerPage()||!url.equals(web.getUrl()))return;
                categoryBusy=true;final long epoch=++categoryEpoch,unitEpoch=unitWriteEpoch;final boolean recoverUnits=collection==null&&lastDurableUnits==null;
                final ProvisionalCheckpointFile disk=new ProvisionalCheckpointFile(getApplicationContext(),true);
                final ProvisionalCheckpointFile unitDisk=new ProvisionalCheckpointFile(getApplicationContext());
                CHECKPOINT_IO.execute(()->{
                    java.util.Map<String,ProvisionalCategorySnapshot> loadedDrafts=null;
                    ProvisionalUnitSnapshot recovered=null;String unitNote="";
                    if(recoverUnits)try{
                        byte[] b=unitDisk.read();recovered=GuidedUnitCollection.historicalInventorySnapshot(b);
                        if(b!=null&&recovered==null)unitNote="Saved legacy units need a matching Units view; not included.";
                    }catch(java.io.IOException|RuntimeException e){unitNote="Saved unit ledger could not be validated; not included or overwritten.";}
                    final ProvisionalUnitSnapshot history=recovered;final String recoveryNote=unitNote;
                    try{byte[] b=disk.read();loadedDrafts=b==null?java.util.Collections.emptyMap():CategoryDraftArchive.decode(b);}catch(java.io.IOException|RuntimeException ignored){}
                    final java.util.Map<String,ProvisionalCategorySnapshot> result=loadedDrafts;
                    runOnUiThread(()->{if(destroyed)return;categoryBusy=false;if(epoch!=categoryEpoch||ticket!=navigation||!foreground||!summonerPage()||!url.equals(web.getUrl()))return;
                        if(result==null){status.setText("Saved drafts unreadable; nothing overwritten. Delete explicitly to start over.");return;}
                        categoryDrafts.clear();categoryDrafts.putAll(result);categoriesLoaded=true;automaticCategories=true;categorySignalSuspended=false;categoryBrowseScanEnabled=true;categoryBrowseVisits.clear();unitBrowse.enable();
                        if(recoverUnits&&unitEpoch==unitWriteEpoch&&collection==null&&!checkpointBusy){lastDurableUnits=history;historicalUnitNote=recoveryNote;}
                        updateCategoryWindowSignals();status.setText("Private category drafts restored: "+categoryDrafts.size()+(history==null?"":"; saved unit history: "+history.labels+" observations")+(historicalUnitNote.isEmpty()?"":"; "+historicalUnitNote));
                        if(captureAfter)captureCategory();else if(syncOpenedAfter)syncOpenedAndReview();else if(syncAfter)syncRenderedPage();else if(syncSavedAfter)syncSavedAll();else schedulePassiveCategoryCapture();
                    });
                });
            }).show();
    }
    /** Stage through the existing archive. Automatic capture never replaces a changed
     * unkeyed draft, and no upload starts before successful private write/readback. */
    private void keepCategory(ProvisionalCategorySnapshot snapshot,long ticket,long gen,String url,CaptureMode mode){
        keepCategory(snapshot,ticket,gen,url,mode,null,null);
    }
    private void keepCategory(ProvisionalCategorySnapshot snapshot,long ticket,long gen,String url,CaptureMode mode,String parser,String original){
        if(!validCategoryView(ticket,gen,url))return;
        final java.util.Map<String,ProvisionalCategorySnapshot> staged;
        try{
            staged=AutomaticCategoryCapture.stageCurrent(snapshot,categoryDrafts);
        }catch(java.io.IOException|RuntimeException e){categoryCaptureFailure(mode,"Changed or oversized view could not be saved automatically. Previous drafts retained; nothing sent.");return;}
        if(staged.equals(categoryDrafts)){
            if(mode==CaptureMode.RENDERED_CATEGORY_UPLOAD){reviewSavedOpened(snapshot,ticket,gen,url);return;}
            if(mode==CaptureMode.RENDERED_CATEGORY_SYNC){showBatchSaved(snapshot,true);return;}
            if(mode==CaptureMode.SYNC||categorySweep!=null)categorySaved(ticket,gen,url,parser,original);
            else if(mode==CaptureMode.MANUAL)status.setText("Identical tab observation already saved. Original timestamp retained.");
            return;
        }
        final byte[] data;try{data=CategoryDraftArchive.encode(staged.values());}catch(java.io.IOException|RuntimeException e){categoryCaptureFailure(mode,"Category draft exceeds storage limit. Previous drafts retained.");return;}
        categoryBusy=true;final long epoch=categoryEpoch;final ProvisionalCheckpointFile disk=new ProvisionalCheckpointFile(getApplicationContext(),true);
        CHECKPOINT_IO.execute(()->{
            boolean ok=false;try{disk.write(data);ok=true;}catch(java.io.IOException|RuntimeException ignored){}
            final boolean saved=ok;
            runOnUiThread(()->{if(destroyed)return;categoryBusy=false;if(epoch!=categoryEpoch)return;
                if(!saved){detachCategories();status.setText("Category draft write could not be confirmed. Resume saved drafts before continuing.");return;}
                if(collectionPath(web.getUrl())==null&&!R54OpenedEvidence.squad(web.getUrl())){detachCategories();return;}
                categoryDrafts.clear();categoryDrafts.putAll(staged);
                status.setText("Privately saved category drafts: "+categoryDrafts.size()+". Distinct views kept separately. No upload yet.");
                if(mode==CaptureMode.RENDERED_CATEGORY_UPLOAD&&validCategoryView(ticket,gen,url))reviewSavedOpened(snapshot,ticket,gen,url);
                else if(mode==CaptureMode.RENDERED_CATEGORY_SYNC&&validCategoryView(ticket,gen,url))showBatchSaved(snapshot,false);
                else if((mode==CaptureMode.SYNC||categorySweep!=null)&&validCategoryView(ticket,gen,url))categorySaved(ticket,gen,url,parser,original);
                else if(categorySweep!=null)stopCategorySweep("Category scan interrupted. Saved observations retained.");
            });
        });
    }
    /** A failed parser is not an instruction to delete or refresh earlier observations.
     * Only a still-current explicit sync request can offer an immutable saved batch.
     * No fallback after touch, navigation, pause, failed disk write or session detach. */
    private boolean offerSavedAfterFailure(CaptureMode mode,long ticket,long gen,String url,String note){
        if(mode!=CaptureMode.SYNC&&!(categorySweep!=null&&categorySweepPublish))return false;
        if(!validCategoryView(ticket,gen,url)||checkpointBusy||unitPublishDialog||lastDurableUnits==null&&categoryDrafts.isEmpty()||getPreferences(MODE_PRIVATE).getString("approved_tracker","").isEmpty())return false;
        if(categorySweep!=null){categorySweep=null;categorySweepPublish=false;}
        categorySignalSuspended=true;stopCategoryWindowSignals(true);
        confirmCapturedBatch(lastDurableUnits,ticket,gen,url,note+" No fresh observation from the failed view; only previously saved observations below will be offered.",true);
        return true;
    }
    private void categoryCaptureFailure(CaptureMode mode,String message){
        if(categorySweep!=null){stopCategorySweep(message);return;}
        if(mode!=CaptureMode.PASSIVE)status.setText(message);
        if(mode==CaptureMode.SYNC||mode==CaptureMode.RENDERED_CATEGORY_SYNC||mode==CaptureMode.RENDERED_CATEGORY_UPLOAD){categorySignalSuspended=false;updateCategoryWindowSignals();}
    }
    private void cancelCategorySweep(){
        if(categorySweep!=null){categorySweep=null;categorySweepPublish=false;collectionGeneration++;categorySignalSuspended=false;}
    }
    private void stopCategorySweep(String note){
        cancelCategorySweep();categorySignalSuspended=false;status.setText(note);updateUnitWindowSignals();updateCategoryWindowSignals();
    }
    private void finishCategorySweep(long ticket,long gen,String url,String note){
        if(categorySweep==null||!validCategoryView(ticket,gen,url))return;
        boolean publish=categorySweepPublish;categorySweep=null;categorySweepPublish=false;
        if(publish){confirmCapturedBatch(lastDurableUnits,ticket,gen,url,note);return;}
        categorySignalSuspended=false;status.setText(note+" Saved locally. Open another inventory view or use Upload batch.");updateUnitWindowSignals();updateCategoryWindowSignals();
    }
    /** Every window must have completed the existing atomic write/readback before advancing.
     * Exact same parser and category/tab context, no guessed identities or merged counts. */
    private void categorySaved(long ticket,long gen,String url,String parser,String original){
        if(!validCategoryView(ticket,gen,url))return;
        if(categorySweep==null){confirmCapturedBatch(lastDurableUnits,ticket,gen,url);return;}
        if(parser==null||original==null||!categorySweep.parser.equals(parser)){
            stopCategorySweep("Category parser changed. Saved observations retained.");return;
        }
        if(categorySweepSteps>=120||original.length()>524288){finishCategorySweep(ticket,gen,url,"Category scroll bound reached; only saved rendered windows included.");return;}
        final String step;
        try{step=collectionScript("unit_sweep.js").replace("false /* R45_CATEGORY */","true").replace("-1 /* R44_DIRECTION */",Integer.toString(categorySweepDirection)).replace("-1 /* R44_TOP */",Double.toString(categorySweepTop)).replace("-1 /* R44_EXTENT */",Double.toString(categorySweepExtent));}
        catch(java.io.IOException e){finishCategorySweep(ticket,gen,url,"Category scroll unavailable; only saved rendered windows included.");return;}
        final CategorySweepScope scope=categorySweep;
        final String combined="(function(){if(location.href!=="+org.json.JSONObject.quote(url)+")return {kind:'STOP'};const c=("+parser+");if(JSON.stringify(c)!==JSON.stringify(JSON.parse("+org.json.JSONObject.quote(original)+")))return {kind:'STOP'};return "+step+";})()";
        status.setText("Scanning "+scope.category+" — step "+categorySweepSteps+"/120; "+categoryDrafts.size()+" saved drafts. Touch to stop.");
        web.evaluateJavascript(combined,result->{
            if(categorySweep!=scope)return;
            if(!validCategoryView(ticket,gen,url)){stopCategorySweep("Category scan interrupted. Saved observations retained.");return;}
            try{
                if(result==null||result.length()>256)throw new org.json.JSONException("scroll result");
                org.json.JSONObject state=new org.json.JSONObject(result);String kind=state.getString("kind");
                if("END".equals(kind)||"LIMIT".equals(kind)){
                    finishCategorySweep(ticket,gen,url,"END".equals(kind)?"Opened category scroll boundary reached. Saved windows may overlap; coverage remains unverified.":"No unique safe scroll container; only saved rendered windows included.");return;
                }
                if(!"TOP".equals(kind)&&!"MOVED".equals(kind))throw new org.json.JSONException("scroll stopped");
                double top=state.getDouble("top"),extent=state.getDouble("extent");
                if(!Double.isFinite(top)||!Double.isFinite(extent)||top<0||extent<0||top>extent+2||extent>10000000||("TOP".equals(kind)&&(categorySweepDirection!=-1||top>2)))throw new org.json.JSONException("geometry");
                categorySweepTop=top;categorySweepExtent=extent;if("TOP".equals(kind))categorySweepDirection=1;else categorySweepSteps++;
                web.postDelayed(()->{
                    if(categorySweep!=scope)return;
                    if(validCategoryView(ticket,gen,url)&&!checkpointBusy&&!unitPublishDialog)captureCategory(categorySweepPublish?CaptureMode.SYNC:CaptureMode.PASSIVE);
                    else stopCategorySweep("Category scan interrupted. Saved observations retained.");
                },900);
            }catch(org.json.JSONException|RuntimeException e){stopCategorySweep("Category view or scroll geometry changed. Saved observations retained.");}
        });
    }
    /** Only a local dirty bit; no DOM values or network activity from the detector. */
    private boolean categorySignalEligible(){
        if(domFlow||web==null||destroyed||unitSweepActive||categorySweep!=null||!foreground||!automaticCategories||!categoriesLoaded||categorySignalSuspended||!summonerPage())return false;
        String path=collectionPath(web.getUrl());
        return !R54OpenedEvidence.allowed(web.getUrl())&&path!=null&&(collection==null||!collection.isList(path)&&!collection.isKnown(path));
    }
    private void stopCategoryWindowSignals(boolean disconnect){
        categorySignalEpoch++;categorySignalArmed=false;passiveCategoryTicket++;
        if(web==null)return;web.removeCallbacks(categorySignalTick);
        boolean installed=categorySignalInstalled;categorySignalInstalled=false;
        if(disconnect&&installed&&!destroyed&&summonerPage())try{web.evaluateJavascript(collectionScript("category_window_signal.js").replace("false /* R42_STOP */","true"),null);}catch(java.io.IOException|RuntimeException ignored){}
    }
    private void updateCategoryWindowSignals(){
        if(!categorySignalEligible()){stopCategoryWindowSignals(true);return;}
        if(!categorySignalArmed){categorySignalArmed=true;web.postDelayed(categorySignalTick,1200);}
    }
    private void pollCategoryWindowSignal(){
        categorySignalArmed=false;
        if(!categorySignalEligible()){stopCategoryWindowSignals(true);return;}
        if(unitPublishDialog||categoryBusy||checkingSheets||STORE_WORK.get()||checkpointBusy){updateCategoryWindowSignals();return;}
        final long epoch=categorySignalEpoch,ticket=navigation,gen=collectionGeneration,scope=categoryEpoch;final String url=web.getUrl(),script;
        try{script=collectionScript("category_window_signal.js");}catch(java.io.IOException e){stopCategoryWindowSignals(true);return;}
        categorySignalInstalled=true;
        web.evaluateJavascript(script,raw->{
            if(epoch!=categorySignalEpoch||destroyed)return;
            if(categorySignalEligible()&&scope==categoryEpoch&&ticket==navigation&&gen==collectionGeneration&&url.equals(web.getUrl())&&!unitPublishDialog&&!categoryBusy&&!checkingSheets&&!STORE_WORK.get()&&!checkpointBusy&&"1".equals(raw))schedulePassiveCategoryCapture();
            updateCategoryWindowSignals();
        });
    }
    private void schedulePassiveCategoryCapture(){
        String current=web==null?null:web.getUrl();
        openedVisit.observe(current,navigation,categoryEpoch);
        if(R54OpenedEvidence.allowed(current)){
            // Use only normal owner visits, after the same-account foreground opt-in.
            if(!categoryBrowseScanEnabled||!automaticCategories||domFlow||unitSweepActive||categorySweep!=null||unitBrowse.pending()||unitPublishDialog||checkpointBusy||!validCategoryView(navigation,collectionGeneration,current))return;
            String path=collectionPath(current);
            if(collection!=null&&collection.needs(path))return; // legacy guided capture owns this visit
            final long ticket=navigation,gen=collectionGeneration,epoch=categoryEpoch;
            final long passive=++passiveCategoryTicket;
            web.postDelayed(()->{
                if(passive!=passiveCategoryTicket||epoch!=categoryEpoch||!categoryBrowseScanEnabled||!automaticCategories||domFlow||unitSweepActive||categorySweep!=null||unitBrowse.pending()||unitPublishDialog||checkpointBusy||!validCategoryView(ticket,gen,current)||!openedVisit.claim(current,ticket,epoch))return;
                beginPassiveOpenedEvidence(current);
            },1100);
            return;
        }
        if(!categorySignalEligible()||categoryBusy||unitPublishDialog||checkingSheets||STORE_WORK.get()||checkpointBusy)return;
        String path=collectionPath(web.getUrl());
        if(path==null||collection!=null&&(collection.isList(path)||collection.isKnown(path)))return;
        final long passive=++passiveCategoryTicket,ticket=navigation,gen=collectionGeneration,epoch=categoryEpoch;final String url=web.getUrl();
        web.postDelayed(()->{
            if(passive!=passiveCategoryTicket||epoch!=categoryEpoch||!categorySignalEligible()||unitPublishDialog||checkpointBusy||!validCategoryView(ticket,gen,url))return;
            if(unitBrowse.pending())return;
            if(R52ItemHost.allowedUrl(url)&&categoryBrowseScanEnabled){probePassiveSphere(passive,ticket,gen,epoch,url);return;}
            continuePassiveCategory(ticket,gen,url);
        },1100);
    }
    private void continuePassiveCategory(long ticket,long gen,String url){
        if(collection==null&&categoryBrowseScanEnabled&&unitBrowse.available())probeUnitsForBrowse(ticket,gen,url);
        else captureCategory(CaptureMode.PASSIVE);
    }
    private boolean passiveSphereCurrent(long passive,long ticket,long gen,long epoch,String url){
        return passive==passiveCategoryTicket&&epoch==categoryEpoch&&categoryBrowseScanEnabled&&categorySignalEligible()&&!unitPublishDialog&&!checkpointBusy&&!unitBrowse.pending()&&validCategoryView(ticket,gen,url)&&R52ItemHost.allowedUrl(url);
    }
    /** Owner-opened dialog only. A malformed modal never falls through to list scrolling. */
    private void probePassiveSphere(long passive,long ticket,long gen,long epoch,String url){
        if(!passiveSphereCurrent(passive,ticket,gen,epoch,url))return;
        final String js;
        try{js="(function(){"+collectionScript("r58_sphere_capture.js")+"\nreturn BFRSphereCapture.read(document);})()";}catch(java.io.IOException e){return;}
        web.evaluateJavascript(js,first->{
            if(!passiveSphereCurrent(passive,ticket,gen,epoch,url))return;
            try{
                if(first==null||first.length()>32768)return;
                org.json.JSONObject initial=new org.json.JSONObject(first);
                if(!initial.getBoolean("ok")){
                    if("NO_DIALOG".equals(initial.optString("code")))continuePassiveCategory(ticket,gen,url);
                    return;
                }
                web.postDelayed(()->{
                    if(!passiveSphereCurrent(passive,ticket,gen,epoch,url))return;
                    web.evaluateJavascript(js,second->{
                        if(!passiveSphereCurrent(passive,ticket,gen,epoch,url)||!first.equals(second))return;
                        try{
                            org.json.JSONArray data=initial.getJSONArray("rows");if(data.length()<1||data.length()>65)return;
                            java.util.List<java.util.Map<String,String>> rows=new java.util.ArrayList<>();
                            for(int i=0;i<data.length();i++){
                                org.json.JSONObject row=data.getJSONObject(i);java.util.Map<String,String> fields=new java.util.TreeMap<>();
                                java.util.Iterator<String> keys=row.keys();while(keys.hasNext()){String k=keys.next();Object v=row.get(k);if(!(v instanceof String))return;fields.put(k,(String)v);}rows.add(fields);
                            }
                            ProvisionalCategorySnapshot snapshot=R58SphereEvidence.create(url,initial.getString("tab"),rows,System.currentTimeMillis());
                            keepCategory(snapshot,ticket,gen,url,CaptureMode.PASSIVE);
                        }catch(java.io.IOException|org.json.JSONException|RuntimeException ignored){}
                    });
                },350);
            }catch(org.json.JSONException|RuntimeException ignored){}
        });
    }
    private void deleteCategoryDrafts(){
        detachCategories();categoryBusy=true;final ProvisionalCheckpointFile disk=new ProvisionalCheckpointFile(getApplicationContext(),true);
        CHECKPOINT_IO.execute(()->{
            boolean ok=false;try{disk.delete();ok=true;}catch(java.io.IOException|RuntimeException ignored){}
            final boolean deleted=ok;runOnUiThread(()->{if(destroyed)return;categoryBusy=false;categoriesLoaded=false;status.setText(deleted?"Private category drafts deleted.":"Category draft deletion not confirmed. Retry deletion.");});
        });
    }
    private boolean validCategoryView(long ticket,long gen,String url){
        return !destroyed&&foreground&&!categoryBusy&&!checkingSheets&&!STORE_WORK.get()&&categoriesLoaded&&ticket==navigation&&gen==collectionGeneration&&summonerPage()&&url.equals(web.getUrl());
    }
    private String publicCatalogSection(){
        if(!loaded||web==null)return null;
        Uri u=Uri.parse(web.getUrl()==null?"":web.getUrl());
        if(!trusted(u)||u.getEncodedQuery()!=null||u.getEncodedFragment()!=null||!PublicItemCatalog.sections().contains(u.getEncodedPath()))return null;
        return u.getEncodedPath();
    }
    private void openPublicCatalog(){
        if(categoryBusy||checkingSheets||STORE_WORK.get())return;
        String[] sections=PublicItemCatalog.sections().toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("Open public catalog (optional)")
            .setItems(sections,(d,i)->{
                if(destroyed||categoryBusy||checkingSheets||STORE_WORK.get())return;
                web.loadUrl("https://bfrevive.net"+sections[i]);
                status.setText("After the public list loads, press Capture category to import public item references. Private drafts remain on disk.");
            }).setNegativeButton("Cancel",null).show();
    }
    private java.util.Map<String,String> parsePublicCatalog(String section,String raw)throws java.io.IOException,org.json.JSONException{
        if(raw==null||raw.length()>1000000)throw new org.json.JSONException("catalog size");
        org.json.JSONObject o=new org.json.JSONObject(raw);
        if(o.getInt("version")!=1||!section.equals(o.getString("section")))throw new org.json.JSONException("catalog section");
        org.json.JSONArray rows=o.getJSONArray("entries");
        if(rows.length()<1||rows.length()>2500)throw new org.json.JSONException("catalog count");
        java.util.Map<String,String> values=new java.util.LinkedHashMap<>();
        for(int i=0;i<rows.length();i++){
            org.json.JSONObject r=rows.getJSONObject(i);
            if(r.length()!=2||!(r.get("id") instanceof String)||!(r.get("label") instanceof String)||values.put(r.getString("id"),r.getString("label"))!=null)throw new org.json.JSONException("catalog row");
        }
        return PublicItemCatalog.validate(section,values);
    }
    private java.util.Map<String,java.util.Map<String,String>> publicCatalog(){
        java.util.Map<String,java.util.Map<String,String>> result=new java.util.LinkedHashMap<>();
        android.content.SharedPreferences prefs=getSharedPreferences("public_catalog_v1",MODE_PRIVATE);
        for(String section:PublicItemCatalog.sections()){
            try{String raw=prefs.getString(section,null);if(raw!=null)result.put(section,parsePublicCatalog(section,raw));}
            catch(java.io.IOException|org.json.JSONException|RuntimeException ignored){}
        }
        return result;
    }
    private void importPublicCatalog(String section){
        if(categoryBusy||checkingSheets||STORE_WORK.get())return;
        final long ticket=navigation,gen=++collectionGeneration;
        final String script;try{script=collectionScript("public_item_catalog.js");}catch(java.io.IOException e){status.setText("Public catalog importer unavailable.");return;}
        web.evaluateJavascript(script,raw->{
            if(destroyed||!foreground||ticket!=navigation||gen!=collectionGeneration||!section.equals(publicCatalogSection()))return;
            try{
                java.util.Map<String,String> entries=parsePublicCatalog(section,raw);
                new AlertDialog.Builder(this).setTitle("Import public catalog references?")
                    .setMessage(entries.size()+" public ID/label pairs from "+section+". These are reference data, not owned inventory. No game data or tracker changes.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Import",(d,w)->{
                        if(destroyed||ticket!=navigation||gen!=collectionGeneration||!section.equals(publicCatalogSection()))return;
                        web.evaluateJavascript(script,again->{
                            if(destroyed||!foreground||ticket!=navigation||gen!=collectionGeneration||!section.equals(publicCatalogSection()))return;
                            if(!raw.equals(again)){status.setText("Public list changed. Reopen and capture again.");return;}
                            // Save only canonical allowlisted ID/label pairs, not the raw result.
                            try{
                                org.json.JSONObject canonical=new org.json.JSONObject();canonical.put("version",1);canonical.put("section",section);
                                org.json.JSONArray arr=new org.json.JSONArray();for(java.util.Map.Entry<String,String> e:entries.entrySet()){
                                    org.json.JSONObject item=new org.json.JSONObject();item.put("id",e.getKey());item.put("label",e.getValue());arr.put(item);
                                }canonical.put("entries",arr);
                                String data=canonical.toString();
                                if(data.length()>1000000)throw new org.json.JSONException("catalog size");
                                boolean ok=getSharedPreferences("public_catalog_v1",MODE_PRIVATE).edit().putString(section,data).commit();
                                status.setText(ok?"Public catalog saved: "+entries.size()+" references. Return to My Summoner for inventory capture.":"Public catalog save not confirmed.");
                            }catch(org.json.JSONException|RuntimeException e){status.setText("Public catalog could not be saved.");}
                        });
                    }).show();
            }catch(java.io.IOException|org.json.JSONException|RuntimeException e){status.setText("No supported public catalog list. Existing references retained.");}
        });
    }
    private void captureCategory(){captureCategory(CaptureMode.MANUAL);}
    private void captureCategory(CaptureMode mode){
        if(categorySweep!=null&&(!foreground||categoryBusy||unitPublishDialog||checkpointBusy||checkingSheets||STORE_WORK.get()||!summonerPage())){stopCategorySweep("Category scan interrupted. Saved observations retained.");return;}
        String section=publicCatalogSection();if(section!=null){if(mode==CaptureMode.MANUAL)importPublicCatalog(section);return;}
        if(!foreground||categoryBusy||unitPublishDialog||checkpointBusy||checkingSheets||STORE_WORK.get()||!summonerPage())return;
        if(!categoriesLoaded){if(mode==CaptureMode.MANUAL)resumeCategories(true);return;}
        if(mode!=CaptureMode.PASSIVE){categorySignalSuspended=true;stopCategoryWindowSignals(true);}
        passiveCategoryTicket++;
        final long ticket=navigation,gen=++collectionGeneration;final String url=web.getUrl();
        final String script;try{script=collectionScript("item_detail_capture.js");}catch(java.io.IOException e){categoryCaptureFailure(mode,"Item detail capture unavailable.");return;}
        web.evaluateJavascript(script,raw->{
            if(!validCategoryView(ticket,gen,url))return;
            if("null".equals(raw)){captureCategoryGrid(ticket,gen,url,mode);return;}
            if(categorySweep!=null){if(!offerSavedAfterFailure(mode,ticket,gen,url,"A detail or dialog opened."))stopCategorySweep("A detail or dialog opened. Saved category observations retained.");return;}
            if(mode==CaptureMode.PASSIVE)return;
            try{
                if(raw==null||raw.length()>32768)throw new org.json.JSONException("detail size");
                org.json.JSONObject o=new org.json.JSONObject(raw);
                if(o.getInt("version")!=1)throw new org.json.JSONException("version");
                if(!"detail".equals(o.getString("kind"))){if(!offerSavedAfterFailure(mode,ticket,gen,url,"Open dialog not recognized as a single item detail."))categoryCaptureFailure(mode,"Open dialog not recognized as a single item detail. Nothing saved.");return;}
                org.json.JSONArray cats=o.getJSONArray("categories");
                if(cats.length()<1||cats.length()>2)throw new org.json.JSONException("categories");
                String[] choices=new String[cats.length()];java.util.Set<String> seen=new java.util.HashSet<>();
                for(int i=0;i<choices.length;i++){String cat=cats.getString(i);if(!PublicItemCatalog.item(cat)||!seen.add(cat))throw new org.json.JSONException("category");choices[i]=cat;}
                org.json.JSONObject row=o.getJSONObject("row");
                String name=row.getString("name");
                if(!PublicItemCatalog.label(name))throw new org.json.JSONException("name");
                String id=row.optString("catalog_item_id","");
                if(!id.isEmpty()&&!PublicItemCatalog.id(id))throw new org.json.JSONException("catalog id");
                // Separate detail observations from grid drafts. No owned-copy identity is established.
                final String tab;
                if(!id.isEmpty())tab="Detail ID "+id;
                else{
                    byte[] digest=EvidenceStore.hash(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    StringBuilder hex=new StringBuilder();for(byte b:digest)hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
                    tab="Detail "+hex.toString();
                }
                java.util.function.Consumer<Integer> reviewDetail=i->{
                        if(!validCategoryView(ticket,gen,url))return;
                        try{
                            ProvisionalCategorySnapshot snap=categorySnapshot(choices[i],tab,false,new org.json.JSONArray().put(row),1);
                            reviewCategory(snap,ticket,gen,url,script,raw,true,mode);
                        }catch(java.io.IOException|org.json.JSONException|RuntimeException e){status.setText("Item detail could not be validated. Nothing saved.");}
                    };
                if(choices.length==1)reviewDetail.accept(0);
                else if(mode!=CaptureMode.MANUAL){if(!offerSavedAfterFailure(mode,ticket,gen,url,"Item detail category is ambiguous."))categoryCaptureFailure(mode,"Item detail category is ambiguous; no automatic upload. Previous drafts retained.");return;}
                else new AlertDialog.Builder(this).setTitle("Confirm currently open item detail").setItems(choices,(d,i)->reviewDetail.accept(i)).setNegativeButton("Cancel",null).show();
            }catch(org.json.JSONException|RuntimeException e){if(!offerSavedAfterFailure(mode,ticket,gen,url,"Item detail could not be validated."))categoryCaptureFailure(mode,"Item detail could not be validated. Nothing saved.");}
        });
    }
    private void captureCategoryGrid(long ticket,long gen,String url,CaptureMode mode){
        if(!validCategoryView(ticket,gen,url))return;
        final String script;try{script=collectionScript("category_capture.js");}catch(java.io.IOException e){categoryCaptureFailure(mode,"Category capture unavailable.");return;}
        web.evaluateJavascript(script,raw->{
            if(!validCategoryView(ticket,gen,url))return;
            try{
                if(raw==null||raw.length()>1000000)throw new org.json.JSONException("size");
                org.json.JSONObject o=new org.json.JSONObject(raw);int v=o.getInt("version");if(v!=1&&v!=2)throw new org.json.JSONException("version");
                String tab=v==2?o.getString("tab"):null;boolean empty=v==2&&o.getBoolean("noVisibleRows");
                org.json.JSONArray observed=o.getJSONArray("rows");
                // Tabbed lists must pass tile-aware inspection even if legacy text parsing succeeds.
                boolean listOnly=v==2;
                for(int i=0;i<observed.length();i++)if(!observed.getJSONObject(i).has("rendered_entry_label"))listOnly=false;
                if(listOnly){captureCategoryFallback(ticket,gen,url,mode);return;}
                ProvisionalCategorySnapshot snap=categorySnapshot(o.getString("category"),tab,empty,observed);
                reviewCategory(snap,ticket,gen,url,script,raw,false,mode);
            }catch(org.json.JSONException|java.io.IOException|RuntimeException e){captureCategoryFallback(ticket,gen,url,mode);}
        });
    }
    private ProvisionalCategorySnapshot categorySnapshot(String cat,String tab,boolean empty,org.json.JSONArray rows)throws java.io.IOException,org.json.JSONException{
        return categorySnapshot(cat,tab,empty,rows,-1);
    }
    private ProvisionalCategorySnapshot categorySnapshot(String cat,String tab,boolean empty,org.json.JSONArray rows,int visibleRows)throws java.io.IOException,org.json.JSONException{
        if(rows.length()>2500||empty!=(rows.length()==0))throw new org.json.JSONException("rows");
        java.util.List<java.util.Map<String,String>> data=new java.util.ArrayList<>();
        java.util.Map<String,java.util.Map<String,String>> catalog=visibleRows>=0&&PublicItemCatalog.item(cat)?publicCatalog():java.util.Collections.emptyMap();
        for(int i=0;i<rows.length();i++){
            org.json.JSONObject row=rows.getJSONObject(i);if(row.length()>12)throw new org.json.JSONException("row size");
            java.util.Map<String,String> fields=new java.util.LinkedHashMap<>();java.util.Iterator<String> keys=row.keys();
            while(keys.hasNext()){String key=keys.next();Object value=row.get(key);if(!(value instanceof String))throw new org.json.JSONException("field");fields.put(key,(String)value);}data.add(fields.getOrDefault("rendered_entry_label","").matches("(?i)[0-9,]+ worn")?fields:PublicItemCatalog.resolveVisibleLink(cat,PublicItemCatalog.enrich(cat,fields,catalog),catalog));
        }
        return ProvisionalCategorySnapshot.createObservedTab(cat,tab,empty,System.currentTimeMillis(),data,visibleRows,visibleRows>=0&&PublicItemCatalog.item(cat));
    }
    private void captureCategoryFallback(long ticket,long gen,String url,CaptureMode mode){
        if(!validCategoryView(ticket,gen,url))return;
        final String script;try{script=collectionScript("category_tiles.js");}catch(java.io.IOException e){categoryCaptureFailure(mode,"Category fallback asset unavailable.");return;}
        web.evaluateJavascript(script,raw->{
            if(!validCategoryView(ticket,gen,url))return;
            try{
                if(raw==null||raw.length()>1000000)throw new org.json.JSONException("size");
                org.json.JSONObject o=new org.json.JSONObject(raw);
                if(o.getInt("version")!=2)throw new org.json.JSONException("version");
                String summary=categoryDiagnostic(o);
                if(!"candidate".equals(o.getString("kind"))){
                    if(categorySweep!=null){if(!offerSavedAfterFailure(mode,ticket,gen,url,"Rendered category changed or is unreadable."))stopCategorySweep("Rendered category changed or is unreadable. Saved observations retained.");return;}
                    if(mode==CaptureMode.MANUAL)showCategoryFailure(summary);
                    else if(!offerSavedAfterFailure(mode,ticket,gen,url,"Current category not recognized."))categoryCaptureFailure(mode,"Current category not recognized; previous drafts retained. Nothing sent.");
                    return;
                }
                org.json.JSONArray cats=o.getJSONArray("categories"),tabs=o.getJSONArray("tabLabels"),rows=o.getJSONArray("rows");
                if(cats.length()<1||cats.length()>3||tabs.length()<2||tabs.length()>32)throw new org.json.JSONException("choices");
                boolean empty=o.getBoolean("noVisibleRows");
                String[] catChoices=new String[cats.length()],tabChoices=new String[tabs.length()];
                java.util.Set<String> seen=new java.util.HashSet<>();
                for(int i=0;i<catChoices.length;i++){
                    String c=cats.getString(i);
                    if(!java.util.Arrays.asList("ITEMS","SPHERES","SQUADS").contains(c)||!seen.add(c))throw new org.json.JSONException("category");
                    catChoices[i]=c;
                }
                seen.clear();
                for(int i=0;i<tabChoices.length;i++){
                    String t=tabs.getString(i);
                    if(!seen.add(t))throw new org.json.JSONException("tab duplicate");
                    // Reuse native tab-label grammar, without admitting a draft.
                    ProvisionalCategorySnapshot.createTab(catChoices[0],t,true,1,java.util.Collections.emptyList());
                    tabChoices[i]=t;
                }
                final int visibleRows=o.getInt("listItems"), unresolved=o.getInt("unreadable");
                if(visibleRows<0||visibleRows>2500||unresolved<0||rows.length()+unresolved!=visibleRows||empty!=(visibleRows==0)||empty!=(rows.length()==0))throw new org.json.JSONException("coverage");
                final int hint=o.optInt("hint",-1);
                String direct=AutomaticCategoryCapture.selectedCategory(java.util.Arrays.asList(catChoices),java.util.Arrays.asList(tabChoices),hint,o.getInt("ariaSelected"));
                if(direct!=null){
                    reviewCategory(categorySnapshot(direct,tabChoices[hint],empty,rows,visibleRows),ticket,gen,url,script,raw,false,mode);return;
                }
                if(mode!=CaptureMode.MANUAL){if(!offerSavedAfterFailure(mode,ticket,gen,url,"Category or selected tab is ambiguous."))categoryCaptureFailure(mode,"Category or selected tab is ambiguous. Nothing automatically uploaded; previous drafts retained.");return;}
                java.util.function.Consumer<String> chooseTab=cat->{
                    if(!validCategoryView(ticket,gen,url))return;
                    String[] display=tabChoices.clone();
                    if(hint>=0&&hint<display.length)display[hint]+=" (website selection hint)";
                    new AlertDialog.Builder(this).setTitle("Confirm the tab currently visible")
                        .setItems(display,(dialog,index)->{
                            if(!validCategoryView(ticket,gen,url))return;
                            try{reviewCategory(categorySnapshot(cat,tabChoices[index],empty,rows,visibleRows),ticket,gen,url,script,raw,true,mode);}
                            catch(java.io.IOException|org.json.JSONException|RuntimeException e){showCategoryFailure(summary+"\nNative row validation failed.");}
                        }).setNegativeButton("Cancel",null).show();
                };
                if(catChoices.length==1)chooseTab.accept(catChoices[0]);
                else new AlertDialog.Builder(this).setTitle("Which inventory is currently visible?")
                    .setItems(catChoices,(dialog,index)->chooseTab.accept(catChoices[index])).setNegativeButton("Cancel",null).show();
            }catch(org.json.JSONException|java.io.IOException|RuntimeException e){if(mode==CaptureMode.MANUAL)showCategoryFailure("Category fallback result could not be validated. Nothing captured.");else if(!offerSavedAfterFailure(mode,ticket,gen,url,"Current category could not be validated."))categoryCaptureFailure(mode,"Current category could not be validated; nothing sent.");}
        });
    }
    private String categoryDiagnostic(org.json.JSONObject o)throws org.json.JSONException{
        String reason=o.getString("reason");
        if(!java.util.Arrays.asList("origin","structure_limit","context_limit","context_missing","tab_count","tab_label_unreadable_or_duplicate","table_present","multiple_visible_lists","row_limit","orphan_rows","row_scope_mismatch","nested_visible_rows","text_limit","unreadable_or_unsafe_rows","owner_confirmation_required").contains(reason))throw new org.json.JSONException("reason");
        StringBuilder s=new StringBuilder("R24 category structure: ").append(reason);
        for(String k:new String[]{"tabs","lists","listItems","tables","ariaSelected","dataActive","ariaCurrent","ariaPressed","strictLists","contextCount","unreadable","blank","unsafe","oversized","graphical","numericOnly","conflicting","accessibilityNames","numericOverlays","explicitQuantities","detailLinks"}){
            int count=o.getInt(k);if(count<0||count>10000)throw new org.json.JSONException("count");s.append("\n").append(k).append(": ").append(count);
        }
        return s.toString();
    }
    private void showCategoryFailure(String summary){
        status.setText("Category capture not saved. See structure report.");
        new AlertDialog.Builder(this).setTitle("Category capture report").setMessage(summary)
            .setNeutralButton("Copy summary",(d,w)->{
                android.content.ClipboardManager cm=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                if(cm!=null)cm.setPrimaryClip(android.content.ClipData.newPlainText("Category structure",summary));
            }).setPositiveButton("Close",null).show();
    }
    private void reviewCategory(ProvisionalCategorySnapshot snap,long ticket,long gen,String url,String script,String original,boolean ownerSelected,CaptureMode mode){
        if(!validCategoryView(ticket,gen,url))return;
        if(mode!=CaptureMode.MANUAL){
            web.evaluateJavascript(script,again->{
                if(!validCategoryView(ticket,gen,url))return;
                if(!original.equals(again)){if(!offerSavedAfterFailure(mode,ticket,gen,url,"Visible category changed before save."))categoryCaptureFailure(mode,"Visible category changed before save. Prior drafts retained. Retry Scan page.");return;}
                if(categorySweep!=null&&!categorySweep.accepts(snap,script,ownerSelected)){if(!offerSavedAfterFailure(mode,ticket,gen,url,"Category or selected tab changed."))stopCategorySweep("Category or selected tab changed. Saved observations retained.");return;}
                if(categorySweep==null&&(mode==CaptureMode.SYNC||mode==CaptureMode.PASSIVE&&categoryBrowseScanEnabled)){
                    CategorySweepScope next=CategorySweepScope.begin(snap,script,ownerSelected);
                    if(next!=null&&(mode==CaptureMode.SYNC||next.claimBrowseVisit(categoryBrowseVisits))){
                        categorySweep=next;categorySweepPublish=mode==CaptureMode.SYNC;
                        if(categorySweepPublish&&categoryBrowseScanEnabled)next.claimBrowseVisit(categoryBrowseVisits);
                        categorySweepDirection=-1;categorySweepSteps=0;categorySweepTop=-1;categorySweepExtent=-1;
                        categorySignalSuspended=true;passiveWindowTicket++;stopUnitWindowSignals(true);stopCategoryWindowSignals(true);
                    }
                }
                keepCategory(snap,ticket,gen,url,mode,script,original);
            });return;
        }
        StringBuilder preview=new StringBuilder("Provisional "+snap.draftKey()+" observations: "+snap.records+"\nNot verified inventory totals or account identity.\n"+(snap.visibleRows>=0?"Readable observations: "+snap.records+" / "+snap.visibleRows+" visible entries. Unresolved: "+(snap.visibleRows-snap.records)+". Numeric text is not a verified quantity. Accessibility labels are provisional.\n":"")+(ownerSelected?"Category and tab selected by you; confirm the currently displayed list matches.\n":"")+(snap.noVisibleRows?"No visible rows in selected tab; earlier observations are retained.\n":""));
        if(PublicItemCatalog.item(snap.category)&&snap.visibleRows>=0){
            preview.append("Named or catalog-linked candidates: ").append(snap.identifiedRows).append(" / ").append(snap.records)
                .append(" readable rows. Anonymous readable rows: ").append(snap.records-snap.identifiedRows).append(".\n");
            if(snap.displayedTabCount>=0)preview.append("Displayed tab count hint: ").append(snap.displayedTabCount).append("; rendered entries: ").append(snap.visibleRows)
                .append(snap.displayedTabCount>snap.visibleRows?". Some entries are not represented in this capture. No completeness claim.\n":". Coverage remains provisional.\n");
            preview.append("Owned quantity and Held are separate observations. Anonymous worn counts are not item identities.\n");
            if(snap.canPreserveView())preview.append("Distinct rendered views are preserved separately. If normal scrolling reveals additional entries, capture again. Overlapping views are not combined into totals.\n");
        }
        for(java.util.List<String> row:snap.rows())if(!row.get(7).isEmpty())preview.append(row.get(5)).append(" ").append(row.get(7)).append(": ").append(row.get(8)).append("\n");
        preview.append(companionPreview(snap.rows()));
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);TextView view=new TextView(this);view.setText(preview.toString());scroll.addView(view);
        new AlertDialog.Builder(this).setTitle("Review captured category").setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Keep draft",(d,w)->{
            if(!validCategoryView(ticket,gen,url))return;
            web.evaluateJavascript(script,again->{
                if(!validCategoryView(ticket,gen,url))return;
                if(!original.equals(again)){status.setText("Visible category changed during review. Capture again; previous drafts retained.");return;}
                keepCategory(snap,ticket,gen,url,mode);
            });
        }).show();
    }
    private String categoryDraftSummary(java.util.Collection<ProvisionalCategorySnapshot> drafts){
        StringBuilder out=new StringBuilder();
        for(String cat:new String[]{"SPHERES","ITEMS","SQUADS","ACCOUNT","UNIT_DETAILS"}){
            int count=0;long rows=0;
            for(ProvisionalCategorySnapshot s:drafts)if(cat.equals(s.category)){count++;rows+=s.records;}
            out.append(cat).append(": ").append(count==0?"NOT CAPTURED":count+" drafts / "+rows+" observations (not inventory totals)").append("\n");
        }
        if(drafts.size()<=16)for(ProvisionalCategorySnapshot s:drafts)out.append(s.draftKey()).append(": ").append(s.records).append(" observed rows\n");
        out.append(QuantityEvidence.summary(drafts)).append("\n");
        return out.toString();
    }
    /** Publish an already durable rendered roster together with saved categories from any
     * eligible foreground page. No site request, navigation, rescan or new OAuth scope. */
    private void syncSavedAll(){
        if(domFlow||!foreground||unitPublishDialog||categoryBusy||checkpointBusy||checkingSheets||STORE_WORK.get()||unitSweepActive||categorySweep!=null||!summonerPage())return;
        if(!categoriesLoaded){resumeCategories(false,false,false,true);return;}
        final String target=getPreferences(MODE_PRIVATE).getString("approved_tracker","");
        if(target.isEmpty()){status.setText("Use Check Sheets first.");return;}
        unitBrowse.cancelPending();passiveCategoryTicket++;passiveWindowTicket++;
        final long ticket=navigation,gen=++collectionGeneration,epoch=categoryEpoch;final String url=web.getUrl();
        final java.util.List<ProvisionalCategorySnapshot> drafts=new java.util.ArrayList<>(categoryDrafts.values());
        categoryBusy=true;categorySignalSuspended=true;stopUnitWindowSignals(true);stopCategoryWindowSignals(true);
        final java.io.File dir=new java.io.File(getNoBackupFilesDir(),"dom-unit-sweeps");
        status.setText("Validating private saved roster...");
        CHECKPOINT_IO.execute(()->{
            R50DomUnitSweep.Saved roster=null;ProvisionalUnitSnapshot units=null;
            try{
                roster=R65SavedRoster.load(dir,f->new android.util.AtomicFile(f).openRead());
                if(roster!=null)units=ProvisionalUnitSnapshot.createDomList(roster);
            }catch(java.io.IOException|RuntimeException ignored){}
            final R50DomUnitSweep.Saved saved=roster;final ProvisionalUnitSnapshot snapshot=units;
            runOnUiThread(()->{
                if(destroyed)return;
                categoryBusy=false;
                if(!validCategoryView(ticket,gen,url)||epoch!=categoryEpoch||checkpointBusy||unitPublishDialog||!target.equals(getPreferences(MODE_PRIVATE).getString("approved_tracker",""))||!drafts.equals(new java.util.ArrayList<>(categoryDrafts.values())))return;
                if(snapshot==null||saved==null){
                    categorySignalSuspended=false;updateUnitWindowSignals();updateCategoryWindowSignals();
                    status.setText("No unambiguous complete saved roster. Scan Units or use Upload batch for categories only.");return;
                }
                final R67RosterMembership.Batch batch=R67RosterMembership.prepare(saved,drafts);
                long latest=0;for(R50DomUnitSweep.Copy c:saved.copies)latest=Math.max(latest,c.at);
                String message="Confirm all saved observations are from the same intended account. Identity is not verified. No fresh game scan.\n\nUNITS: "+saved.copies.size()+"/"+saved.expected+" rendered copies; last original observation "+new java.util.Date(latest)+". Historical saved roster; owned upgrades are not inferred.\n\n"+categoryDraftSummary(drafts)+batch.summary()+"\nOnly the approved tracker observation tab receives append-only rows. Existing incremental roster checks and original timestamps apply. No deletion or manual tab changes.";
                showUnitConsent(new AlertDialog.Builder(this).setTitle("Sync saved roster + categories?")
                    .setMessage(message).setNegativeButton("Cancel",null).setPositiveButton("Sync available",(d,w)->{
                        if(!validCategoryView(ticket,gen,url)||checkpointBusy||epoch!=categoryEpoch||!target.equals(getPreferences(MODE_PRIVATE).getString("approved_tracker",""))||!drafts.equals(new java.util.ArrayList<>(categoryDrafts.values()))){status.setText("Saved batch changed; review again. Nothing sent.");return;}
                        pendingTracker=target;pendingUploadAccount=null;pendingProvisional=snapshot;pendingCategories=batch.drafts;startSheetsAuth();
                    }));
            });
        });
    }
    private void syncCategories(){
        if(domFlow||!foreground||unitPublishDialog||categoryBusy||checkpointBusy||checkingSheets||STORE_WORK.get()||!summonerPage())return;
        if(!categoriesLoaded){resumeCategories(false);return;}
        if(categoryDrafts.isEmpty()){status.setText("No saved categories. Open an item tab, Account, squad detail or unit detail and use Scan page first.");return;}
        final String target=getPreferences(MODE_PRIVATE).getString("approved_tracker","");
        if(target.isEmpty()){status.setText("Use Check Sheets first.");return;}
        final java.util.List<ProvisionalCategorySnapshot> drafts=new java.util.ArrayList<>(categoryDrafts.values());
        final long ticket=navigation,gen=collectionGeneration,epoch=categoryEpoch;final String url=web.getUrl();
        categorySignalSuspended=true;stopCategoryWindowSignals(true);
        StringBuilder description=new StringBuilder("Upload batch sends saved page scans. For a bulk profile, start with Sync All and approve Upload bulk.\n\nConfirm these saved observations are from the same intended account. Account identity is not verified. Earlier observations retain original timestamps; no new scan is required. Units already in Sheets are unchanged.\n");
        description.append(categoryDraftSummary(drafts));
        description.append("\nOnly BF Sync Observations v1 receives provisional append-only rows. No game changes or manual tab edits.");
        showUnitConsent(new AlertDialog.Builder(this).setTitle("Upload saved batch?").setMessage(description.toString()).setNegativeButton("Cancel",null)
            .setPositiveButton("Upload batch",(d,w)->{
                if(destroyed||!foreground||checkingSheets||STORE_WORK.get()||categoryBusy||checkpointBusy||ticket!=navigation||gen!=collectionGeneration||epoch!=categoryEpoch||!summonerPage()||!url.equals(web.getUrl())||!drafts.equals(new java.util.ArrayList<>(categoryDrafts.values()))||!target.equals(getPreferences(MODE_PRIVATE).getString("approved_tracker",""))){status.setText("Saved batch changed; review again. Nothing sent.");return;}
                pendingTracker=target;pendingUploadAccount=null;pendingProvisional=null;pendingCategories=drafts;startSheetsAuth();
            }));
    }
    private void showBatchSaved(ProvisionalCategorySnapshot snapshot,boolean unchanged){
        // The explicit scanner already stopped passive window signals; do not recapture
        // this completed tab automatically just because the compact layout was restored.
        categorySignalSuspended=true;
        status.setText((unchanged?"Already saved: ":"Saved privately: ")+(snapshot.tab==null?snapshot.category:snapshot.tab)+" ("+snapshot.records+" observations). Open next tab or Upload batch.");
    }
    private boolean accountRoute(){String u=web==null?null:web.getUrl();return "https://bfrevive.net/my-summoner/account".equals(u)||"https://bfrevive.net/my-summoner/account/".equals(u);}
    private boolean accountCurrent(){return domFlow&&!destroyed&&foreground&&categoriesLoaded&&!checkingSheets&&!STORE_WORK.get()&&!categoryBusy&&!checkpointBusy&&domNav==navigation&&domGeneration==collectionGeneration&&domCategoryEpoch==categoryEpoch&&summonerPage()&&accountRoute()&&java.util.Objects.equals(domUrl,web.getUrl());}
    private void offerAccountSync(){
        if(domFlow||unitSweepActive||categorySweep!=null||!accountRoute())return;
        domFlow=true;unitBrowse.cancelPending();passiveWindowTicket++;passiveCategoryTicket++;domNav=navigation;domGeneration=++collectionGeneration;domCategoryEpoch=categoryEpoch;domUrl=web.getUrl();categorySignalSuspended=true;stopUnitWindowSignals(true);stopCategoryWindowSignals(true);unitPublishDialog=true;
        if(batchCaptureConfirmed){beginAccountBatchScan();return;}
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Capture account summary").setMessage("Confirm same intended account for item and account captures during this foreground session. Read numeric fields from this opened page only; no profile identifiers, credentials or guessed values. Save privately; use Upload batch when ready.").setNegativeButton("Cancel",null).setPositiveButton("Capture",(dialog,w)->beginAccountBatchScan()).create();domDialog=d;d.setOnDismissListener(x->{if(domDialog==d){domDialog=null;if(domFlow&&!domLayoutPending)endDomFlow();}});d.show();
    }
    private void beginAccountBatchScan(){
        if(!accountCurrent()){cancelDomFlow();return;}
        batchCaptureConfirmed=true;domLayoutPending=true;setDomScanLayout(true);status.setText("Reading account fields...");web.postDelayed(()->{if(accountCurrent())readAccountFields();else if(domFlow)cancelDomFlow();},500);
    }
    private void readAccountFields(){
        if(!accountCurrent())return;final long run=domGeneration;final String js;
        try{js="(function(){"+collectionScript("my_summoner_extractor.js")+"\n"+collectionScript("r52_account_capture.js")+"\nreturn BFRAccountScan.read(document);})()";}catch(java.io.IOException e){endDomFlow();status.setText("Account capture unavailable.");return;}
        web.postDelayed(()->{if(accountCurrent()&&run==domGeneration){endDomFlow();status.setText("Account read timed out; prior drafts retained.");}},8000);
        web.evaluateJavascript(js,first->{if(!accountCurrent()||run!=domGeneration)return;web.postDelayed(()->{if(!accountCurrent()||run!=domGeneration)return;web.evaluateJavascript(js,second->{
            if(!accountCurrent()||run!=domGeneration)return;
            try{if(first==null||!first.equals(second)||second.length()>16384)throw new java.io.IOException("unstable account");org.json.JSONObject o=new org.json.JSONObject(second);if(!o.getBoolean("ok"))throw new java.io.IOException("account rejected");org.json.JSONObject fields=o.getJSONObject("fields");if(fields.length()<6||fields.length()>40)throw new java.io.IOException("account field count");java.util.Map<String,String> row=new java.util.TreeMap<>();java.util.Iterator<String> keys=fields.keys();while(keys.hasNext()){String k=keys.next();Object value=fields.get(k);if(!(value instanceof String))throw new java.io.IOException("account field type");row.put(k,(String)value);}if(!row.keySet().containsAll(java.util.Arrays.asList("level","unit_capacity","item_capacity","gems","zel","karma")))throw new java.io.IOException("account core fields");ProvisionalCategorySnapshot snapshot=ProvisionalCategorySnapshot.create("ACCOUNT",System.currentTimeMillis(),java.util.Collections.singletonList(row));String url=domUrl;boolean review=domReviewAfter;endDomFlow();categorySignalSuspended=true;if(review)keepCategory(snapshot,navigation,collectionGeneration,url,CaptureMode.RENDERED_CATEGORY_UPLOAD);else keepCategory(snapshot,navigation,collectionGeneration,url,CaptureMode.RENDERED_CATEGORY_SYNC);
            }catch(java.io.IOException|org.json.JSONException|RuntimeException e){endDomFlow();status.setText("Account layout or values could not be confirmed; prior drafts retained.");}
        });},350);});
    }
    private boolean openedEvidenceCurrent(){return domFlow&&!destroyed&&foreground&&categoriesLoaded&&!checkingSheets&&!STORE_WORK.get()&&!categoryBusy&&!checkpointBusy&&domNav==navigation&&domGeneration==collectionGeneration&&domCategoryEpoch==categoryEpoch&&summonerPage()&&R54OpenedEvidence.allowed(web.getUrl())&&java.util.Objects.equals(domUrl,web.getUrl());}
    private void offerOpenedEvidence(){
        if(domFlow||unitSweepActive||categorySweep!=null||!R54OpenedEvidence.allowed(web.getUrl()))return;
        domFlow=true;unitBrowse.cancelPending();passiveWindowTicket++;passiveCategoryTicket++;domNav=navigation;domGeneration=++collectionGeneration;domCategoryEpoch=categoryEpoch;domUrl=web.getUrl();categorySignalSuspended=true;stopUnitWindowSignals(true);stopCategoryWindowSignals(true);unitPublishDialog=true;
        if(batchCaptureConfirmed){beginOpenedEvidence();return;}
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Capture opened page").setMessage("Confirm same intended account. Save rendered squad or unit detail observations privately. No other pages are requested; missing details remain unknown. Upload batch when ready.").setNegativeButton("Cancel",null).setPositiveButton("Capture",(dialog,w)->beginOpenedEvidence()).create();domDialog=d;d.setOnDismissListener(x->{if(domDialog==d){domDialog=null;if(domFlow&&!domLayoutPending)endDomFlow();}});d.show();
    }
    /** Passive capture reuses the exact existing two-read parser and archive, without hiding controls or asking for upload. */
    private void beginPassiveOpenedEvidence(String url){
        domFlow=true;domPassiveOpened=true;unitBrowse.cancelPending();passiveWindowTicket++;passiveCategoryTicket++;domNav=navigation;domGeneration=++collectionGeneration;domCategoryEpoch=categoryEpoch;domUrl=url;categorySignalSuspended=true;stopUnitWindowSignals(true);stopCategoryWindowSignals(true);unitPublishDialog=true;
        status.setText("Saving opened view privately...");readOpenedEvidence();
    }
    private void beginOpenedEvidence(){
        if(!openedEvidenceCurrent()){cancelDomFlow();return;}
        batchCaptureConfirmed=true;domLayoutPending=true;setDomScanLayout(true);status.setText("Reading opened page...");web.postDelayed(()->{if(openedEvidenceCurrent())readOpenedEvidence();else if(domFlow)cancelDomFlow();},500);
    }
    private void readOpenedEvidence(){readOpenedEvidence(0);}
    private void readOpenedEvidence(int attempt){
        if(!openedEvidenceCurrent())return;final long run=domGeneration;final String js;
        try{js="(function(){"+collectionScript("my_summoner_extractor.js")+"\n"+collectionScript("r54_opened_capture.js")+"\nvar equipment={};try{equipment="+collectionScript("equipped_spheres.js")+";}catch(e){}return BFROpenedCapture.read(document,equipment);})()";}catch(java.io.IOException e){endDomFlow();status.setText("Opened-page capture unavailable.");return;}
        web.postDelayed(()->{if(openedEvidenceCurrent()&&run==domGeneration){endDomFlow();status.setText("Opened-page read timed out; prior drafts retained.");}},8000);
        web.evaluateJavascript(js,first->{if(!openedEvidenceCurrent()||run!=domGeneration)return;web.postDelayed(()->{if(!openedEvidenceCurrent()||run!=domGeneration)return;web.evaluateJavascript(js,second->{
            if(!openedEvidenceCurrent()||run!=domGeneration)return;
            try{if(first==null||second==null||second.length()>32768)throw new java.io.IOException("invalid callback");if(!first.equals(second)){if(retryOpened(attempt,run,"UNSTABLE"))return;throw new java.io.IOException("unstable");}org.json.JSONObject o=new org.json.JSONObject(second);if(!o.getBoolean("ok")){String code=o.optString("code","OPENED_READ_FAILED");if(retryOpened(attempt,run,code))return;endDomFlow();status.setText("Capture stopped: "+(code.matches("[A-Z_]{1,50}")?code:"OPENED_READ_FAILED")+". Prior drafts retained.");return;}
                org.json.JSONArray data=o.getJSONArray("rows");if(data.length()>12)throw new java.io.IOException("rows");java.util.List<java.util.Map<String,String>> rows=new java.util.ArrayList<>();for(int i=0;i<data.length();i++){org.json.JSONObject row=data.getJSONObject(i);java.util.Map<String,String> fields=new java.util.TreeMap<>();java.util.Iterator<String> keys=row.keys();while(keys.hasNext()){String k=keys.next();Object v=row.get(k);if(!(v instanceof String))throw new java.io.IOException("field");fields.put(k,(String)v);}rows.add(fields);}
                ProvisionalCategorySnapshot snapshot=R54OpenedEvidence.create(domUrl,o.getString("category"),o.getString("tab"),rows,System.currentTimeMillis());String url=domUrl;boolean passive=domPassiveOpened;boolean review=domReviewAfter;endDomFlow();categorySignalSuspended=true;if(passive){categorySignalSuspended=false;keepCategory(snapshot,navigation,collectionGeneration,url,CaptureMode.PASSIVE);}else if(review)keepCategory(snapshot,navigation,collectionGeneration,url,CaptureMode.RENDERED_CATEGORY_UPLOAD);else keepCategory(snapshot,navigation,collectionGeneration,url,CaptureMode.RENDERED_CATEGORY_SYNC);
            }catch(java.io.IOException|org.json.JSONException|RuntimeException e){endDomFlow();status.setText("Opened-page evidence rejected; prior drafts retained.");}
        });},350);});
    }
    private boolean retryOpened(int attempt,long run,String code){
        if(!R66ReadRetry.allowed(attempt,code)||!openedEvidenceCurrent()||run!=domGeneration)return false;
        web.postDelayed(()->{if(openedEvidenceCurrent()&&run==domGeneration)readOpenedEvidence(attempt+1);},900);
        return true;
    }
    /** Optional explicit current-page capture and publication review. No cross-page navigation. */
    private void syncOpenedAndReview(){
        if(domFlow||!foreground||unitPublishDialog||categoryBusy||checkingSheets||STORE_WORK.get()||checkpointBusy||!summonerPage())return;
        String url=web.getUrl();
        if(!R52ItemHost.allowedUrl(url)&&!accountRoute()&&!R54OpenedEvidence.allowed(url)){status.setText("Open an Items tab, Account, squad or unit detail first. Use Scan page on Units to review the rendered roster.");return;}
        if(getPreferences(MODE_PRIVATE).getString("approved_tracker","").isEmpty()){status.setText("Use Check Sheets first. Scan page can save private drafts.");return;}
        if(!categoriesLoaded){resumeCategories(false,false,true);return;}
        syncRenderedPage();
        if(domFlow&&java.util.Objects.equals(domUrl,url))domReviewAfter=true;
    }
    /** Offer only the actual durable matching observation, never older unrelated drafts. */
    private void reviewSavedOpened(ProvisionalCategorySnapshot candidate,long ticket,long gen,String url){
        if(!validCategoryView(ticket,gen,url)||checkpointBusy||unitPublishDialog)return;
        final ProvisionalCategorySnapshot saved=R56OpenedUpload.select(candidate,categoryDrafts.values());
        if(saved==null){status.setText("Saved observation could not be uniquely selected. Use Upload batch to review private drafts.");return;}
        final String target=getPreferences(MODE_PRIVATE).getString("approved_tracker","");
        if(target.isEmpty()){showBatchSaved(saved,false);return;}
        final long epoch=categoryEpoch;
        categorySignalSuspended=true;stopCategoryWindowSignals(true);
        showUnitConsent(new AlertDialog.Builder(this).setTitle("Upload this opened view?")
            .setMessage("Same intended account; provisional evidence only. "+(saved.tab==null?saved.category:saved.tab)+" — "+saved.records+" observations. Original observation time retained. Only this saved snapshot will be sent to the approved tracker; existing rows are not replaced.")
            .setNegativeButton("Cancel",null).setPositiveButton("Upload view",(d,w)->{
                if(!validCategoryView(ticket,gen,url)||checkpointBusy||epoch!=categoryEpoch||R56OpenedUpload.select(candidate,categoryDrafts.values())!=saved||!target.equals(getPreferences(MODE_PRIVATE).getString("approved_tracker",""))){status.setText("Saved view or tracker changed; nothing sent.");return;}
                pendingTracker=target;pendingUploadAccount=null;pendingProvisional=null;pendingCategories=java.util.Collections.singletonList(saved);startSheetsAuth();
            }));
    }
    private void syncAllCaptured(){startBulkCapture(false);}
    private void startBulkCapture(boolean local){
        if(pendingAiExport!=null||domFlow||!foreground||unitPublishDialog||checkingSheets||STORE_WORK.get()||
            bulkCapture.active()||!summonerPage())return;
        if(categoryBusy||checkpointBusy){
            status.setText("A page scan is saving. Tap Sync All when it finishes.");
            return;
        }
        if(bulkCapture.rateLimited()){
            status.setText("My Summoner is rate limiting requests. Wait for Retry-After.");
            return;
        }
        if(!local){
            try{GoogleSheetsTransport.checkQuota();}
            catch(SheetsRateLimit limited){status.setText(limited.status());return;}
            if(!BULK_TRACKER.equals(getPreferences(MODE_PRIVATE).getString("approved_tracker",""))){
                status.setText("Use Check Sheets to authorize the designated tracker first. Scan page can save rendered drafts privately.");
                return;
            }
        }
        final String source;
        try{source=collectionScript("r73_bulk_capture.js").replace("__BF_INSTALL_KEY__",bulkInstallationKey());}
        catch(java.io.IOException e){
            status.setText("Bulk capture is unavailable. Use Scan page for the open view.");
            return;
        }
        final long ticket=navigation;
        final String url=web.getUrl();
        web.evaluateJavascript("!!document.querySelector('a[href=\"/my-summoner/items\"]')", signedIn -> {
            if(destroyed||!foreground||ticket!=navigation||!url.equals(web.getUrl())||bulkCapture.active()||
                domFlow||unitPublishDialog||checkingSheets||STORE_WORK.get()||
                bulkCapture.rateLimited()||pendingAiExport!=null||!summonerPage())return;
            if(categoryBusy||checkpointBusy){
                status.setText("A page scan is saving. Tap Sync All when it finishes.");
                return;
            }
            if(!"true".equals(signedIn)){
                status.setText("Sign in to My Summoner before starting Sync All.");
                return;
            }
            if(unitBrowse.cancelPending())collectionGeneration++;
            cancelUnitSweep();
            cancelCategorySweep();
            stopBulkProbe();
            passiveCategoryTicket++;passiveWindowTicket++;
            stopCategoryWindowSignals(true);stopUnitWindowSignals(true);
            bulkCaptureStartMs=android.os.SystemClock.elapsedRealtime();
            activeBulkIntent=local?BulkIntent.LOCAL_EXPORT:BulkIntent.SYNC;
            if(!bulkCapture.start(source)){
                activeBulkIntent=null;
                categorySignalSuspended=false;
                updateUnitWindowSignals();
                updateCategoryWindowSignals();
                status.setText("Bulk capture could not start. Use Scan page for the open view.");
                return;
            }
            setDomScanLayout(true);
            status.setText(local?"Reading the normal Items page for local capture...":"Reading the normal Items page for bulk sync...");
        });
    }
    private String bulkInstallationKey(){
        android.content.SharedPreferences prefs=getPreferences(MODE_PRIVATE);
        String key=prefs.getString("bulk_installation_key","");
        if(key.matches("[0-9a-f]{64}"))return key;
        byte[] bytes=new byte[32];
        new java.security.SecureRandom().nextBytes(bytes);
        StringBuilder encoded=new StringBuilder(64);
        for(byte value:bytes)encoded.append(String.format(java.util.Locale.ROOT,"%02x",value&255));
        String generated=encoded.toString();
        return prefs.edit().putString("bulk_installation_key",generated).commit()?generated:"";
    }
    private void reviewBulk(ProvisionalUnitSnapshot snapshot,String summary){
        setDomScanLayout(false);
        if(destroyed||!foreground||!summonerPage()||!R73BulkCapture.ITEMS.equals(web.getUrl())||
            bulkCapture.rateLimited()||checkingSheets||STORE_WORK.get())return;
        final long ticket=navigation;
        final String target=getPreferences(MODE_PRIVATE).getString("approved_tracker","");
        if(!BULK_TRACKER.equals(target)){status.setText("The tracker approval changed. Use Check Sheets.");return;}
        bulkCaptureDurationMs=Math.max(0,android.os.SystemClock.elapsedRealtime()-bulkCaptureStartMs);
        final String scope=snapshot.rows().get(0).get(1);
        if(currentVerifiedRoster!=null&&!scope.equals(currentVerifiedRoster.rows().get(0).get(1)))currentVerifiedRoster=null;
        String cachedMarker=getPreferences(MODE_PRIVATE).getString("r87_roster_marker","");
        if(!cachedMarker.isEmpty()&&!cachedMarker.startsWith(target+":"+scope+":")){
            revokeSavedRoster();
            try{ProvisionalCheckpointFile.changeJournal(getApplicationContext()).delete();}catch(java.io.IOException ignored){}
            try{ProvisionalCheckpointFile.changeReceipt(getApplicationContext()).delete();}catch(java.io.IOException ignored){}
            getPreferences(MODE_PRIVATE).edit().remove("r84_confirmed_counts").remove("r84_confirmed_at").apply();
        }
        currentProfileObserved=R74BulkDelta.validScope(scope);
        currentBulkSummary=R84Dashboard.counts(snapshot);
        getPreferences(MODE_PRIVATE).edit().putString("bulk_last_coverage",summary).apply();
        refreshDashboard();
        if(R82SyncPolicy.permits(getPreferences(MODE_PRIVATE).getString("bulk_one_click",""),target,scope)){
            status.setText("One-click bulk sync: approved account and tracker.");
            pendingTracker=target;pendingUploadAccount=null;pendingProvisional=snapshot;pendingCategories=null;
            bulkAuthorizationStartMs=android.os.SystemClock.elapsedRealtime();
            startSheetsAuth();return;
        }
        status.setText("Bulk profile ready for review.");
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        TextView body=new TextView(this);
        int padding=(int)(20*getResources().getDisplayMetrics().density);
        body.setPadding(padding,padding,padding,0);
        body.setText(summary+"\nConfirm you are signed into the intended Revived account. A complete owned-copy membership manifest and an additive current/historical spreadsheet roster are saved after field verification. "+
            "Upload bulk sends the reviewed fields directly to BF Sync Observations v1 in the approved tracker. "+
            "Use Scan page for displayed details the profile did not supply.");
        LinearLayout content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);
        content.addView(body);
        CheckBox oneClick=new CheckBox(this);
        oneClick.setText("Remember this account and tracker for future Sync All taps (no background uploads).");
        oneClick.setEnabled(!R82SyncPolicy.consent(target,scope).isEmpty());
        content.addView(oneClick);
        scroll.addView(content);
        showUnitConsent(new AlertDialog.Builder(this).setTitle("Review bulk Sync All").setView(scroll)
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Upload bulk",(dialog,button)->{
                if(destroyed||!foreground||ticket!=navigation||!R73BulkCapture.ITEMS.equals(web.getUrl())||
                    bulkCapture.rateLimited()||checkingSheets||STORE_WORK.get()||
                    !target.equals(getPreferences(MODE_PRIVATE).getString("approved_tracker","")))return;
                if(oneClick.isChecked()&&!R82SyncPolicy.consent(target,scope).isEmpty())
                    getPreferences(MODE_PRIVATE).edit().putString("bulk_one_click",R82SyncPolicy.consent(target,scope)).apply();
                else getPreferences(MODE_PRIVATE).edit().remove("bulk_one_click").apply();
                pendingTracker=target;pendingUploadAccount=null;pendingProvisional=snapshot;pendingCategories=null;
                bulkAuthorizationStartMs=android.os.SystemClock.elapsedRealtime();
                startSheetsAuth();
            }));
    }
    private void syncRenderedPage(){
        if(domFlow||!foreground||unitPublishDialog||categoryBusy||checkingSheets||STORE_WORK.get()||checkpointBusy||
            bulkCapture.active()||bulkCapture.rateLimited()||!summonerPage())return;
        unitSweepNote="";passiveCategoryTicket++;
        if(!categoriesLoaded){resumeCategories(false,true);return;}
        if(R50DomUnitHost.allowedUrl(web.getUrl())){offerDomSync();return;}
        if(R52ItemHost.allowedUrl(web.getUrl())){offerItemSync();return;}
        if(accountRoute()){offerAccountSync();return;}
        if(R54OpenedEvidence.allowed(web.getUrl())){offerOpenedEvidence();return;}
        syncAllLegacy();
    }
    private void syncAllLegacy(){
        categorySignalSuspended=true;stopCategoryWindowSignals(true);
        if(collection!=null&&(collection.active()||collection.windowPaused())&&collection.isList(collectionPath(web.getUrl()))){
            scanCollectionList(false,true,true);return;
        }
        if(collection==null){probeUnitsForSync();return;}
        captureCategory(CaptureMode.SYNC);
    }
    /** Scan page on the exact normally opened Units list enters this path. */
    private boolean domCurrent(){
        return domFlow&&!destroyed&&foreground&&categoriesLoaded&&!checkingSheets&&!STORE_WORK.get()&&!categoryBusy&&!checkpointBusy&&domNav==navigation&&domGeneration==collectionGeneration&&domCategoryEpoch==categoryEpoch&&summonerPage()&&R50DomUnitHost.allowedUrl(web.getUrl())&&java.util.Objects.equals(domUrl,web.getUrl());
    }
    private void endDomFlow(){
        if(!domFlow)return;domPassiveOpened=false;domReviewAfter=false;domFlow=false;domLayoutPending=false;setDomScanLayout(false);collectionGeneration++;passiveWindowTicket++;passiveCategoryTicket++;
        AlertDialog old=domDialog;domDialog=null;if(old!=null&&old.isShowing())old.dismiss();
        unitPublishDialog=false;categorySignalSuspended=false;
    }
    private void cancelDomFlow(){
        if(!domFlow)return;
        endDomFlow();if(domHost!=null)domHost.cancel();if(itemHost!=null)itemHost.cancel();
        if(!destroyed&&status!=null)status.setText("Scan cancelled. Private observations retained.");
    }
    private boolean itemCurrent(){return domFlow&&!destroyed&&foreground&&categoriesLoaded&&!checkingSheets&&!STORE_WORK.get()&&!categoryBusy&&!checkpointBusy&&domNav==navigation&&domGeneration==collectionGeneration&&domCategoryEpoch==categoryEpoch&&summonerPage()&&R52ItemHost.allowedUrl(web.getUrl())&&java.util.Objects.equals(domUrl,web.getUrl());}
    private void offerItemSync(){
        if(domFlow||unitSweepActive||categorySweep!=null||!R52ItemHost.allowedUrl(web.getUrl()))return;
        domFlow=true;unitBrowse.cancelPending();passiveWindowTicket++;passiveCategoryTicket++;domNav=navigation;domGeneration=++collectionGeneration;domCategoryEpoch=categoryEpoch;domUrl=web.getUrl();categorySignalSuspended=true;stopUnitWindowSignals(true);stopCategoryWindowSignals(true);unitPublishDialog=true;
        if(batchCaptureConfirmed){beginItemBatchScan();return;}
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Scan opened item tab").setMessage("Confirm same intended account. Only the currently selected Items tab is scanned, including Spheres when selected. No automatic tab changes. This confirmation applies to item and account captures during this foreground session. Completed tabs are saved privately; use Upload batch once ready.").setNegativeButton("Cancel",null).setPositiveButton("Scan tab",(dialog,w)->beginItemBatchScan()).create();domDialog=d;d.setOnDismissListener(x->{if(domDialog==d){domDialog=null;if(domFlow&&!domLayoutPending&&!itemHost.active())endDomFlow();}});d.show();
    }
    private void beginItemBatchScan(){
        if(!itemCurrent()){cancelDomFlow();return;}
        batchCaptureConfirmed=true;domLayoutPending=true;setDomScanLayout(true);status.setText("Preparing item scan...");web.postDelayed(()->{if(!itemCurrent()||!domLayoutPending){if(domFlow)cancelDomFlow();return;}readSphereOrStartItemScan();},500);
    }
    /** The same explicit item/account consent covers a normally opened sphere dialog.
     * No reset/scroll if any modal is present, and no additional site requests. */
    private void readSphereOrStartItemScan(){
        if(!itemCurrent()||!domLayoutPending){cancelDomFlow();return;}
        final long run=domGeneration;final String js;
        try{js="(function(){"+collectionScript("r58_sphere_capture.js")+"\nreturn BFRSphereCapture.read(document);})()";}
        catch(java.io.IOException e){endDomFlow();status.setText("Sphere capture unavailable; prior drafts retained.");return;}
        final boolean[] finished={false};
        web.postDelayed(()->{if(!finished[0]&&itemCurrent()&&run==domGeneration){finished[0]=true;endDomFlow();status.setText("Item/dialog readiness timed out; prior drafts retained.");}},8000);
        web.evaluateJavascript(js,first->{
            if(finished[0]||!itemCurrent()||run!=domGeneration)return;
            try{
                if(first==null||first.length()>32768)throw new java.io.IOException("dialog response");
                org.json.JSONObject initial=new org.json.JSONObject(first);
                if(!initial.getBoolean("ok")&&"NO_DIALOG".equals(initial.optString("code"))){
                    finished[0]=true;domLayoutPending=false;itemHost.start();return;
                }
                if(!initial.getBoolean("ok")){finished[0]=true;String code=initial.optString("code","SPHERE_READ_FAILED");endDomFlow();status.setText("Dialog capture stopped: "+(code.matches("[A-Z_]{1,50}")?code:"SPHERE_READ_FAILED")+". Prior drafts retained.");return;}
                web.postDelayed(()->{if(finished[0]||!itemCurrent()||run!=domGeneration)return;web.evaluateJavascript(js,second->{
                    if(finished[0]||!itemCurrent()||run!=domGeneration)return;finished[0]=true;
                    try{
                        if(!first.equals(second))throw new java.io.IOException("unstable dialog");
                        org.json.JSONObject obj=new org.json.JSONObject(second);
                        org.json.JSONArray data=obj.getJSONArray("rows");if(data.length()<1||data.length()>65)throw new java.io.IOException("dialog rows");
                        java.util.List<java.util.Map<String,String>> rows=new java.util.ArrayList<>();
                        for(int i=0;i<data.length();i++){
                            org.json.JSONObject row=data.getJSONObject(i);java.util.Map<String,String> fields=new java.util.TreeMap<>();
                            java.util.Iterator<String> keys=row.keys();while(keys.hasNext()){String k=keys.next();Object v=row.get(k);if(!(v instanceof String))throw new java.io.IOException("dialog field");fields.put(k,(String)v);}rows.add(fields);
                        }
                        ProvisionalCategorySnapshot snapshot=R58SphereEvidence.create(domUrl,obj.getString("tab"),rows,System.currentTimeMillis());
                        String url=domUrl;boolean uploadView=domReviewAfter;endDomFlow();categorySignalSuspended=true;
                        keepCategory(snapshot,navigation,collectionGeneration,url,uploadView?CaptureMode.RENDERED_CATEGORY_UPLOAD:CaptureMode.RENDERED_CATEGORY_SYNC);
                    }catch(java.io.IOException|org.json.JSONException|RuntimeException e){endDomFlow();status.setText("Sphere evidence not confirmed; prior drafts retained.");}
                });},350);
            }catch(java.io.IOException|org.json.JSONException|RuntimeException e){finished[0]=true;endDomFlow();status.setText("Item scan could not start; prior drafts retained.");}
        });
    }
    private void offerDomSync(){
        if(domFlow||domHost==null||unitSweepActive||categorySweep!=null||!R50DomUnitHost.allowedUrl(web.getUrl()))return;
        final String target=getPreferences(MODE_PRIVATE).getString("approved_tracker","");
        domFlow=true;unitBrowse.cancelPending();passiveWindowTicket++;passiveCategoryTicket++;
        domNav=navigation;domGeneration=++collectionGeneration;domCategoryEpoch=categoryEpoch;domUrl=web.getUrl();
        categorySignalSuspended=true;stopUnitWindowSignals(true);stopCategoryWindowSignals(true);
        unitPublishDialog=true;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Sync Units")
            .setMessage("Confirm you are signed into the intended Revived account. Scan the normally opened, unfiltered Units list. No unit detail requests or automatic category navigation. Saved scans are provisional and must belong to this same account. "+(target.isEmpty()?"You may save privately; Check Sheets is required before upload.":"Review before sending to the approved tracker."))
            .setNegativeButton("Cancel",null)
            .setNeutralButton("Review saved",(d,w)->beginDomScan(true))
            .setPositiveButton("Scan Units",(d,w)->beginDomScan(false)).create();
        domDialog=dialog;
        dialog.setOnDismissListener(d->{if(domDialog==dialog){domDialog=null;if(domFlow&&!domHost.active()&&!domLayoutPending)endDomFlow();}});
        dialog.show();
    }
    private void beginDomScan(boolean historical){
        if(!domCurrent()){cancelDomFlow();return;}
        domHistorical=historical;
        if(historical){startDomHost(true);return;}
        // Native status text previously changed WebView height between windows.
        // Reserve a stable one-line status and hide bulky controls before reset.
        domLayoutPending=true;setDomScanLayout(true);status.setText("Preparing Units scan...");
        web.postDelayed(()->{if(!domCurrent()||!domLayoutPending){if(domFlow)cancelDomFlow();return;}domLayoutPending=false;startDomHost(false);},500);
    }
    private void startDomHost(boolean historical){
        try{if(historical)domHost.reviewLatest(true);else domHost.start(true);}
        catch(RuntimeException e){endDomFlow();status.setText("Unable to start saved or live Units scan. Private observations retained.");}
    }
    private void setDomScanLayout(boolean scanning){
        if(domScanLayout==scanning)return;domScanLayout=scanning;
        dashboardHeader.setVisibility(scanning?android.view.View.GONE:android.view.View.VISIBLE);
        for(LinearLayout b:domToolBars)b.setVisibility(scanning?android.view.View.GONE:android.view.View.VISIBLE);
        domCancelButton.setVisibility(scanning?android.view.View.VISIBLE:android.view.View.GONE);
        if(scanning){status.setSingleLine(true);status.setEllipsize(android.text.TextUtils.TruncateAt.END);}
        else{status.setSingleLine(false);status.setMaxLines(3);status.setEllipsize(android.text.TextUtils.TruncateAt.END);}

    }
    private void reviewDomResult(R50DomUnitSweep.Saved result,String changes){
        if(!domCurrent()||!result.listComplete){cancelDomFlow();return;}
        final ProvisionalUnitSnapshot snapshot;
        try{snapshot=ProvisionalUnitSnapshot.createDomList(result);}
        catch(java.io.IOException|RuntimeException e){endDomFlow();status.setText("Saved scan failed validation. Nothing sent.");return;}
        final String target=getPreferences(MODE_PRIVATE).getString("approved_tracker","");
        final java.util.List<ProvisionalCategorySnapshot> drafts=new java.util.ArrayList<>(categoryDrafts.values());
        final R67RosterMembership.Batch batch=R67RosterMembership.prepare(result,drafts);
        long latest=0;for(R50DomUnitSweep.Copy c:result.copies)latest=Math.max(latest,c.at);
        String message=(domHistorical?"Historical saved scan":"Fresh rendered scan")+": "+result.copies.size()+"/"+result.expected+" unique rendered copy IDs; original observation time "+new java.util.Date(latest)+".\n\nUnit list coverage matched, not verified account identity or server-authoritative inventory. Unit details are not included. "+changes+"\n\nSaved category observations are historical/provisional; confirm same intended account.\n"+categoryDraftSummary(drafts)+batch.summary()+"\n\nOnly BF Sync Observations v1 receives append-only rows. Unchanged list labels may be skipped when older matching records are verified in Sheets; the complete scan stays private. Their Sheets observation times are not refreshed. No deletions or manual tab changes.";
        if(abilityReference!=null)message+=abilityReference.review(result.copies);
        if(target.isEmpty()){endDomFlow();status.setText("Saved "+result.copies.size()+" unit copies privately. Use Check Sheets, then Scan page > Review saved.");return;}
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Review Units sync").setMessage(message)
            .setNegativeButton("Keep private",null)
            .setPositiveButton("Sync available",(d,w)->{
                if(!domCurrent()||!target.equals(getPreferences(MODE_PRIVATE).getString("approved_tracker",""))||!drafts.equals(new java.util.ArrayList<>(categoryDrafts.values()))){cancelDomFlow();return;}
                endDomFlow();
                pendingTracker=target;pendingUploadAccount=null;pendingProvisional=snapshot;pendingCategories=batch.drafts;startSheetsAuth();
            }).create();
        domDialog=dialog;dialog.setOnDismissListener(d->{if(domDialog==dialog){domDialog=null;endDomFlow();}});dialog.show();
    }
    /** Scan page can start the current rendered unit collection,
     * even if no detail has been visited. Never changes tabs or opens a unit. */
    /** Observe a normally opened page only. No navigation or hidden state. The
     * existing manifest, checkpoint matching and scroll guards still decide admission. */
    private void probeUnitsForBrowse(long ticket,long gen,String url){
        final String script;
        try{script=collectionScript("unit_capture.js");}catch(java.io.IOException e){captureCategory(CaptureMode.PASSIVE);return;}
        web.evaluateJavascript(script,raw->{
            if(!validCategoryView(ticket,gen,url)||!categorySignalEligible()||checkpointBusy||unitPublishDialog||collection!=null||!categoryBrowseScanEnabled||!unitBrowse.available())return;
            if(isRenderedUnitList(raw)&&unitBrowse.claim()){
                categorySignalSuspended=true;stopCategoryWindowSignals(true);
                scanCollectionList(false,false,false,false,true);
            }else captureCategory(CaptureMode.PASSIVE);
        });
    }
    private boolean isRenderedUnitList(String raw){
        try{if(raw!=null&&raw.length()<=3200000){org.json.JSONObject obj=new org.json.JSONObject(raw);int count=obj.getJSONArray("rows").length();return obj.getInt("version")==1&&"list".equals(obj.getString("kind"))&&UnitBrowseSession.manifest(count,obj.getInt("linked"),obj.getInt("distinctTargets"),obj.getInt("unlabeled"));}}
        catch(org.json.JSONException ignored){}
        return false;
    }
    private void probeUnitsForSync(){
        final String url=web.getUrl(),script;final long ticket=navigation,gen=collectionGeneration;
        try{script=collectionScript("unit_capture.js");}catch(java.io.IOException e){categoryCaptureFailure(CaptureMode.SYNC,"Unit list unavailable.");return;}
        web.evaluateJavascript(script,raw->{
            if(destroyed||!foreground||checkingSheets||categoryBusy||unitPublishDialog||STORE_WORK.get()||checkpointBusy||ticket!=navigation||gen!=collectionGeneration||collection!=null||!summonerPage()||!url.equals(web.getUrl()))return;
            if(isRenderedUnitList(raw)){
                if(categoriesLoaded&&automaticCategories){scanCollectionList(false,false,false,true);return;}
                categorySignalSuspended=false;updateCategoryWindowSignals();collectionMenu(true);return;
            }
            captureCategory(CaptureMode.SYNC);
        });
    }
    private void confirmCapturedBatch(ProvisionalUnitSnapshot units,long ticket,long gen,String url){
        confirmCapturedBatch(units,ticket,gen,url,"");
    }
    private void confirmCapturedBatch(ProvisionalUnitSnapshot units,long ticket,long gen,String url,String note){
        confirmCapturedBatch(units,ticket,gen,url,note,false);
    }
    private void confirmCapturedBatch(ProvisionalUnitSnapshot units,long ticket,long gen,String url,String note,boolean forceHistorical){
        if(!validCategoryView(ticket,gen,url)||checkpointBusy||unitPublishDialog)return;
        final boolean historicalUnits=units!=null&&(forceHistorical||collection==null||!collection.isList(collectionPath(url)));
        if(historicalUnits&&units!=lastDurableUnits)return;
        if(units==null&&categoryDrafts.isEmpty()){categoryCaptureFailure(CaptureMode.SYNC,"No validated observations to sync.");return;}
        final String target=getPreferences(MODE_PRIVATE).getString("approved_tracker","");
        if(target.isEmpty()){categoryCaptureFailure(CaptureMode.SYNC,"Use Check Sheets to authorize the designated tracker first.");return;}
        final java.util.List<ProvisionalCategorySnapshot> drafts=new java.util.ArrayList<>(categoryDrafts.values());
        final long epoch=categoryEpoch;
        StringBuilder message=new StringBuilder("Captured observations only; not complete inventory. Confirm same intended account. Previously saved views retain their original observation times.\n\nUNITS: "+(units==null?"NOT CAPTURED IN THIS BATCH (resume unit collection to include)":units.details+" detail observations, "+units.listOnly+" list-only observations"+(historicalUnits?" (historical saved unit observations; not freshly rechecked)":"")));
        if(!note.isEmpty())message.append("\n\n").append(note);
        if(units==null&&!historicalUnitNote.isEmpty())message.append("\n").append(historicalUnitNote);
        message.append("\n").append(categoryDraftSummary(drafts));
        message.append("\n\nOnly BF Sync Observations v1 in the approved tracker receives provisional append-only rows. No verified account or copy identity.");
        showUnitConsent(new AlertDialog.Builder(this).setTitle("Sync rendered observations?").setMessage(message.toString()).setNegativeButton("Cancel",null).setPositiveButton("Sync available",(d,w)->{
            if(destroyed||checkingSheets||STORE_WORK.get()||categoryBusy||(historicalUnits&&units!=lastDurableUnits)||epoch!=categoryEpoch||ticket!=navigation||gen!=collectionGeneration||!summonerPage()||!url.equals(web.getUrl())||!drafts.equals(new java.util.ArrayList<>(categoryDrafts.values()))||!target.equals(getPreferences(MODE_PRIVATE).getString("approved_tracker","")))return;
            pendingTracker=target;pendingUploadAccount=null;pendingProvisional=units;pendingCategories=drafts;startSheetsAuth();
        }));
    }
    /** Persist and read back the exact V3/V4 migration before presenting upload consent.
     * A prior saved detail count alone does not prove the new ledger is durable. */
    private void persistBeforeUnitUpload(GuidedUnitCollection current,long ticket,long gen,String url,boolean all){
        if(checkpointBusy||current!=collection||!current.active())return;
        lastDurableUnits=null;unitWriteEpoch++;
        final byte[] bytes;final int count=current.captured(),listCount=current.listObservations();
        try{bytes=current.checkpoint();}catch(java.io.IOException|RuntimeException e){checkpointError=true;status.setText(collectionStatus(current));return;}
        checkpointBusy=true;final long action=++checkpointAction;
        final ProvisionalCheckpointFile disk=new ProvisionalCheckpointFile(getApplicationContext());
        status.setText("Saving rechecked provisional unit ledger before sync...");
        CHECKPOINT_IO.execute(()->{
            boolean ok=false;try{disk.write(bytes);ok=true;}catch(java.io.IOException|RuntimeException ignored){}
            final boolean saved=ok;runOnUiThread(()->{
                if(destroyed||action!=checkpointAction)return;
                checkpointBusy=false;if(collection!=current)return;
                checkpointError=!saved;if(saved){savedCount=count;savedListCount=listCount;lastSavedUnitHash=EvidenceStore.hash(bytes);}status.setText(collectionStatus(current));
                if(saved&&foreground&&!checkingSheets&&!STORE_WORK.get()&&!categoryBusy&&ticket==navigation&&gen==collectionGeneration&&current.active()&&count==current.captured()&&listCount==current.listObservations()&&summonerPage()&&url.equals(web.getUrl()))confirmProvisionalUpload(current,ticket,gen,url,all);
            });
        });
    }
    /** Owner reviews an immutable, freshly rechecked subset before any Sheets write. */
    private void confirmProvisionalUpload(GuidedUnitCollection current,long ticket,long gen,String url,boolean all){
        final String target=getPreferences(MODE_PRIVATE).getString("approved_tracker","");
        if(target.isEmpty()){status.setText("Use Check Sheets to authorize and verify your designated tracker first.");return;}
        if(checkpointError||savedCount!=current.captured()||savedListCount!=current.listObservations()){status.setText("Private observation save is not confirmed; retry the checkpoint save.");saveCheckpoint(current);return;}
        final ProvisionalUnitSnapshot snapshot;
        try{snapshot=current.provisionalInventorySnapshot();}
        catch(java.io.IOException|RuntimeException e){status.setText("No matching captured subset available; nothing sent.");return;}
        lastDurableUnits=snapshot;historicalUnitNote="";
        if(all){confirmCapturedBatch(snapshot,ticket,gen,url,unitSweepNote);return;}
        showUnitConsent(new AlertDialog.Builder(this).setTitle("Sync captured units as provisional?")
            .setMessage(snapshot.details+" captured details; "+snapshot.listOnly+" list-only observations; "+snapshot.labels+" rendered labels.\n\nDesignated tracker ID: "+target+"\nOnly BF Sync Observations v1 receives append-only PROVISIONAL rows. Account, copy identity and full inventory coverage are unverified. Original observation times are retained. No changes to game or manual tracker tabs.")
            .setNegativeButton("Cancel",null).setPositiveButton("Sync captured",(d,w)->{
                if(destroyed||checkingSheets||STORE_WORK.get()||collection!=current||!current.active()||ticket!=navigation||gen!=collectionGeneration||!summonerPage()||!url.equals(web.getUrl())||!target.equals(getPreferences(MODE_PRIVATE).getString("approved_tracker",""))){status.setText("Collection or tracker changed. Retry sync.");return;}
                pendingTracker=target;pendingUploadAccount=null;pendingProvisional=snapshot;pendingCategories=null;startSheetsAuth();
            }));
    }
    private void restoreOrStart(GuidedUnitCollection fresh,long ticket,long gen,String url,boolean syncAfterRestore,boolean browse){
        checkpointBusy=true;final long action=++checkpointAction;
        final ProvisionalCheckpointFile disk=new ProvisionalCheckpointFile(getApplicationContext());
        status.setText("Checking private provisional checkpoint...");
        CHECKPOINT_IO.execute(()->{
            boolean ok=false;
            try{byte[] bytes=disk.read();if(bytes!=null)fresh.restore(bytes);ok=true;}
            catch(java.io.IOException|RuntimeException ignored){}
            final boolean accepted=ok;
            runOnUiThread(()->{
                if(destroyed||action!=checkpointAction)return;
                checkpointBusy=false;
                if(!foreground||ticket!=navigation||gen!=collectionGeneration||collection!=null||!summonerPage()||!url.equals(web.getUrl())||browse&&!unitBrowse.pending())return;
                if(!accepted){if(browse){unitBrowse.cancelPending();categorySignalSuspended=false;updateCategoryWindowSignals();}status.setText("Saved collection could not be matched or read. It was not overwritten. Return to a matching window or explicitly delete saved data.");return;}
                collection=fresh;savedCount=fresh.restored();savedListCount=fresh.listObservations();lastSavedUnitHash=null;lastDurableUnits=null;historicalUnitNote="";unitWriteEpoch++;checkpointError=false;
                status.setText(collectionStatus(fresh));
                scanCollectionList(false,syncAfterRestore,syncAfterRestore,false,browse);
            });
        });
    }
    private void saveCheckpoint(GuidedUnitCollection c){
        if(c!=collection||!c.active())return;
        final byte[] bytes;final int count=c.captured(),listCount=c.listObservations();
        try{bytes=c.checkpoint();}catch(java.io.IOException|RuntimeException e){checkpointError=true;status.setText(collectionStatus(c));return;}
        final byte[] hash=EvidenceStore.hash(bytes);
        ProvisionalUnitSnapshot candidate=null;try{candidate=c.provisionalInventorySnapshot();}catch(java.io.IOException|RuntimeException ignored){}
        final ProvisionalUnitSnapshot ready=candidate;
        if(!checkpointError&&java.util.Arrays.equals(lastSavedUnitHash,hash)){if(ready!=null)lastDurableUnits=ready;return;}
        final long write=++unitWriteEpoch;lastDurableUnits=null;
        final ProvisionalCheckpointFile disk=new ProvisionalCheckpointFile(getApplicationContext());
        CHECKPOINT_IO.execute(()->{
            boolean ok=false;try{disk.write(bytes);ok=true;}catch(java.io.IOException|RuntimeException ignored){}
            final boolean saved=ok;
            runOnUiThread(()->{if(!destroyed&&collection==c){checkpointError=!saved;if(saved){savedCount=count;savedListCount=listCount;lastSavedUnitHash=hash;}if(write==unitWriteEpoch)lastDurableUnits=saved?ready:null;if(!unitSweepActive&&categorySweep==null)status.setText(collectionStatus(c));}});
        });
    }
    private void confirmDeleteCheckpoint(){
        new AlertDialog.Builder(this).setTitle("Delete provisional collection?")
            .setMessage("Deletes this app's temporary and saved provisional unit observations, not your game account or verified inventory.")
            .setNegativeButton("Keep",null).setPositiveButton("Delete",(d,w)->{discardCollection();deleteCheckpoint();}).show();
    }
    private void deleteCheckpoint(){
        checkpointBusy=true;final long action=++checkpointAction;
        final ProvisionalCheckpointFile disk=new ProvisionalCheckpointFile(getApplicationContext());
        CHECKPOINT_IO.execute(()->{
            boolean ok=false;try{disk.delete();ok=true;}catch(java.io.IOException|RuntimeException ignored){}
            final boolean deleted=ok;
            runOnUiThread(()->{if(!destroyed&&action==checkpointAction){checkpointBusy=false;savedCount=0;savedListCount=0;lastSavedUnitHash=null;checkpointError=!deleted;if(!deleted)status.setText("Saved collection deletion could not be verified. Retry Delete saved.");else if(!clearing)status.setText("Provisional collection deleted.");}});
        });
    }
    private String collectionStatus(GuidedUnitCollection c){return "Collection: "+c.listObservations()+" list observations ("+c.namedListObservations()+" catalog names), "+c.captured()+"/"+c.size()+" candidate details; current window "+c.currentWindowSize()+"; "+c.optionalObservations()+" optional fields; "+c.failed()+" errors; "+c.comparisons()+" matching list checks; saved details "+savedCount+", saved list rows "+savedListCount+(checkpointError?" (save failed)":"")+(c.windowPaused()?"; paused, saved observations retained. Recheck original Units list.":c.active()?(c.exactWindow()?".":"; matching captured subset, export only."):"; stopped.");}
    private void scheduleCollectionCapture(){
        if(collection==null||!foreground||!summonerPage()||checkingSheets||STORE_WORK.get())return;
        final String url=web.getUrl(),path=collectionPath(url);
        if(!collection.needs(path))return;
        final GuidedUnitCollection current=collection;
        final long gen=++collectionGeneration,ticket=navigation;
        status.setText("Collecting visible detail locally...");
        web.postDelayed(()->attemptCollectionCapture(current,ticket,gen,url,path,1),850);
    }
    private boolean validCollectionAttempt(GuidedUnitCollection current,long ticket,long gen,String url,String path){
        return !destroyed&&foreground&&!checkingSheets&&!STORE_WORK.get()&&collection==current&&ticket==navigation&&gen==collectionGeneration&&summonerPage()&&url.equals(web.getUrl())&&current.needs(path);
    }
    private void attemptCollectionCapture(GuidedUnitCollection current,long ticket,long gen,String url,String path,int attempt){
        if(!validCollectionAttempt(current,ticket,gen,url,path))return;
        final String script;
        try{
            // Use the previous parser's ambiguity gate before the evidence fallback.
            script="(function(){const first="+collectionScript("unit_capture.js")+"; if(!first)return null; let result=null; if(first.kind==='detail')result={version:1,kind:'full',fields:first.fields}; else if(first.kind==='unsupported'&&first.reason==='layout_mismatch')result="+collectionScript("detail_evidence.js")+"; if(!result)return null; const core=result.kind==='full'?result.fields:result.partialFields; if(core){try{result.optionalFields="+collectionScript("detail_optional.js").replace("null /* R18_CORE */","core")+";}catch(e){}try{const gear="+collectionScript("equipped_spheres.js")+";if(gear)result.optionalFields=Object.assign({},result.optionalFields||{},gear);}catch(e){}}return result;})()";
        }
        catch(java.io.IOException e){current.fail(path);status.setText(collectionStatus(current));return;}
        web.evaluateJavascript(script,raw->{
            if(!validCollectionAttempt(current,ticket,gen,url,path))return;
            try{
                if(raw==null||raw.length()>100000)throw new org.json.JSONException("size");
                org.json.JSONObject obj=new org.json.JSONObject(raw);
                if(obj.getInt("version")!=1)throw new org.json.JSONException("version");
                boolean full="full".equals(obj.getString("kind"));
                if(!full&&(!"evidence".equals(obj.getString("kind"))||!"label_neighborhoods".equals(obj.getString("reason"))||obj.getJSONArray("conflicts").length()!=0))throw new org.json.JSONException("evidence");
                org.json.JSONObject fields=obj.getJSONObject("fields"),partial=full?fields:obj.getJSONObject("partialFields");
                if(!full&&partial.length()!=GuidedUnitCollection.CORE.size())throw new org.json.JSONException("field count");
                java.util.Map<String,String> values=new java.util.LinkedHashMap<>();
                for(String key:GuidedUnitCollection.CORE){String v=partial.getString(key);if(!v.equals(fields.getString(key)))throw new org.json.JSONException("field disagreement");values.put(key,!full&&"level".equals(key)?"UNKNOWN":v);}
                // Optional enrichment never invalidates the supported core observations.
                org.json.JSONObject optional=obj.optJSONObject("optionalFields");
                if(optional!=null){
                    java.util.Map<String,String> enriched=new java.util.LinkedHashMap<>(values);
                    java.util.Iterator<String> names=optional.keys();
                    boolean safe=true;
                    while(names.hasNext()){
                        String key=names.next();Object v=optional.opt(key);
                        if(!GuidedUnitCollection.OPTIONAL.contains(key)||!(v instanceof String)||!GuidedUnitCollection.validField(key,(String)v)){safe=false;break;}
                        enriched.put(key,(String)v);
                    }
                    if(safe&&GuidedUnitCollection.validFields(enriched))values=enriched;
                }
                if(current.accept(path,values)){status.setText(collectionStatus(current));saveCheckpoint(current);return;}
            }catch(org.json.JSONException ignored){}
            if(attempt<3)web.postDelayed(()->attemptCollectionCapture(current,ticket,gen,url,path,attempt+1),1000);
            else{current.fail(path);status.setText(collectionStatus(current)+" Retry by reopening the detail.");}
        });
    }
    @Override protected void onResume(){super.onResume();foreground=true;if(web!=null){scheduleCollectionCapture();schedulePassiveUnitWindow();updateUnitWindowSignals();updateCategoryWindowSignals();}}
    @Override protected void onPause(){cancelDomFlow();batchCaptureConfirmed=false;bulkCapture.fail("Bulk sync stopped when the app left the foreground.");stopBulkProbe();unitBrowse.disable();cancelCategorySweep();cancelUnitSweep();categoryBrowseScanEnabled=false;categoryBrowseVisits.clear();categorySignalSuspended=false;stopUnitWindowSignals(true);stopCategoryWindowSignals(true);passiveCategoryTicket++;foreground=false;collectionGeneration++;super.onPause();}
    private void inspectPage() {
        if(!summonerPage()) { status.setText("Open a loaded My Summoner page first."); return; }
        final long ticket=navigation;
        final String url=web.getUrl();
        final String script;
        try(java.io.InputStream in=getAssets().open("page_probe.js");java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()) {
            byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>32768)throw new java.io.IOException("asset limit");out.write(b,0,n);}
            script=new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8);
        }catch(java.io.IOException e){status.setText("Page inspection unavailable.");return;}
        web.evaluateJavascript(script, raw -> {
            if(destroyed||ticket!=navigation||!summonerPage()||!url.equals(web.getUrl()))return;
            try {
                if(raw==null||raw.length()>8192)throw new org.json.JSONException("invalid probe");
                org.json.JSONObject result=new org.json.JSONObject(raw);
                if(result.getInt("version")!=1)throw new org.json.JSONException("version");
                StringBuilder summary=new StringBuilder("Visible page structure (not inventory counts):");
                for(String key:new String[]{"tables","rows","lists","listItems","tabs"}) {
                    int v=result.getInt(key);if(v<0||v>10000)throw new org.json.JSONException("count");
                    summary.append("\n").append(key).append(": ").append(v);
                }
                java.util.Set<String> allowed=new java.util.HashSet<>(java.util.Arrays.asList("units","spheres","items","squads","account","inventory","name","id","unit id","copy id","instance id","type","level","rarity","element","quantity","count","equipped","leader","member","bb","sbb","sp","imps","elgif","lock","next","previous"));
                org.json.JSONArray labels=result.getJSONArray("labels");if(labels.length()>allowed.size())throw new org.json.JSONException("labels");
                java.util.Set<String> found=new java.util.TreeSet<>();
                for(int i=0;i<labels.length();i++){String label=labels.getString(i);if(allowed.contains(label))found.add(label);}
                summary.append("\nLabels: ").append(found.toString());
                String message=summary.toString();
                new AlertDialog.Builder(this).setTitle("Page inspection").setMessage(message)
                    .setPositiveButton("Close",null).setNeutralButton("Copy summary",(d,w)->{
                        android.content.ClipboardManager cm=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                        if(cm!=null)cm.setPrimaryClip(android.content.ClipData.newPlainText("BF page structure",message));
                    }).show();
            }catch(org.json.JSONException e){status.setText("No supported page structure result. No account data captured.");}
        });
    }
    /** Provisional visible-data capture. Never a verified inventory journal or upload. */
    private void captureUnits() {
        if(checkingSheets||STORE_WORK.get()||!summonerPage()){status.setText("Open your loaded Units page or a unit detail first.");return;}
        final long ticket=navigation;
        final String url=web.getUrl();
        new AlertDialog.Builder(this).setTitle("Preview visible unit data?")
            .setMessage("Reads the current rendered unit list or detail fields locally. No game changes, account credentials, or Google Sheets writes. Copy identities are not yet verified.")
            .setNegativeButton("Cancel",null).setPositiveButton("Capture",(d,w)->{
                if(destroyed||ticket!=navigation||!summonerPage()||!url.equals(web.getUrl()))return;
                final String script;
                try(java.io.InputStream in=getAssets().open("unit_capture.js");java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
                    byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>32768)throw new java.io.IOException("asset limit");out.write(b,0,n);}
                    script=new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8);
                }catch(java.io.IOException e){status.setText("Unit capture unavailable.");return;}
                final String prior=previousDetailPath;
                final String input=prior==null?"null":org.json.JSONObject.quote(prior);
                web.evaluateJavascript(script.replace("null /* R11_PREVIOUS_DETAIL */",input),raw->{
                    if(destroyed||ticket!=navigation||!summonerPage()||!url.equals(web.getUrl()))return;
                    try{
                        if(raw==null||raw.length()>1600000)throw new org.json.JSONException("capture size");
                        org.json.JSONObject result=new org.json.JSONObject(raw);
                        if(result.getInt("version")!=1)throw new org.json.JSONException("version");
                        String kind=result.getString("kind");
                        String summary;
                        StringBuilder preview=new StringBuilder();
                        if("list".equals(kind)){
                            org.json.JSONArray rows=result.getJSONArray("rows");
                            int linked=result.getInt("linked"),distinct=result.getInt("distinctTargets"),unlabeled=result.getInt("unlabeled"),n=rows.length();
                            if(n<1||n>2500||linked<0||linked>n||distinct<0||distinct>linked||unlabeled<0||unlabeled>n)throw new org.json.JSONException("counts");
                            int blank=0,total=0;
                            for(int i=0;i<n;i++){
                                String value=rows.getString(i);
                                total+=value.length();
                                if(value.length()>512||total>250000)throw new org.json.JSONException("row size");
                                if(value.isEmpty())blank++;
                                preview.append(i+1).append(". ").append(value.isEmpty()?"[no visible text]":value).append("\n");
                            }
                            if(blank!=unlabeled)throw new org.json.JSONException("blank count");
                            int routeMatches=result.optInt("previousDetailMatches",-1);
                            if(prior!=null&&(routeMatches<0||routeMatches>linked)||prior==null&&result.has("previousDetailMatches"))throw new org.json.JSONException("route count");
                            summary="Unit list capture preview\nRendered entries: "+n+"\nEntries with text: "+(n-unlabeled)+"\nEntries with one candidate detail link: "+linked+"\nDistinct candidate links: "+distinct+"\nCoverage and stable copy identities: unverified";
                            if(prior!=null){summary+="\nPreviously opened detail matching visible links: "+routeMatches;previousDetailPath=null;}
                        }else if("detail".equals(kind)){
                            org.json.JSONObject fields=result.getJSONObject("fields");
                            String[] allowed={"level","type","rarity","hp","hp_imps","atk","atk_imps","def","def_imps","rec","rec_imps","cost","sp_spent","sp_capacity","bb_level","sbb_level","catalog_unit_id","squad_assignments"};
                            java.util.List<String> found=new java.util.ArrayList<>();
                            for(String key:allowed)if(fields.has(key)){
                                String value=fields.getString(key);
                                if(value.isEmpty()||value.length()>("squad_assignments".equals(key)?160:64))throw new org.json.JSONException("field size");
                                if("catalog_unit_id".equals(key)&&!value.matches("[0-9]{1,10}"))throw new org.json.JSONException("catalog ID");
                                if("squad_assignments".equals(key)&&!value.matches("(?:Raid squad|Squad) [1-9][0-9]?(?:; (?:Raid squad|Squad) [1-9][0-9]?){0,9}"))throw new org.json.JSONException("squad assignment");
                                found.add(key);preview.append(key).append(": ").append(value).append("\n");
                            }
                            if(found.size()!=fields.length()||!found.containsAll(java.util.Arrays.asList("level","type","rarity","hp","atk","def","rec"))||!(found.contains("cost")||found.contains("sp_spent")||found.contains("bb_level")||found.contains("sbb_level")))throw new org.json.JSONException("field shape");
                            if(found.contains("sp_spent")!=found.contains("sp_capacity"))throw new org.json.JSONException("SP pair");
                            Uri detail=Uri.parse(url);
                            String path=detail.getEncodedPath();
                            previousDetailPath=trusted(detail)&&detail.getEncodedQuery()==null&&detail.getEncodedFragment()==null&&path!=null&&path.matches("/my-summoner/[A-Za-z0-9_./-]{1,512}")?path:null;
                            summary="Unit detail capture preview\nFields captured: "+found.size()+"\nField labels: "+found+"\nCatalog ID is not an owned-copy ID.\nCopy identity: unverified";
                        }else if("unsupported".equals(kind)){
                            String reason=result.optString("reason","");
                            java.util.List<String> allowed=java.util.Arrays.asList("layout_limit","ambiguous_detail","layout_mismatch","row_limit","unsafe_row","text_limit");
                            if("layout_mismatch".equals(reason)||"ambiguous_detail".equals(reason)){inspectDetailEvidence(ticket,url,reason);return;}
                            showCapturePreview("No supported unit capture. Reason: "+(allowed.contains(reason)?reason:"unknown"),"No data saved or sent.");return;
                        }else throw new org.json.JSONException("kind");
                        showCapturePreview(summary,preview.toString());
                    }catch(org.json.JSONException e){showCapturePreview("Unit capture unavailable: invalid or unsupported rendered result.","No data saved or sent.");}
                });
            }).show();
    }
    /** Fallback evidence is local/provisional. Clipboard contains only fixed vocabulary and bounded counts. */
    private void inspectDetailEvidence(long ticket,String url,String failure) {
        if(destroyed||ticket!=navigation||!summonerPage()||!url.equals(web.getUrl()))return;
        final String script;
        try(java.io.InputStream in=getAssets().open("detail_evidence.js");java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
            byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>32768)throw new java.io.IOException("asset limit");out.write(b,0,n);}
            script=new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8);
        }catch(java.io.IOException e){showCapturePreview("Detail evidence unavailable: asset read failed.","Nothing saved or uploaded.");return;}
        web.evaluateJavascript(script,raw->{
            if(destroyed||ticket!=navigation||!summonerPage()||!url.equals(web.getUrl()))return;
            try{
                if(raw==null||raw.length()>100000)throw new org.json.JSONException("evidence size");
                org.json.JSONObject result=new org.json.JSONObject(raw);
                if(result.getInt("version")!=1||!"evidence".equals(result.getString("kind")))throw new org.json.JSONException("evidence kind");
                String reason=result.getString("reason");
                if(!java.util.Arrays.asList("node_limit","no_recognized_labels","label_neighborhoods").contains(reason))throw new org.json.JSONException("reason");
                int scanned=result.getInt("scanned");
                if(scanned<0||scanned>30000)throw new org.json.JSONException("scanned");
                java.util.Set<String> labels=new java.util.HashSet<>(java.util.Arrays.asList("SBB LV","BB LV","SBB","BB","LEVEL","LV","HP","ATK","DEF","REC","COST","SP","TYPE","RARITY","IMPS","IMP"));
                java.util.Set<String> tags=new java.util.HashSet<>(java.util.Arrays.asList("DIV","SPAN","P","DT","DD","LI","UL","OL","SECTION","ARTICLE","DL","STRONG","B","SMALL","LABEL","TD","TH","TR","H1","H2","H3","H4","A","MAIN","OTHER"));
                java.util.Set<String> tokens=new java.util.HashSet<>(java.util.Arrays.asList("SBB_LV","BB_LV","SBB","BB","LEVEL","LV","HP","ATK","DEF","REC","COST","SP","TYPE","RARITY","IMPS","IMP","MAX","ANIMA","BREAKER","GUARDIAN","ORACLE","LORD","REX","ALPHA","OMNI","GLOBAL","JP","EU","KR","FEMALE","MALE","UNKNOWN","GENDERLESS","NUM","NUM_GROUPED","PLUS","SLASH","COLON","DOT","COMMA","MID","BULLET","BAR","STAR","PERCENT","OPEN","CLOSE","EQUAL","DASH","OTHER"));
                java.util.List<String> keys=java.util.Arrays.asList("hp","atk","def","rec","cost","sp","level","bb_level","sbb_level","type","rarity");
                org.json.JSONArray samples=result.getJSONArray("samples");
                if(samples.length()>48)throw new org.json.JSONException("samples");
                StringBuilder summary=new StringBuilder("Detail layout evidence R12\nParser failure: ").append(failure).append("\nEvidence status: ").append(reason).append("\nRecognized label elements: ").append(scanned).append("\nNeighborhood samples: ").append(samples.length());
                for(int i=0;i<samples.length();i++){
                    org.json.JSONObject item=samples.getJSONObject(i);
                    String label=item.getString("label"),tag=item.getString("tag"),parent=item.getString("parent"),shape=item.getString("shape");
                    int depth=item.getInt("depth"),children=item.getInt("children");
                    if(!labels.contains(label)||!tags.contains(tag)||!tags.contains(parent)||depth<0||depth>3||children<0||children>99||shape.length()>500)throw new org.json.JSONException("sample");
                    String[] parts=shape.split(" ",-1);
                    if(parts.length>32)throw new org.json.JSONException("shape");
                    for(String part:parts)if(!tokens.contains(part))throw new org.json.JSONException("token");
                    summary.append("\n").append(label).append(" | ").append(tag).append("/").append(parent).append(" d=").append(depth).append(" c=").append(children).append(" | ").append(shape);
                }
                org.json.JSONObject fields=result.getJSONObject("fields");
                org.json.JSONArray conflicts=result.getJSONArray("conflicts");
                if(conflicts.length()>keys.size()||fields.length()>keys.size())throw new org.json.JSONException("candidate count");
                java.util.List<String> found=new java.util.ArrayList<>(),conflicted=new java.util.ArrayList<>();
                StringBuilder preview=new StringBuilder("Unverified independent candidates (local preview only):\n");
                for(String key:keys)if(fields.has(key)){
                    String v=fields.getString(key);
                    String grammar="(?:[0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12})";
                    if("sp".equals(key))grammar="[0-9]{1,4}/[0-9]{1,4}";
                    else if("level".equals(key))grammar="(?i:MAX|[0-9]{1,4})";
                    else if("type".equals(key))grammar="(?i:Anima|Breaker|Guardian|Oracle|Lord|Rex|Alpha)";
                    else if("rarity".equals(key))grammar="(?i:Omni\\+?[0-9]*|[1-8][★☆])";
                    else if("bb_level".equals(key)||"sbb_level".equals(key))grammar="[0-9]{1,3}";
                    if(v.length()>64||!v.matches(grammar))throw new org.json.JSONException("candidate value");
                    found.add(key);preview.append(key).append(": ").append(v).append("\n");
                }
                if(found.size()!=fields.length())throw new org.json.JSONException("unknown candidate");
                for(int i=0;i<conflicts.length();i++){
                    String key=conflicts.getString(i);
                    if(!keys.contains(key)||conflicted.contains(key)||found.contains(key))throw new org.json.JSONException("conflict");
                    conflicted.add(key);
                }
                if(result.has("partialFields")){
                    org.json.JSONObject partial=result.getJSONObject("partialFields");
                    java.util.List<String> core=java.util.Arrays.asList("hp","atk","def","rec","cost","level");
                    if(partial.length()!=core.size()||!conflicted.isEmpty()||!"label_neighborhoods".equals(reason))throw new org.json.JSONException("partial fields");
                    StringBuilder local=new StringBuilder("Partial detail observations (local only):\n");
                    for(String key:core){
                        String v=partial.getString(key);
                        if(!found.contains(key)||!v.equals(fields.getString(key)))throw new org.json.JSONException("partial disagreement");
                        local.append(key).append(": ").append("level".equals(key)?"unknown (unattributed page-level candidate)":v).append("\n");
                    }
                    if("layout_mismatch".equals(failure)){
                        Uri detail=Uri.parse(url);
                        String path=detail.getEncodedPath();
                        previousDetailPath=trusted(detail)&&detail.getEncodedQuery()==null&&detail.getEncodedFragment()==null&&path!=null&&path.matches("/my-summoner/[A-Za-z0-9_./-]{1,512}")?path:null;
                        showCapturePreview("Partial unit detail capture R39\nFields captured: "+(core.size()-1)+"\nLevel withheld: fallback evidence does not establish unit-level attribution.\nUnresolved: level, type, rarity, Imps, SP, BB/SBB, equipment and copy identity.\nRoute comparison ready: "+(previousDetailPath!=null?"yes":"no")+"\nNo inventory saved or uploaded.",local.toString());
                        return;
                    }
                }
                summary.append("\nCandidate labels: ").append(found).append("\nConflicting labels: ").append(conflicted).append("\nNumbers and unknown text masked; no inventory saved.");
                showCapturePreview(summary.toString(),preview.toString());
            }catch(org.json.JSONException e){showCapturePreview("Detail evidence rejected: unexpected result shape.","Nothing saved or uploaded.");}
        });
    }
    private void showCapturePreview(String summary,String values){
        status.setText("Provisional unit preview only; no inventory saved or uploaded.");
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);
        TextView display=new TextView(this);display.setPadding(24,12,24,12);
        display.setText(summary+"\n\n"+values);scroll.addView(display);
        new AlertDialog.Builder(this).setTitle("Unit capture preview").setView(scroll)
            .setPositiveButton("Close",null).setNeutralButton("Copy summary",(d,w)->{
                android.content.ClipboardManager cm=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                if(cm!=null)cm.setPrimaryClip(android.content.ClipData.newPlainText("BF capture summary",summary));
            }).show();
    }
    /** Metadata only. Never downloads or installs updates, never follows redirects. */
    private void checkUpdates(){
        if(checkingUpdates)return;
        if(!"com.hmoobgod.bfrevivedsync".equals(getPackageName())){
            new AlertDialog.Builder(this).setTitle("Diagnostic package")
                .setMessage("This diagnostic build cannot upgrade to the canonical signed package in place. Future release updates require the permanent owner signing key.")
                .setPositiveButton("Open release page",(d,w)->openExternal(Uri.parse(ReleasePolicy.PAGE))).setNegativeButton("Close",null).show();return;
        }
        final int version;
        try{version=getPackageManager().getPackageInfo(getPackageName(),0).versionCode;}
        catch(android.content.pm.PackageManager.NameNotFoundException e){status.setText("Installed version unavailable.");return;}
        checkingUpdates=true;status.setText("Checking published release metadata...");
        new Thread(()->{
            String message="Update check unavailable.";String release=null;
            javax.net.ssl.HttpsURLConnection conn=null;
            try{
                conn=(javax.net.ssl.HttpsURLConnection)new java.net.URL(ReleasePolicy.API).openConnection();
                conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(10000);conn.setReadTimeout(10000);
                conn.setRequestProperty("Accept","application/vnd.github+json");
                conn.setRequestProperty("User-Agent","BF-Revived-Sync");
                int code=conn.getResponseCode();
                if(code==404)message="No published canonical release found.";
                else if(code==200){
                    byte[] bytes;
                    try(java.io.InputStream in=conn.getInputStream();java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
                        byte[] b=new byte[4096];int k;while((k=in.read(b))!=-1){if(out.size()+k>262144)throw new java.io.IOException("metadata limit");out.write(b,0,k);}bytes=out.toByteArray();
                    }
                    org.json.JSONObject o=new org.json.JSONObject(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
                    String tag=o.getString("tag_name"),page=o.getString("html_url");
                    org.json.JSONArray assets=o.getJSONArray("assets");
                    if(assets.length()>100)throw new java.io.IOException("asset limit");
                    int matches=0;boolean accepted=false;
                    for(int i=0;i<assets.length();i++){
                        org.json.JSONObject item=assets.getJSONObject(i);
                        if(ReleasePolicy.ASSET.equals(item.optString("name"))){matches++;
                            accepted=ReleasePolicy.eligible(version,tag,o.getBoolean("draft"),o.getBoolean("prerelease"),page,item.optString("name"),item.optString("digest"),item.optLong("size",-1))&&"uploaded".equals(item.optString("state"));
                        }
                    }
                    if(matches==1&&accepted){release=page;message="Newer canonical release metadata found. APK signature has not been verified by this check. Use Android's normal installer only for a trusted owner-signed release.";}
                    else if(ReleasePolicy.version(tag)>0&&ReleasePolicy.version(tag)<=version)message="No newer canonical version reported.";
                    else message="No eligible canonical update metadata.";
                }
            }catch(java.io.IOException|org.json.JSONException|RuntimeException ignored){}
            finally{if(conn!=null)conn.disconnect();}
            final String shown=message,link=release;
            runOnUiThread(()->{
                checkingUpdates=false;if(destroyed)return;
                AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("Release check").setMessage(shown).setNegativeButton("Close",null);
                if(link!=null)dialog.setPositiveButton("Open release",(d,w)->openExternal(Uri.parse(link)));
                dialog.show();
            });
        },"release-metadata-check").start();
    }
    private void chooseTracker() {
        if(checkingSheets||STORE_WORK.get())return;
        pendingUploadAccount=null;pendingProvisional=null;pendingCategories=null;
        android.widget.EditText input=new android.widget.EditText(this);
        input.setSingleLine(true);input.setHint("Designated Google Sheets URL or ID");
        input.setText(TrackerBinding.PRIVATE_ACCEPTANCE ? BULK_TRACKER : getPreferences(MODE_PRIVATE).getString("tracker",""));
        new AlertDialog.Builder(this).setTitle("Check designated tracker")
            .setMessage("Select the exact designated spreadsheet in Google’s file picker to grant per-file access. The app will only check the existing sync-tab header. No inventory will be sent.")
            .setView(input).setNegativeButton("Cancel",null)
            .setPositiveButton("Authorize",(d,w)->{
                try{pendingTracker=TrackerTarget.parse(input.getText().toString());}
                catch(IllegalArgumentException e){status.setText("Invalid tracker URL or ID.");return;}
                if(!TrackerBinding.permits(pendingTracker)){finishCheck("Use the disposable acceptance workbook.");return;}
                getPreferences(MODE_PRIVATE).edit().putString("tracker",pendingTracker).apply();
                startSheetsAuth();
            }).show();
    }
    private void chooseSavedAccount(){
        if(checkingSheets||!STORE_WORK.compareAndSet(false,true))return;
        checkingSheets=true;
        status.setText("Checking private saved inventory...");
        new Thread(()->{
            java.util.List<AndroidSavedInventory.Account> found=null;
            try{found=new AndroidSavedInventory(getApplicationContext()).accounts();}
            catch(java.io.IOException|RuntimeException ignored){}
            finally{STORE_WORK.set(false);}
            final java.util.List<AndroidSavedInventory.Account> accounts=found;
            runOnUiThread(()->{
                if(destroyed)return;
                checkingSheets=false;
                if(accounts==null){status.setText("Saved inventory could not be verified. Nothing sent.");return;}
                if(accounts.isEmpty()){status.setText("No verified inventory saved yet. Live capture is awaiting verification; nothing sent.");return;}
                final String target=getPreferences(MODE_PRIVATE).getString("approved_tracker","");
                if(target.isEmpty()){status.setText("Use Check Sheets to verify your designated tracker first.");return;}
                String[] labels=new String[accounts.size()];
                for(int i=0;i<labels.length;i++)labels[i]="Account "+accounts.get(i).fingerprint.substring(0,16)+" — "+accounts.get(i).snapshots+" saved snapshots";
                new AlertDialog.Builder(this).setTitle("Select saved account")
                    .setItems(labels,(dialog,which)->confirmSavedUpload(accounts.get(which),target))
                    .setNegativeButton("Cancel",null).show();
            });
        },"saved-inventory-scan").start();
    }
    private void confirmSavedUpload(AndroidSavedInventory.Account account,String target){
        new AlertDialog.Builder(this).setTitle("Upload saved history?")
            .setMessage("Account "+account.fingerprint.substring(0,16)+"\n"+account.snapshots+" locally saved snapshots. No new game data will be captured.\n\nDesignated tracker ID: "+target+"\nOnly the BF Sync Observations v1 tab is writable. Existing manual tabs are not touched.")
            .setNegativeButton("Cancel",null).setPositiveButton("Authorize upload",(d,w)->{
                if(checkingSheets||STORE_WORK.get()||!target.equals(getPreferences(MODE_PRIVATE).getString("approved_tracker",""))){status.setText("Tracker or operation changed; retry.");return;}
                pendingTracker=target;pendingUploadAccount=account.key;pendingProvisional=null;pendingCategories=null;startSheetsAuth();
            }).show();
    }
    private Runnable sheetsAuthorization=this::requestGoogleSheetsAuthorization;
    private void startSheetsAuth() {
        if(!TrackerBinding.permits(pendingTracker)){finishCheck("Use the disposable acceptance workbook.");return;}
        try{GoogleSheetsTransport.checkQuota();}
        catch(SheetsRateLimit limited){finishCheck(limited.status());return;}
        checkingSheets=true;
        status.setText("Requesting Google file authorization...");
        sheetsAuthorization.run();
    }
    private void requestGoogleSheetsAuthorization() {
        com.google.android.gms.auth.api.identity.AuthorizationRequest.Builder builder=
            com.google.android.gms.auth.api.identity.AuthorizationRequest.builder()
            .setRequestedScopes(java.util.Collections.singletonList(new com.google.android.gms.common.api.Scope(DRIVE_FILE)))
            .setOptOutIncludingGrantedScopes(true);
        if(pendingUploadAccount==null&&pendingProvisional==null&&pendingCategories==null){
            builder.setPrompt(com.google.android.gms.auth.api.identity.AuthorizationRequest.Prompt.CONSENT)
                .addResourceParameter(com.google.android.gms.auth.api.identity.AuthorizationRequest.ResourceParameter.PICKER_OAUTH_TRIGGER,"true")
                .addResourceParameter(com.google.android.gms.auth.api.identity.AuthorizationRequest.ResourceParameter.PICKER_MIMETYPES,"application/vnd.google-apps.spreadsheet")
                .addResourceParameter(com.google.android.gms.auth.api.identity.AuthorizationRequest.ResourceParameter.PICKER_FILE_IDS,pendingTracker)
                .addResourceParameter(com.google.android.gms.auth.api.identity.AuthorizationRequest.ResourceParameter.PICKER_ALLOW_MULTIPLE,"false");
        }
        com.google.android.gms.auth.api.identity.AuthorizationRequest req=builder.build();
        com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(this).authorize(req)
            .addOnSuccessListener(this,r->{
                if(destroyed||!checkingSheets)return;
                if(r.hasResolution()){
                    try{startIntentSenderForResult(r.getPendingIntent().getIntentSender(),AUTH_REQUEST,null,0,0,0);}
                    catch(android.content.IntentSender.SendIntentException e){finishCheck("Google authorization could not open.");}
                }else checkHeader(r);
            }).addOnFailureListener(this,e->finishCheck("Google authorization unavailable. Check Play services, OAuth registration and file grant."));
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==COMPANION_REQUEST){if(result==RESULT_OK&&data!=null)importCompanion(data.getData());return;}
        if(request==AI_EXPORT_REQUEST){finishAiExport(result==RESULT_OK&&data!=null?data.getData():null);return;}
        if(request!=AUTH_REQUEST)return;
        if(result!=RESULT_OK||data==null||pendingTracker==null||!checkingSheets){finishCheck("Google authorization canceled; no data sent.");return;}
        try{checkHeader(com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data));}
        catch(com.google.android.gms.common.api.ApiException e){finishCheck("Google authorization failed; no data sent.");}
    }
    private void checkHeader(com.google.android.gms.auth.api.identity.AuthorizationResult result){
        String token=result.getAccessToken();
        android.os.Bundle params=result.getTokenResponseParams();
        String picked=params==null?null:params.getString("picked_file_ids");
        if(token==null||token.isEmpty()||!TrackerGrant.allowed(pendingTracker,result.getGrantedScopes(),picked,pendingUploadAccount==null&&pendingProvisional==null&&pendingCategories==null)){finishCheck("The designated file and exact drive.file scope were not confirmed. Nothing sent. Retry Check Sheets and select the specified tracker.");return;}
        if(pendingProvisional!=null&&R74BulkDelta.eligible(pendingProvisional)
            &&getPreferences(MODE_PRIVATE).getBoolean("foreground_ai_publication",false)){
            try{syncAuthorizedSheets(GoogleSheetsTransport.approvedForeground(pendingTracker,token,result.getGrantedScopes(),picked,false));}
            catch(java.io.IOException denied){finishCheck("AI publication needs the approved tracker grant.");}
        }else syncAuthorizedSheets(new GoogleSheetsTransport(pendingTracker,()->token));
    }
    void syncAuthorizedSheets(GoogleSheetsTransport transport){
        if(!checkingSheets||destroyed)return;
        final String target=pendingTracker;
        if(!transport.targets(target)){finishCheck("Approved tracker changed. Nothing sent.");return;}
        final String uploadAccount=pendingUploadAccount;
        final ProvisionalUnitSnapshot provisional=pendingProvisional;
        final java.util.List<ProvisionalCategorySnapshot> categories=pendingCategories;
        final String capturedCounts=currentBulkSummary;
        final long captureMs=bulkCaptureDurationMs,authorizationMs=Math.max(0,android.os.SystemClock.elapsedRealtime()-bulkAuthorizationStartMs);
        if((provisional!=null||uploadAccount!=null||categories!=null)&&!target.equals(getPreferences(MODE_PRIVATE).getString("approved_tracker",""))){finishCheck("Approved tracker changed. Nothing sent.");return;}
        if(uploadAccount!=null&&(provisional!=null||categories!=null)){finishCheck("Conflicting upload mode. Nothing sent.");return;}
        if(!STORE_WORK.compareAndSet(false,true)){finishCheck("Another operation is in progress.");return;}
        status.setText(categories!=null?"Verifying destination and uploading captured categories...":provisional!=null?"Verifying destination and uploading provisional details...":uploadAccount==null?"Checking sync tab header...":"Verifying destination and uploading saved snapshots...");
        new Thread(()->{
            String message,compact=null;
            boolean verified=false,problem=true,recoveredAi=false,capacityBlocked=false;
            final boolean bulkOperation=provisional!=null&&R73BulkData.SOURCE.equals(provisional.rows().get(0).get(10));
            final AiForegroundStage ai=bulkOperation&&transport.foregroundAiEnabled()
                ?new AiForegroundStage(getApplicationContext(),transport,target,provisional.rows().get(0).get(1)):null;
            final R79BulkUpload.Progress bulkProgress=new R79BulkUpload.Progress(update -> runOnUiThread(()->{
                if(!destroyed){status.setText(update);getPreferences(MODE_PRIVATE).edit().putString("bulk_last_progress",update).apply();}
            }));
            try{
                if(bulkOperation){
                    if(ai!=null){
                        final ProvisionalCheckpointFile changes=ProvisionalCheckpointFile.changeJournal(getApplicationContext());
                        transport.changeJournal(new R191ChangeJournal.Store(){
                            public byte[] read()throws java.io.IOException{return changes.read();}
                            public void write(byte[] bytes)throws java.io.IOException{changes.write(bytes);}
                        });
                        final ProvisionalCheckpointFile changeProof=ProvisionalCheckpointFile.changeReceipt(getApplicationContext());
                        transport.changeReceipt(new R191ChangeJournal.Store(){
                            public byte[] read()throws java.io.IOException{return changeProof.read();}
                            public void write(byte[] bytes)throws java.io.IOException{changeProof.write(bytes);}
                        });
                    }
                    transport.indexCheckpoint(ProvisionalCheckpointFile.bulkIndex(getApplicationContext()));
                    final ProvisionalCheckpointFile receipt=ProvisionalCheckpointFile.projectionReceipt(getApplicationContext());
                    transport.projectionJournal(new R91ProjectionReceipt.Journal(){
                        public byte[] load()throws java.io.IOException{return receipt.read();}
                        public void save(byte[] bytes)throws java.io.IOException{receipt.write(bytes);}
                        public void clear()throws java.io.IOException{receipt.delete();}
                    });
                }
                if(provisional!=null||categories!=null||uploadAccount!=null){
                    final android.content.SharedPreferences receipts=getSharedPreferences("bulk_append_receipts",MODE_PRIVATE);
                    final String receiptKey="receipt_"+target;
                    transport.receiptJournal(new R81RawReadback.Journal(){
                        public String load(){return receipts.getString(receiptKey,null);}
                        public void save(String value)throws java.io.IOException{if(!receipts.edit().putString(receiptKey,value).commit())throw new java.io.IOException("Pending receipt storage failed");}
                        public void clear()throws java.io.IOException{if(!receipts.edit().remove(receiptKey).commit())throw new java.io.IOException("Pending receipt storage failed");}
                    });
                }
                if(!SheetsSnapshot.HEADER.equals(transport.readHeader()))message="Sync tab header mismatch. Nothing sent.";
                else {
                // The exact read-only path validates the destination itself.
                // Recovery and writes still require their own destination preflight.
                boolean exactUnchanged = ai != null && ai.verifyCachedUnchanged(provisional, bulkProgress);
                if (!exactUnchanged) {
                    transport.verifyAiDestination();
                    boolean recoveredReceipt = transport.recoverReceipt();
                    if (ai != null) {
                        recoveredAi = ai.resume();
                        if (recoveredReceipt || recoveredAi) exactUnchanged = ai.verifyCachedUnchanged(provisional, bulkProgress);
                    }
                }
                if(categories!=null){
                    java.util.Map<String,String> outcomes=new SyncCoordinator(new AndroidSavedInventory(getApplicationContext()),new SheetsWriter(transport)).publishCapturedGrouped(provisional,categories);
                    R53SyncFeedback feedback=R53SyncFeedback.captured(outcomes);
                    if(!feedback.success)GoogleSheetsTransport.checkQuota();
                    problem=!feedback.success;compact=feedback.status;
                    message="Captured sync results (unverified identity):\n"+SyncCoordinator.capturedSummary(outcomes)+"\nConflicting prior rows are not overwritten."+(problem?" Retry unconfirmed drafts from private storage.":"");
                }
                else if(provisional!=null){
                    boolean bulk=R73BulkData.SOURCE.equals(provisional.rows().get(0).get(10));
                    SheetsWriter writer=new SheetsWriter(transport);
                    SheetsWriter.Outcome outcome=exactUnchanged?SheetsWriter.Outcome.ALREADY_PRESENT:bulk?writer.publishBulk(provisional,bulkProgress):
                        new SyncCoordinator(new AndroidSavedInventory(getApplicationContext()),writer).publishProvisionalUnits(provisional);
                    String resultLabel=outcome==SheetsWriter.Outcome.WRITTEN?"written":bulk?"no changed fields":"already present";
                    problem=false;compact=(bulk?"Bulk profile: ":"Units: ")+resultLabel+". See History > Last upload result.";
                    message=(bulk?"Bulk profile confirmed by readback. Owned copies observed: ":"Provisional details confirmed by readback: ")+provisional.details+". Snapshot "+resultLabel+".";
                    if(bulk){
                        try{
                            R87RosterCache saved=R87RosterCache.from(target,provisional);
                            ProvisionalCheckpointFile.verifiedRoster(getApplicationContext()).write(saved.encode());
                            if(!getPreferences(MODE_PRIVATE).edit().putString("r87_roster_marker",saved.marker()).commit())throw new java.io.IOException("roster marker");
                            message+="\nLast verified roster saved privately for restart.";
                        }catch(java.io.IOException|RuntimeException unavailable){
                            revokeSavedRoster();message+="\nUpload verified; local roster save failed. Sync All can restore it.";
                        }
                        if(ai!=null){
                            String aiStatus=exactUnchanged?"AI tables unchanged and verified.":ai.publishLatest();
                            compact+=" "+aiStatus;
                            message+="\n"+aiStatus;
                        }
                    }
                }
                else if(uploadAccount==null){verified=true;problem=false;message="Tracker sync header verified. Use Sync captured units for provisional collection uploads.";}
                else{
                    SyncCoordinator.Report report=new SyncCoordinator(new AndroidSavedInventory(getApplicationContext()),new SheetsWriter(transport)).uploadSaved(uploadAccount);
                    StringBuilder detail=new StringBuilder("Saved history only. Confirmed snapshots: ").append(report.confirmedSnapshots()).append("\nCategories with failures: ").append(report.failures());
                    for(java.util.Map.Entry<SnapshotMerge.Category,SyncCoordinator.CategoryResult> item:report.categories.entrySet()){
                        SyncCoordinator.CategoryResult r=item.getValue();
                        detail.append("\n").append(item.getKey().name()).append(": ").append(r.local.name()).append(", ").append(r.remote.name()).append("; records ").append(r.records).append("; new ").append(r.uploaded).append(", existing ").append(r.alreadyPresent);
                    }
                    problem=report.failures()>0;
                    if(problem)GoogleSheetsTransport.checkQuota();
                    if(problem)detail.append("\nSaved history retained. Retry after resolving errors.");
                    compact="Saved history: "+report.confirmedSnapshots()+" confirmed snapshots; "+report.failures()+" category failures.";
                    message=detail.toString();
                }
                }
            }catch(SheetsRateLimit limited){problem=true;compact=null;message=limited.status()+(bulkOperation?" "+bulkProgress.summary()+" Tap Sync All again after the pause to reconcile existing rows.":"");}
            catch(java.io.IOException|RuntimeException e){
                problem=true;compact=null;
                capacityBlocked=AiStagedPublisher.capacityBlocked(e);
                String failure=AiStagedPublisher.failureDetail(e);
                if(failure==null)failure=R79BulkUpload.failure(e,transport.attemptedWrite());
                message=bulkOperation?failure+" "+bulkProgress.summary()+(capacityBlocked?" Confirmed history retained. Do not retry until workbook capacity is resolved.":transport.attemptedWrite()?" Committed rows retained. Tap Sync All to reconcile before any new append.":" Existing history retained. Tap Sync All to retry."):"Tracker operation failed or could not be confirmed. Saved history retained. Verify OAuth, per-file grant and Sheets API.";
            }
            finally{STORE_WORK.set(false);}
            if(problem&&recoveredAi)message+="\nPrevious AI publication recovered and verified. Current capture reconciliation is not confirmed.";
            if(problem&&!capacityBlocked&&ai!=null&&transport.usesLiveForegroundAi()){
                try{AiBackgroundPublication.schedule(getApplicationContext(),target);}
                catch(RuntimeException unavailable){message+="\nBackground retry was unavailable. Use Sync All to resume.";}
            }
            if(bulkOperation)message+="\nCapture "+captureMs+" ms; authorization "+authorizationMs+" ms (review excluded).\n"+bulkProgress.timing()+"\n"+transport.metrics();
            final String shown=message,brief=compact==null?message:compact;
            final boolean connected=verified,failed=problem;
            runOnUiThread(()->{
                if(destroyed)return;
                if(connected){
                    if(!target.equals(getPreferences(MODE_PRIVATE).getString("approved_tracker",""))){currentVerifiedRoster=null;revokeSavedRoster();clearAiPublicationSettings();}
                    getPreferences(MODE_PRIVATE).edit().putString("approved_tracker",target).apply();
                }
                if(uploadAccount!=null||provisional!=null||categories!=null)lastUploadDetails=shown;
                if(bulkOperation){
                    android.content.SharedPreferences.Editor saved=getPreferences(MODE_PRIVATE).edit().putString("bulk_last_progress",shown);
                    if(!failed&&R74BulkDelta.validScope(provisional.rows().get(0).get(1))&&!capturedCounts.isEmpty()){
                        currentVerifiedRoster=provisional;
                        saved.putString("r84_confirmed_counts",capturedCounts).putLong("r84_confirmed_at",System.currentTimeMillis());
                    }
                    saved.apply();
                }
                refreshDashboard();
                finishCheck(brief);
                if(failed&&foreground&&(uploadAccount!=null||provisional!=null||categories!=null))new AlertDialog.Builder(this).setTitle("Sync needs attention").setMessage(shown).setPositiveButton("Close",null).show();
            });
        },"sheets-sync-worker").start();
    }
    private void finishCheck(String message){pendingTracker=null;pendingUploadAccount=null;pendingProvisional=null;pendingCategories=null;checkingSheets=false;if(!destroyed)status.setText(message);}
    @Override protected void onDestroy() {
        discardAiExport();
        bulkCapture.stop();activeBulkIntent=null;stopBulkProbe();cancelDomFlow();if(domHost!=null)domHost.close();stopCategoryWindowSignals(true);discardCollection(); destroyed=true; pendingTracker=null; pendingUploadAccount=null; pendingProvisional=null; pendingCategories=null; categoryDrafts.clear(); checkingSheets=false; previousDetailPath=null; navigation++;
        if (web != null) { web.stopLoading(); web.destroy(); }
        super.onDestroy();
    }
}

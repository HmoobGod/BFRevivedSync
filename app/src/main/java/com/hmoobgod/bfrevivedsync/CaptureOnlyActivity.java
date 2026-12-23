package com.hmoobgod.bfrevivedsync;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Separate package, normal My Summoner sign-in and passive capture only.
 * No tracker selection, Google authorization, publication, or background sync. */
public class CaptureOnlyActivity extends Activity {
    private static final String HOME="https://bfrevive.net/my-summoner/";
    private static final int SAVE=211;
    protected final ExecutorService worker=Executors.newSingleThreadExecutor();
    private WebView web;
    protected boolean driveMode(){return false;}
    protected void publish(R210VerifiedExport file,ProvisionalUnitSnapshot snapshot){file.discard();}
    protected TextView status;
    private R73BulkCapture capture;
    private R210VerifiedExport pending;
    protected boolean loaded,failed,foreground,destroyed,busy,clearing;
    private long navigation;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        if(!BuildConfig.CAPTURE_ONLY&&!driveMode()){finish();return;}
        File[] abandoned=getCacheDir().listFiles((dir,name)->name.startsWith("bf-ai-export-")&&name.endsWith(".json"));
        if(abandoned!=null)for(File file:abandoned)file.delete();
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        status=new TextView(this);status.setText(driveMode()?"Sign in to My Summoner. Sync All creates a new private JSON snapshot in My Drive.":"Capture only — no Google Sheets access. Sign in to My Summoner.");root.addView(status);
        addControls(root,()->{if(!busy&&!clearing&&!continuing())web.loadUrl(HOME);},this::clearSession);
        web=new WebView(this);root.addView(web,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
        capture=new R73BulkCapture(web,worker,new R73BulkCapture.Listener(){
            public void complete(ProvisionalUnitSnapshot snapshot,String summary){review(snapshot,summary);}
            public void stopped(String message){if(!destroyed)status.setText(message);endSync(message);}
        });
        WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setJavaScriptCanOpenWindowsAutomatically(false);s.setSupportMultipleWindows(false);s.setSaveFormData(false);
        WebView.setWebContentsDebuggingEnabled(false);CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setOnTouchListener((v,event)->{if(capture.active())capture.fail("Capture cancelled by touch.");return false;});
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){return route(req.getUrl(),req.isForMainFrame());}
            @Override public boolean shouldOverrideUrlLoading(WebView view,String url){return route(Uri.parse(url),true);}
            @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap icon){navigation++;loaded=false;failed=false;capture.pageStarted(url);}
            @Override public void onPageFinished(WebView v,String url){
                if(!clearing&&!failed&&url.equals(v.getUrl())&&MainActivity.trusted(Uri.parse(url))){loaded=true;CookieManager.getInstance().flush();
                    if(capture.active())capture.pageFinished(url);
                    else if(!capture.rateLimited())status.setText("Revived page loaded. Sign-in must be confirmed by capture.");
                }
            }
            @Override public void doUpdateVisitedHistory(WebView v,String url,boolean reload){capture.history(url);}
            @Override public void onReceivedHttpError(WebView v,WebResourceRequest r,WebResourceResponse response){
                String path=r.getUrl().getEncodedPath();if(MainActivity.trusted(r.getUrl())&&path!=null&&path.startsWith("/companion/api/")){
                    if(response.getStatusCode()==401||response.getStatusCode()==403||response.getStatusCode()==429)failed=true;
                    capture.httpError(response.getStatusCode(),response.getResponseHeaders());
                }
            }
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){if(r.isForMainFrame()){failed=true;loaded=false;capture.fail("Page failed to load.");status.setText("Page failed to load. Retry My Summoner.");}}
        });
        web.loadUrl(HOME);
    }
    protected void addControls(LinearLayout root,Runnable home,Runnable clear){
        LinearLayout controls=new LinearLayout(this);root.addView(controls);
        button(controls,"My Summoner",home);
        button(controls,driveMode()?"Sync All":"Capture profile",this::startCapture);
        button(controls,"Clear session",clear);
    }
    private void button(LinearLayout row,String text,Runnable action){Button b=new Button(this);b.setAllCaps(false);b.setText(text);b.setOnClickListener(v->action.run());row.addView(b,new LinearLayout.LayoutParams(0,-2,1));}
    private boolean route(Uri uri,boolean main){
        if(clearing)return true;if(MainActivity.trusted(uri))return false;
        if(main){capture.fail("Capture stopped before external navigation.");loaded=false;
            if("https".equalsIgnoreCase(uri.getScheme())&&uri.getHost()!=null&&uri.getUserInfo()==null){try{startActivity(new Intent(Intent.ACTION_VIEW,uri));}catch(android.content.ActivityNotFoundException ignored){}status.setText("External sign-in opened in browser; session may not transfer.");}
        }return true;
    }
    private String installationKey()throws IOException{
        String key=getPreferences(MODE_PRIVATE).getString("capture_installation_key","");if(key.matches("[0-9a-f]{64}"))return key;
        byte[] bytes=new byte[32];new java.security.SecureRandom().nextBytes(bytes);key=R90Fast.hex(bytes);
        if(!getPreferences(MODE_PRIVATE).edit().putString("capture_installation_key",key).commit())throw new IOException("local key unavailable");return key;
    }
    protected void confirmedClear(){}
    protected final boolean retryPage(){
        if(!failed||capture.active()||capture.rateLimited()||clearing||busy)return false;
        web.loadUrl(HOME);
        return true;
    }
    protected boolean continuing(){return false;}
    protected boolean beginSync(){return true;}
    protected void endSync(String message){}
    protected void preparing(){}
    protected void cancelCapture(){if(capture!=null)capture.stop();}
    protected void startCapture(){captureFromPage(false);}
    protected final void captureFromPage(boolean activeSession){
        if(destroyed||(!foreground&&!activeSession)||busy||clearing||capture.active()||pending!=null)return;
        if(capture.rateLimited()){status.setText("My Summoner is rate limiting requests. Wait for Retry-After.");return;}
        if(!loaded||web.getUrl()==null||!MainActivity.trusted(Uri.parse(web.getUrl()))||!Uri.parse(web.getUrl()).getPath().startsWith("/my-summoner/")){status.setText("Open a loaded My Summoner page first.");return;}
        final String source;try(InputStream in=getAssets().open("r73_bulk_capture.js");ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];for(int n;(n=in.read(b))!=-1;)out.write(b,0,n);source=out.toString("UTF-8").replace("__BF_INSTALL_KEY__",installationKey());
        }catch(IOException e){status.setText("Capture engine unavailable.");return;}
        if(!beginSync())return;
        final long ticket=navigation;final String url=web.getUrl();
        web.evaluateJavascript("!!document.querySelector('a[href=\"/my-summoner/items\"]')",signedIn->{
            if(destroyed||(!foreground&&!continuing())||busy||clearing||ticket!=navigation||!url.equals(web.getUrl())||capture.active()||(driveMode()&&!continuing())){
                endSync("Capture interrupted before reading.");return;
            }
            if(!"true".equals(signedIn)){endSync("Sign in to My Summoner before starting capture.");status.setText("Sign in to My Summoner before starting capture.");return;}
            if(capture.start(source,driveMode()&&!activeSession))status.setText("Reading Items…");
            else{endSync("Capture could not start.");status.setText("Capture could not start.");}
        });
    }
    private void review(ProvisionalUnitSnapshot snapshot,String summary){
        if((!foreground&&!continuing())||destroyed||busy||!R73BulkCapture.ITEMS.equals(web.getUrl())){endSync("Capture interrupted.");return;}
        final long ticket=navigation;
        if(driveMode()){preparing();prepare(snapshot,ticket);return;}
        new AlertDialog.Builder(this).setTitle("Review local profile").setMessage(summary+"\n\nOnly observed fields are exported. No Sheets contact or verified publication. Unknown fields remain unknown.")
            .setNegativeButton("Cancel",null).setPositiveButton("Save local JSON",(d,w)->{if(foreground&&!destroyed&&!busy&&ticket==navigation)prepare(snapshot,ticket);}).show();
    }
    private void prepare(ProvisionalUnitSnapshot snapshot,long ticket){
        busy=true;status.setText("Preparing private local capture...");worker.execute(()->{
            R210VerifiedExport staged=null;try{staged=R211CaptureExport.stage(getCacheDir(),snapshot);}catch(IOException|RuntimeException ignored){}
            final R210VerifiedExport file=staged;runOnUiThread(()->{busy=false;
                if(file==null||destroyed||(!foreground&&!continuing())||(driveMode()&&!continuing())||ticket!=navigation){if(file!=null)file.discard();endSync("Capture export interrupted.");if(!destroyed)status.setText("Capture export unavailable. Capture again.");return;}
                if(driveMode()){busy=true;publish(file,snapshot);return;}
                pending=file;try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE,"BF Revived local capture.json"),SAVE);}
                catch(android.content.ActivityNotFoundException e){pending=null;file.discard();status.setText("Document picker unavailable.");}
            });
        });
    }
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request!=SAVE)return;
        R210VerifiedExport file=pending;pending=null;if(file==null){status.setText("Capture export expired. Capture again.");return;}
        Uri uri=result==RESULT_OK&&data!=null?data.getData():null;if(uri==null){file.discard();status.setText("Local capture export canceled.");return;}
        busy=true;status.setText("Saving and verifying local capture...");worker.execute(()->{
            boolean saved=false;try{file.save(new R163ArchiveExport.Destination(){public OutputStream openWrite()throws IOException{return getContentResolver().openOutputStream(uri,"wt");}public InputStream openRead()throws IOException{return getContentResolver().openInputStream(uri);}});saved=true;}
            catch(IOException|RuntimeException ignored){}finally{file.discard();}
            final boolean ok=saved;runOnUiThread(()->{busy=false;if(!destroyed)status.setText(ok?"Local capture JSON saved. Exact SHA-256 readback verified. No Sheets publication.":"Save/readback failed. Selected file may be incomplete; capture again.");});
        });
    }
    private void clearSession(){if(busy||pending!=null||clearing||continuing())return;new AlertDialog.Builder(this).setTitle("Clear capture app session?").setMessage("Only this separate app’s cookies and local web storage are removed.").setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,w)->{confirmedClear();clearing=true;loaded=false;capture.stop();web.stopLoading();web.loadUrl("about:blank");web.clearHistory();web.clearCache(true);WebStorage.getInstance().deleteAllData();CookieManager.getInstance().removeAllCookies(ok->{CookieManager.getInstance().flush();clearing=false;if(!destroyed)status.setText("Local capture session cleared.");});}).show();}
    @Override protected void onResume(){super.onResume();foreground=true;}
    @Override protected void onPause(){foreground=false;if(driveMode()&&!clearing)CookieManager.getInstance().flush();if(capture!=null&&!continuing())capture.fail("Capture stopped outside foreground.");super.onPause();}
    @Override protected void onDestroy(){destroyed=true;if(capture!=null)capture.stop();if(pending!=null)pending.discard();worker.shutdown();if(web!=null)web.destroy();super.onDestroy();}
}

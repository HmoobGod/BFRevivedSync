package com.hmoobgod.bfrevivedsync;

import android.app.Activity;
import android.app.AlertDialog;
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
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public final class MainActivity extends Activity {
    private static final String HOME = "https://bfrevive.net/my-summoner/";
    private WebView web;
    private TextView status;
    private boolean clearing;
    private long navigation;
    private boolean loaded;
    private String pendingTracker;
    private boolean checkingSheets;
    private boolean destroyed;
    private static final int AUTH_REQUEST=604;
    private static final String DRIVE_FILE="https://www.googleapis.com/auth/drive.file";

    static boolean trusted(Uri uri) {
        return uri != null && "https".equalsIgnoreCase(uri.getScheme())
            && "bfrevive.net".equalsIgnoreCase(uri.getHost())
            && (uri.getPort() == -1 || uri.getPort() == 443)
            && uri.getUserInfo() == null;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        status = new TextView(this);
        status.setText("Connection diagnostic. Live inventory synchronization is not enabled yet.");
        root.addView(status);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(bar);
        add(bar, "My Summoner", () -> { if (!clearing) web.loadUrl(HOME); });
        add(bar, "Browser", () -> openExternal(Uri.parse(HOME)));
        add(bar, "Clear session", this::confirmClear);
        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(tools);
        add(tools, "Inspect page", this::inspectPage);
        add(tools, "Check Sheets", this::chooseTracker);
        web = new WebView(this);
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
                navigation++; loaded=false;
            }
            @Override public void onPageFinished(WebView view, String url) {
                if (!clearing && trusted(Uri.parse(url))) {
                    loaded=true;
                    CookieManager.getInstance().flush();
                    status.setText("Revived page loaded. Confirm login visually; account status unverified.");
                }
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) { loaded=false; navigation++; status.setText("Page failed to load. Retry My Summoner or Browser."); }
            }
        });
        web.loadUrl(HOME);
    }
    private void add(LinearLayout bar, String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(v -> action.run());
        bar.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
    }
    private boolean route(Uri uri) {
        if (clearing) return true;
        if (trusted(uri)) return false;
        if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null) {
            status.setText("External sign-in opens in browser. Browser session may not transfer to this app.");
            openExternal(uri);
        } else status.setText("Unsupported navigation blocked.");
        return true;
    }
    private void openExternal(Uri uri) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); }
        catch (android.content.ActivityNotFoundException e) {
            Toast.makeText(this, "No browser available", Toast.LENGTH_SHORT).show();
        }
    }
    private void confirmClear() {
        if (clearing) return;
        new AlertDialog.Builder(this).setTitle("Clear app session?")
            .setMessage("Removes this app's local website cookies and storage; does not log out your browser or game.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear", (d,w) -> {
                clearing = true; loaded=false; navigation++;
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
    private boolean summonerPage() {
        Uri u=Uri.parse(web.getUrl()==null?"":web.getUrl());
        return !clearing && loaded && trusted(u) && u.getPath()!=null && u.getPath().startsWith("/my-summoner/");
    }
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
                    summary.append("\\n").append(key).append(": ").append(v);
                }
                java.util.Set<String> allowed=new java.util.HashSet<>(java.util.Arrays.asList("units","spheres","items","squads","account","inventory","name","id","unit id","copy id","instance id","type","level","rarity","element","quantity","count","equipped","leader","member","bb","sbb","sp","imps","elgif","lock","next","previous"));
                org.json.JSONArray labels=result.getJSONArray("labels");if(labels.length()>allowed.size())throw new org.json.JSONException("labels");
                java.util.Set<String> found=new java.util.TreeSet<>();
                for(int i=0;i<labels.length();i++){String label=labels.getString(i);if(allowed.contains(label))found.add(label);}
                summary.append("\\nLabels: ").append(found.toString());
                String message=summary.toString();
                new AlertDialog.Builder(this).setTitle("Page inspection").setMessage(message)
                    .setPositiveButton("Close",null).setNeutralButton("Copy summary",(d,w)->{
                        android.content.ClipboardManager cm=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                        if(cm!=null)cm.setPrimaryClip(android.content.ClipData.newPlainText("BF page structure",message));
                    }).show();
            }catch(org.json.JSONException e){status.setText("No supported page structure result. No account data captured.");}
        });
    }
    private void chooseTracker() {
        if(checkingSheets)return;
        android.widget.EditText input=new android.widget.EditText(this);
        input.setSingleLine(true);input.setHint("Designated Google Sheets URL or ID");
        input.setText(getPreferences(MODE_PRIVATE).getString("tracker",""));
        new AlertDialog.Builder(this).setTitle("Check designated tracker")
            .setMessage("Read only: checks the existing sync-tab header. Google may require a per-file grant; a URL alone does not grant access. No inventory will be sent.")
            .setView(input).setNegativeButton("Cancel",null)
            .setPositiveButton("Authorize",(d,w)->{
                try{pendingTracker=TrackerTarget.parse(input.getText().toString());}
                catch(IllegalArgumentException e){status.setText("Invalid tracker URL or ID.");return;}
                getPreferences(MODE_PRIVATE).edit().putString("tracker",pendingTracker).apply();
                startSheetsAuth();
            }).show();
    }
    private void startSheetsAuth() {
        checkingSheets=true;
        status.setText("Requesting Google file authorization...");
        com.google.android.gms.auth.api.identity.AuthorizationRequest req=
            com.google.android.gms.auth.api.identity.AuthorizationRequest.builder()
            .setRequestedScopes(java.util.Collections.singletonList(new com.google.android.gms.common.api.Scope(DRIVE_FILE))).build();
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
        if(request!=AUTH_REQUEST)return;
        if(result!=RESULT_OK||data==null||pendingTracker==null||!checkingSheets){finishCheck("Google authorization canceled; no data sent.");return;}
        try{checkHeader(com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data));}
        catch(com.google.android.gms.common.api.ApiException e){finishCheck("Google authorization failed; no data sent.");}
    }
    private void checkHeader(com.google.android.gms.auth.api.identity.AuthorizationResult result){
        String token=result.getAccessToken();
        if(token==null||token.isEmpty()||result.getGrantedScopes()==null||!result.getGrantedScopes().contains(DRIVE_FILE)||pendingTracker==null){finishCheck("Required Google file permission not granted.");return;}
        final String target=pendingTracker;
        status.setText("Checking sync tab header...");
        new Thread(()->{
            String message;
            try{
                GoogleSheetsTransport transport=new GoogleSheetsTransport(target,()->token);
                message=SheetsSnapshot.HEADER.equals(transport.readHeader())?"Tracker sync header verified. Live inventory sync is not enabled yet.":"Sync tab header mismatch. No data sent.";
            }catch(java.io.IOException|RuntimeException e){message="Tracker read failed. Verify OAuth registration, per-file grant and Sheets API. No data sent.";}
            final String shown=message;
            runOnUiThread(()->{if(!destroyed)finishCheck(shown);});
        },"sheets-header-check").start();
    }
    private void finishCheck(String message){pendingTracker=null;checkingSheets=false;if(!destroyed)status.setText(message);}
    @Override protected void onDestroy() {
        destroyed=true; pendingTracker=null; checkingSheets=false; navigation++;
        if (web != null) { web.stopLoading(); web.destroy(); }
        super.onDestroy();
    }
}

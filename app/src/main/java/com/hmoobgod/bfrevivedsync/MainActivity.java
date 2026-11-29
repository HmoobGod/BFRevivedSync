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
        status.setText("Login diagnostic only. No inventory or Sheets sync yet.");
        root.addView(status);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(bar);
        add(bar, "My Summoner", () -> { if (!clearing) web.loadUrl(HOME); });
        add(bar, "Browser", () -> openExternal(Uri.parse(HOME)));
        add(bar, "Clear session", this::confirmClear);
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
            @Override public void onPageFinished(WebView view, String url) {
                if (!clearing && trusted(Uri.parse(url))) {
                    CookieManager.getInstance().flush();
                    status.setText("Revived page loaded. Confirm login visually; account status unverified.");
                }
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) status.setText("Page failed to load. Retry My Summoner or Browser.");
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
                clearing = true;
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
    @Override protected void onDestroy() {
        if (web != null) { web.stopLoading(); web.destroy(); }
        super.onDestroy();
    }
}

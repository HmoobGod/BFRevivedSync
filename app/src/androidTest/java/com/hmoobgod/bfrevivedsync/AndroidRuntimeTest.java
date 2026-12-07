package com.hmoobgod.bfrevivedsync;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class AndroidRuntimeTest {
    private static final String PACKAGE = "com.hmoobgod.bfrevivedsync.diagnostic";
    private static final String HOME = "https://bfrevive.net/my-summoner/";
    private static final String SESSION = "bf_fixture_session";
    private static final long UI_TIMEOUT = 20_000;
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final UiDevice device = UiDevice.getInstance(instrumentation);
    private final AtomicInteger profileRequests = new AtomicInteger();
    private WebView web;

    @Test public void bulkReviewUsesRealWebViewAndRejectsIncompleteProfile() throws Exception {
        launchFixture(200, 2, true);
        click("Sync All");
        visible("Review bulk Sync All");
        visible("2 unique owned copies matched");
        screenshot("synthetic-bulk-review");
        click("Cancel");
        visible("Bulk profile ready for review.");
        assertEquals(1, profileRequests.get());

        launchFixture(200, 3, true);
        click("Sync All");
        visible("Bulk profile coverage could not be confirmed");
        assertNull(device.findObject(By.text("Review bulk Sync All")));
        assertEquals(2, profileRequests.get());
        screenshot("synthetic-incomplete-profile");
    }

    @Test public void expiredGameSessionStopsCapture() throws Exception {
        launchFixture(401, 2, true);
        click("Sync All");
        visible("My Summoner sign-in is required");
        assertEquals(1, profileRequests.get());
        assertNull(device.findObject(By.text("Review bulk Sync All")));
        screenshot("synthetic-session-expired");
    }

    @Test public void rateLimitedGameSessionSuppressesRetry() throws Exception {
        launchFixture(429, 2, true);
        click("Sync All");
        visible("My Summoner is rate limiting requests");
        assertEquals(1, profileRequests.get());
        click("Sync All");
        visible("Wait for Retry-After");
        SystemClock.sleep(500);
        assertEquals(1, profileRequests.get());
        assertNull(device.findObject(By.text("Review bulk Sync All")));
        screenshot("synthetic-rate-limited");
    }

    @Test public void unsignedInPageRefusesSync() throws Exception {
        launchFixture(200, 2, false);
        click("Sync All");
        visible("Sign in to My Summoner before starting Sync All");
        assertEquals(0, profileRequests.get());
    }

    @Test public void sheetsPublicationUsesIndexedReadbackAndStopsOnErrors() throws Exception {
        R95PreAppendFlowTest.main(new String[0]);
    }

    @Test public void offlineNavigationKeepsFailureStatus() {
        launchActivity();
        visible("Page failed to load");
        visible("Webpage not available");
        assertNull(device.findObject(By.textContains("Revived page loaded")));
        click("Sync All");
        visible("Page failed to load");
        screenshot("offline-status");
    }

    @Test public void seedPersistentSession() throws Exception {
        launchFixture(200, 2, true);
        assertEquals("true", evaluate("document.cookie = '" + SESSION
            + "=synthetic; Max-Age=3600; Path=/; Secure; SameSite=Lax';"
            + "document.cookie.includes('" + SESSION + "=synthetic')"));
        instrumentation.runOnMainSync(() -> {
            CookieManager cookies = CookieManager.getInstance();
            String stored = cookies.getCookie(HOME);
            assertTrue("Synthetic cookie reached the native WebView store",
                stored != null && stored.contains(SESSION + "=synthetic"));
            cookies.flush();
        });
    }

    @Test public void retainsAndClearsSessionAfterProcessRestart() throws Exception {
        launchFixture(200, 2, true);
        // CookieManager.flush() gives the restart test a persistence boundary.
        // Web Storage has no equivalent flush, so seed it before checking Clear session.
        assertEquals("Persistent cookie after app-process restart", "true",
            evaluate("document.cookie.includes('" + SESSION + "=synthetic')"));
        assertEquals("Web Storage available before Clear session", "true",
            evaluate("localStorage.setItem('bf_fixture', 'synthetic');"
                + "localStorage.getItem('bf_fixture') === 'synthetic'"));
        click("Settings");
        click("Clear session");
        visible("Clear app session?");
        click("Cancel");
        assertEquals("true", evaluate("document.cookie.includes('" + SESSION + "=synthetic')"));
        click("Settings");
        click("Clear session");
        click("Clear");
        visible("Local session cleared");
        click("My Summoner");
        visible("Revived page loaded");
        assertEquals("Clear session removed the cookie", "true",
            evaluate("!document.cookie.includes('" + SESSION + "=')"));
        assertEquals("Clear session removed Web Storage", "true",
            evaluate("localStorage.getItem('bf_fixture') === null"));
        screenshot("synthetic-session-cleared");
    }

    private void launchFixture(int profileStatus, int declaredCopies, boolean signedIn) {
        if (web == null) {
            MainActivity activity = launchActivity();
            instrumentation.runOnMainSync(() -> {
                // This flag drives the UI review only. Every test stops before live Google authorization.
                assertTrue(activity.getPreferences(Context.MODE_PRIVATE).edit().putString("approved_tracker",
                    "12sx7-_t9T0k2UdcNzR6ofUT4jUaHvh_mhGjFenxFoEo").commit());
                web = findWebView(activity.findViewById(android.R.id.content));
            });
        }
        assertNotNull(web);
        instrumentation.runOnMainSync(() -> {
            web.stopLoading();
            WebViewClient original = web.getWebViewClient();
            if (original instanceof FixtureClient) original = ((FixtureClient) original).production;
            web.setWebViewClient(new FixtureClient(original, profileStatus, declaredCopies, signedIn));
            // The tests replace a previously installed fixture in the same activity once.
            // Cache-Control on all fixture responses keeps that switch deterministic.
            web.loadUrl(HOME);
        });
        visible(signedIn ? "Fixture Items" : "Synthetic sign-in page");
        visible("Revived page loaded");
    }

    private MainActivity launchActivity() {
        assertEquals(PACKAGE, instrumentation.getTargetContext().getPackageName());
        MainActivity activity = (MainActivity) instrumentation.startActivitySync(new Intent()
            .setClassName(PACKAGE, MainActivity.class.getName())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        assertTrue("Diagnostic activity is in the foreground",
            device.wait(Until.hasObject(By.pkg(PACKAGE).depth(0)), UI_TIMEOUT));
        return activity;
    }

    private static WebView findWebView(View view) {
        if (view instanceof WebView) return (WebView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                WebView found = findWebView(group.getChildAt(index));
                if (found != null) return found;
            }
        }
        return null;
    }

    private String evaluate(String script) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> result = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> web.evaluateJavascript(script, value -> {
            result.set(value);
            latch.countDown();
        }));
        assertTrue("WebView JavaScript callback missing", latch.await(10, TimeUnit.SECONDS));
        return result.get();
    }

    private UiObject2 visible(String text) {
        UiObject2 found = device.wait(Until.findObject(By.textContains(text)), UI_TIMEOUT);
        assertNotNull("Expected Android text: " + text, found);
        return found;
    }

    private void click(String text) {
        UiObject2 button = device.wait(Until.findObject(By.text(Pattern.compile(Pattern.quote(text), Pattern.CASE_INSENSITIVE))), UI_TIMEOUT);
        assertNotNull("Expected Android action: " + text, button);
        button.click();
    }

    private void screenshot(String name) {
        File directory = instrumentation.getTargetContext().getExternalFilesDir("android-test");
        assertNotNull(directory);
        assertTrue("Could not save evidence", device.takeScreenshot(new File(directory, name + ".png")));
    }

    private final class FixtureClient extends WebViewClient {
        private final WebViewClient production;
        private final int profileStatus, declaredCopies;
        private final boolean signedIn;

        FixtureClient(WebViewClient production, int profileStatus, int declaredCopies, boolean signedIn) {
            this.production = production;
            this.profileStatus = profileStatus;
            this.declaredCopies = declaredCopies;
            this.signedIn = signedIn;
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            if ("GET".equals(request.getMethod()) && MainActivity.trusted(url) && url.getQuery() == null) {
                String path = url.getPath();
                if ("/my-summoner/".equals(path)) {
                    return response("text/html", 200, "OK", signedIn
                        ? "<!doctype html><a href='/my-summoner/items'>Fixture Items</a>"
                        : "<!doctype html><h1>Synthetic sign-in page</h1>");
                }
                if ("/my-summoner/items".equals(path)) {
                    return response("text/html", 200, "OK", "<!doctype html><h1 id='bfc-pane-title'>Items</h1>"
                        + "<main class='bfc-items'>Synthetic Items</main>"
                        + "<script>fetch('/companion/api/profile').then(r => r.json());</script>");
                }
                if ("/companion/api/profile".equals(path)) {
                    profileRequests.incrementAndGet();
                    if (profileStatus != 200) return response("application/json", profileStatus,
                        profileStatus == 429 ? "Too Many Requests" : "Unauthorized", "{}");
                    return response("application/json", 200, "OK", "{\"ok\":true,\"data\":{"
                        + "\"units\":[{\"user_unit_id\":1,\"unit_id\":100,\"level\":150,\"omni_level\":3},"
                        + "{\"user_unit_id\":2,\"unit_id\":100,\"level\":150}],"
                        + "\"player\":{\"friend_id\":1234567,\"unit_box\":{\"used\":" + declaredCopies
                        + ",\"capacity\":5000}}}}");
                }
            }
            return response("text/plain", 404, "Not Found", "");
        }

        private WebResourceResponse response(String mime, int status, String reason, String body) {
            Map<String, String> headers = new java.util.HashMap<>(
                Collections.singletonMap("Cache-Control", "no-store"));
            if (status == 429) headers.put("Retry-After", "180");
            return new WebResourceResponse(mime, "UTF-8", status, reason, headers,
                new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
        }

        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return production.shouldOverrideUrlLoading(view, request);
        }
        @Override public void onPageStarted(WebView view, String url, Bitmap icon) {
            production.onPageStarted(view, url, icon);
        }
        @Override public void onPageFinished(WebView view, String url) {
            production.onPageFinished(view, url);
        }
        @Override public void doUpdateVisitedHistory(WebView view, String url, boolean reload) {
            production.doUpdateVisitedHistory(view, url, reload);
        }
        @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
            production.onReceivedHttpError(view, request, response);
        }
        @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            production.onReceivedError(view, request, error);
        }
    }
}

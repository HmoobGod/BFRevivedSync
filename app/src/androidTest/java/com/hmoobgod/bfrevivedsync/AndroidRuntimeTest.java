package com.hmoobgod.bfrevivedsync;

import android.app.Instrumentation;
import org.json.JSONObject;
import org.json.JSONArray;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.os.Debug;
import android.util.Log;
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
import androidx.test.uiautomator.BySelector;
import androidx.test.uiautomator.StaleObjectException;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;

@RunWith(AndroidJUnit4.class)
public final class AndroidRuntimeTest {
    private static final String PACKAGE = BuildConfig.APPLICATION_ID;
    private static final String HOME = "https://bfrevive.net/my-summoner/";
    private static final String SESSION = "bf_fixture_session";
    private static final long UI_TIMEOUT = 20_000;
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final UiDevice device = UiDevice.getInstance(instrumentation);
    private final AtomicInteger profileRequests = new AtomicInteger();
    private int fixtureGeneration;
    private MainActivity activity;
    private WebView web;

    @Test public void captureOnlyProfileAndVerifiedExport() throws Exception {
        assertTrue(BuildConfig.CAPTURE_ONLY);assertEquals("com.hmoobgod.bfrevivedsync.capture",PACKAGE);
        Context context=instrumentation.getTargetContext();
        assertThrows(android.content.pm.PackageManager.NameNotFoundException.class,()->context.getPackageManager().getActivityInfo(new android.content.ComponentName(PACKAGE,MainActivity.class.getName()),0));
        assertThrows(android.content.pm.PackageManager.NameNotFoundException.class,()->context.getPackageManager().getActivityInfo(new android.content.ComponentName(PACKAGE,ArchiveOnlyActivity.class.getName()),0));
        assertThrows(IllegalArgumentException.class,()->new GoogleSheetsTransport(R88Projection.APPROVED,()->{throw new AssertionError("authorization must not run");}));
        assertTrue(!AiBackgroundPublication.enabled(context,R88Projection.APPROVED));
        CaptureOnlyActivity local=(CaptureOnlyActivity)instrumentation.startActivitySync(new Intent().setClassName(PACKAGE,CaptureOnlyActivity.class.getName()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        visible("Page failed to load");
        Field field=CaptureOnlyActivity.class.getDeclaredField("web");field.setAccessible(true);WebView captureWeb=(WebView)field.get(local);
        String fixtureUrl=HOME+"?bf_fixture=capture";
        instrumentation.runOnMainSync(()->{captureWeb.setWebViewClient(new FixtureClient(captureWeb.getWebViewClient(),200,2,true,null,fixtureUrl));captureWeb.loadUrl(fixtureUrl);});
        visible("Revived page loaded");click("Capture profile");visible("Review local profile");visible("2 unique owned copies matched");
        click("Save local JSON");visible("BF Revived local capture.json");device.pressBack();visible("Local capture export canceled.");
        click("My Summoner");visible("Revived page loaded");click("Capture profile");visible("Review local profile");click("Save local JSON");visible("BF Revived local capture.json");
        UiObject2 roots=device.wait(Until.findObject(By.desc("Show roots")),2000);
        if(roots!=null){roots.click();visible("Save to");click(By.res("android","title").text("Downloads"),"Downloads root");assertTrue(device.wait(Until.gone(By.text("Save to")),UI_TIMEOUT));}
        click("Save");visible("Local capture JSON saved. Exact SHA-256 readback verified.");
        ByteArrayOutputStream saved=new ByteArrayOutputStream();
        try(ParcelFileDescriptor.AutoCloseInputStream in=new ParcelFileDescriptor.AutoCloseInputStream(instrumentation.getUiAutomation().executeShellCommand("find /sdcard/Download -maxdepth 1 -type f -name BF?Revived?local?capture.json -exec cat {} +"))){byte[] buffer=new byte[8192];for(int n;(n=in.read(buffer))!=-1;)saved.write(buffer,0,n);}
        JSONObject report=new JSONObject(saved.toString("UTF-8"));assertAiCell(report.getJSONArray("Metadata"),"spreadsheet_status","NOT_CONTACTED_OR_VERIFIED");assertAiCell(report.getJSONArray("Metadata"),"owned_copy_count","2");assertAiCell(report.getJSONArray("Metadata"),"review_status","NOT_ACKNOWLEDGED");assertTrue(report.getJSONArray("Captured observations").length()>2);
        assertEquals(2,profileRequests.get());screenshot("capture-only-export-verified");
    }

    @Test public void localCaptureUsesExistingSessionWithoutSheets() throws Exception {
        assertTrue(!BuildConfig.CAPTURE_ONLY);
        launchFixture(200,2,true);
        android.content.SharedPreferences prefs=activity.getPreferences(Context.MODE_PRIVATE);
        final String tracker=SpreadsheetFixture.TRACKER;
        final String originalConsent=prefs.getString("bulk_one_click","");
        final String marker=prefs.getString("r87_roster_marker","");
        final long confirmedAt=prefs.getLong("r84_confirmed_at",0);
        AtomicInteger authorizations=new AtomicInteger();
        Field auth=MainActivity.class.getDeclaredField("sheetsAuthorization");auth.setAccessible(true);
        instrumentation.runOnMainSync(()->{try{auth.set(activity,(Runnable)authorizations::incrementAndGet);}catch(IllegalAccessException e){throw new AssertionError(e);}});
        try {
            assertTrue(prefs.edit().remove("approved_tracker").remove("bulk_one_click").commit());
            click("Collection");click("Capture profile locally");visible("Review local profile");visible("2 unique owned copies matched");
            assertNull(device.findObject(By.text("Upload bulk")));click("Save local JSON");visible("BF Revived profile capture.json");device.pressBack();visible("Local profile capture export canceled.");
            assertEquals(0,authorizations.get());assertEquals("",prefs.getString("approved_tracker",""));
            String key=prefs.getString("bulk_installation_key","");assertTrue(key.matches("[0-9a-f]{64}"));
            String scope="bulk-"+AiStageJson.digest(("bf-revived-sync-account-v1:"+key+":1234567").getBytes(StandardCharsets.UTF_8));
            String consent=R82SyncPolicy.consent(tracker,scope);assertTrue(!consent.isEmpty());
            assertTrue(prefs.edit().putString("approved_tracker",tracker).putString("bulk_one_click",consent).commit());
            launchFixture(200,2,true);
            click("Collection");click("Capture profile locally");visible("Review local profile");visible("2 unique owned copies matched");
            assertNull(device.findObject(By.text("Upload bulk")));click("Save local JSON");visible("BF Revived profile capture.json");
            UiObject2 roots=device.wait(Until.findObject(By.desc("Show roots")),2000);
            if(roots!=null){roots.click();visible("Save to");click(By.res("android","title").text("Downloads"),"Downloads root");assertTrue(device.wait(Until.gone(By.text("Save to")),UI_TIMEOUT));}
            click("Save");visible("Local profile capture JSON saved. Exact SHA-256 readback verified.");
            ByteArrayOutputStream saved=new ByteArrayOutputStream();
            try(ParcelFileDescriptor.AutoCloseInputStream in=new ParcelFileDescriptor.AutoCloseInputStream(instrumentation.getUiAutomation().executeShellCommand("find /sdcard/Download -maxdepth 1 -type f -name BF?Revived?profile?capture.json -exec cat {} +"))){byte[] buffer=new byte[8192];for(int n;(n=in.read(buffer))!=-1;)saved.write(buffer,0,n);}
            JSONObject report=new JSONObject(saved.toString("UTF-8"));assertAiCell(report.getJSONArray("Metadata"),"spreadsheet_status","NOT_CONTACTED_OR_VERIFIED");assertAiCell(report.getJSONArray("Metadata"),"owned_copy_count","2");assertAiCell(report.getJSONArray("Metadata"),"review_status","NOT_ACKNOWLEDGED");assertEquals(scope,report.getJSONArray("Captured observations").getJSONArray(1).getString(1));
            assertEquals(0,authorizations.get());assertEquals(consent,prefs.getString("bulk_one_click",""));assertEquals(tracker,prefs.getString("approved_tracker",""));
            assertEquals(marker,prefs.getString("r87_roster_marker",""));assertEquals(confirmedAt,prefs.getLong("r84_confirmed_at",0));assertEquals(2,profileRequests.get());
            screenshot("existing-app-local-capture-verified");
            // After local capture, ordinary Sync All still enters its independent review path.
            assertTrue(prefs.edit().remove("bulk_one_click").commit());launchFixture(200,2,true);click("Sync All");visible("Review bulk Sync All");click("Cancel");assertEquals(3,profileRequests.get());assertEquals(0,authorizations.get());
        }finally{prefs.edit().putString("approved_tracker",tracker).putString("bulk_one_click",originalConsent).commit();}
    }

    @Test public void bulkReviewUsesRealWebViewAndRejectsIncompleteProfile() throws Exception {
        launchFixture(200, 2, true);
        click("Sync All");
        visible("Review bulk Sync All");
        visible("2 unique owned copies matched");
        visible("DBB flag (dual_bb) — 2");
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
        // Exercise the actual native JSON parser, not just grouped list fixtures.
        List<R89ReadBatch.Range> ranges=java.util.Arrays.asList(new R89ReadBatch.Range(1,1),new R89ReadBatch.Range(2,2));
        JSONObject first=literalPage(0,"first"),second=literalPage(1,"second");
        List<List<List<String>>> pages=R81GridJson.parsePages(literalGroup(second,first),"fixture",ranges);
        assertEquals("first",pages.get(0).get(0).get(0));
        assertEquals("second",pages.get(1).get(0).get(0));
        assertEquals(12,pages.get(0).get(0).size());
        assertEquals(pages,streamLiteral(literalGroup(second,first).toString(),ranges));
        // The stream may see data before its identity; no page is admitted until
        // the entire response (including trailing bytes) has been validated.
        JSONObject single=new JSONObject().put("sheets",new JSONArray().put(new JSONObject()
            .put("data",new JSONArray().put(first)).put("properties",new JSONObject().put("title",SheetsSnapshot.TAB))))
            .put("spreadsheetId","fixture");
        assertEquals(Collections.singletonList(pages.get(0)),streamLiteral(single.toString(),Collections.singletonList(ranges.get(0))));
        org.junit.Assert.assertThrows(IOException.class,()->streamLiteral(literalGroup(first,second).toString()+" {}",ranges));
        org.junit.Assert.assertThrows(IOException.class,()->streamLiteral(literalGroup(first,second).toString().replace("\"spreadsheetId\":", "\"spreadsheetId\":\"fixture\",\"spreadsheetId\":"),ranges));
        org.junit.Assert.assertThrows(PagedSheetRead.TooLarge.class,()->{
            java.io.InputStream limited=R115LiteralStream.bounded(new java.io.ByteArrayInputStream(new byte[5]),4);
            while(limited.read()!=-1){}
        });
        rejectsLiteralGroup(literalGroup(first,first),ranges);
        rejectsLiteralGroup(literalGroup(first,literalPage(2,"wrong offset")),ranges);
        rejectsLiteralGroup(literalGroup(first,second).put("spreadsheetId","wrong"),ranges);
        rejectsLiteralGroup(literalGroup(first,literalPage(1,"wrong column").put("startColumn",1)),ranges);
        rejectsLiteralGroup(literalGroup(first,literalPage(1,"invalid offset").put("startRow",1.5)),ranges);
        rejectsLiteralGroup(literalGroup(first,literalPage(1,"invalid rows").put("rowData","not an array")),ranges);
        JSONObject formula=literalPage(1,"not literal");
        formula.getJSONArray("rowData").getJSONObject(0).getJSONArray("values").getJSONObject(0)
            .put("userEnteredValue",new JSONObject().put("formulaValue","=1"));
        rejectsLiteralGroup(literalGroup(first,formula),ranges);
        verifyWideLedgerStreaming();
        verifyStreamedHistoryProof();
        verifyRosterStreaming();
        verifyAiStreaming();
    }
    private static void verifyStreamedHistoryProof()throws Exception{
        JSONArray rows=new JSONArray();
        List<String> literal=new java.util.ArrayList<>(Collections.nCopies(12,""));literal.set(0,"synthetic id");literal.set(8,"=literal 水");
        for(List<String> row:Arrays.asList(SheetsSnapshot.HEADER,literal)){
            JSONArray cells=new JSONArray();for(String value:row)cells.put(new JSONObject().put("userEnteredValue",new JSONObject().put("stringValue",value)));
            rows.put(new JSONObject().put("values",cells));
        }
        JSONObject grid=new JSONObject().put("rowData",rows).put("startRow",0).put("startColumn",0);
        JSONObject sheet=new JSONObject().put("data",new JSONArray().put(grid)).put("properties",new JSONObject().put("title",SheetsSnapshot.TAB));
        JSONObject book=new JSONObject().put("sheets",new JSONArray().put(sheet)).put("spreadsheetId","fixture");
        R80BulkIndex.HistoryProof expected=new R80BulkIndex.HistoryProof();expected.observe(literal);
        assertEquals(expected.digestHex(),streamedHistory(book.toString()).digestHex());assertEquals(2,streamedHistory(book.toString()).rows());
        assertThrows(IOException.class,()->streamedHistory(book.toString()+" {}"));
        book.put("spreadsheetId","wrong");assertThrows(IOException.class,()->streamedHistory(book.toString()));book.put("spreadsheetId","fixture");
        grid.put("startRow",1);assertThrows(IOException.class,()->streamedHistory(book.toString()));grid.put("startRow",0);
        grid.put("startColumn",1);assertThrows(IOException.class,()->streamedHistory(book.toString()));grid.put("startColumn",0);
        JSONObject cell=rows.getJSONObject(1).getJSONArray("values").getJSONObject(8);
        cell.put("userEnteredValue",new JSONObject().put("formulaValue","=1"));assertThrows(IOException.class,()->streamedHistory(book.toString()));
        cell.put("userEnteredValue",new JSONObject().put("stringValue",literal.get(8)));
        assertThrows(IOException.class,()->streamedHistory(book.toString().replace("\"spreadsheetId\":", "\"spreadsheetId\":\"fixture\",\"spreadsheetId\":")));
        assertEquals(expected.digestHex(),streamedHistory(book.toString()).digestHex());
    }
    private static R80BulkIndex.HistoryProof streamedHistory(String json)throws IOException{
        return R217HistoryScan.scan(3,page->R115LiteralStream.parseHistoryProof(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)),"fixture",page));
    }
    private static void verifyWideLedgerStreaming()throws Exception{
        List<R89ReadBatch.Range> ranges=Arrays.asList(new R89ReadBatch.Range(1,1),new R89ReadBatch.Range(2,2),new R89ReadBatch.Range(3,3));
        JSONObject first=literalPage(0,"first"),second=literalPage(1,"second"),third=literalPage(2,"third");
        JSONObject book=literalGroup(third,first);
        book.getJSONArray("sheets").getJSONObject(0).getJSONArray("data").put(second);
        List<List<List<String>>> pages=streamWideLedger(book,ranges);
        assertEquals(3,pages.size());assertEquals("first",pages.get(0).get(0).get(0));
        assertEquals("second",pages.get(1).get(0).get(0));assertEquals("third",pages.get(2).get(0).get(0));
        assertEquals(12,pages.get(2).get(0).size());
        // Response-local sharing must preserve literal contents, including
        // hash collisions and Unicode; never use a hash as value identity.
        JSONObject repeated=literalPage(0,"Aa"),collision=literalPage(1,"BB"),again=literalPage(2,"Aa");
        JSONObject shared=literalGroup(again,repeated);
        shared.getJSONArray("sheets").getJSONObject(0).getJSONArray("data").put(collision);
        List<List<List<String>>> exact=streamWideLedger(shared,ranges);
        assertEquals("Aa",exact.get(0).get(0).get(0));assertEquals("BB",exact.get(1).get(0).get(0));
        assertEquals("Aa",exact.get(2).get(0).get(0));
        assertTrue(exact.get(0).get(0).get(0)==exact.get(2).get(0).get(0));
        JSONObject unicode=literalPage(0,"\u00e9 \u6c34"),same=literalPage(1,"\u00e9 \u6c34"),different=literalPage(2,"e\u0301 \u6c34");
        JSONObject unicodeBook=literalGroup(unicode,same);unicodeBook.getJSONArray("sheets").getJSONObject(0).getJSONArray("data").put(different);
        exact=streamWideLedger(unicodeBook,ranges);
        assertTrue(exact.get(0).get(0).get(0)==exact.get(1).get(0).get(0));
        assertNotEquals(exact.get(0).get(0).get(0),exact.get(2).get(0).get(0));
        JSONObject one=literalPage(0,"same");
        one.getJSONArray("rowData").put(literalPage(1,"same").getJSONArray("rowData").getJSONObject(0));
        JSONObject singleBook=new JSONObject().put("spreadsheetId","fixture").put("sheets",new JSONArray().put(new JSONObject()
            .put("properties",new JSONObject().put("title",SheetsSnapshot.TAB)).put("data",new JSONArray().put(one))));
        byte[] raw=singleBook.toString().getBytes(StandardCharsets.UTF_8);
        List<R89ReadBatch.Range> singleRange=Collections.singletonList(new R89ReadBatch.Range(1,2));
        List<List<List<String>>> pooled=R115LiteralStream.parseSharedHistory(new ByteArrayInputStream(raw),"fixture",singleRange);
        assertEquals(streamLiteral(singleBook.toString(),singleRange),pooled);
        assertTrue(pooled.get(0).get(0).get(0)==pooled.get(0).get(1).get(0));
        assertThrows(IOException.class,()->streamLiteral(book.toString(),ranges)); // legacy cap unchanged
        third.put("startRow",1);assertThrows(IOException.class,()->streamWideLedger(book,ranges));third.put("startRow",2);
        third.put("startColumn",1);assertThrows(IOException.class,()->streamWideLedger(book,ranges));third.put("startColumn",0);
        book.put("spreadsheetId","wrong");assertThrows(IOException.class,()->streamWideLedger(book,ranges));
    }
    private static List<List<List<String>>> streamWideLedger(JSONObject book,List<R89ReadBatch.Range> ranges)throws IOException{
        return R115LiteralStream.parseWideHistory(new ByteArrayInputStream(book.toString().getBytes(StandardCharsets.UTF_8)),"fixture",ranges);
    }
    private static void verifyAiStreaming()throws Exception{
        List<R115LiteralStream.AiRange> ranges=java.util.Arrays.asList(new R115LiteralStream.AiRange(20000,0,2,2),
            new R115LiteralStream.AiRange(20001,0,1,1),new R115LiteralStream.AiRange(20000,2,1,3));
        JSONObject first=literalPage(0,"first"),last=literalPage(2,"last"),other=literalPage(0,"other");
        JSONObject one=new JSONObject().put("data",new JSONArray().put(last).put(first)).put("properties",new JSONObject().put("sheetId",20000));
        JSONObject two=new JSONObject().put("properties",new JSONObject().put("sheetId",20001)).put("data",new JSONArray().put(other));
        JSONObject book=new JSONObject().put("sheets",new JSONArray().put(two).put(one)).put("spreadsheetId","fixture");
        List<List<List<String>>> expected=java.util.Arrays.asList(java.util.Arrays.asList(java.util.Arrays.asList("first",""),java.util.Arrays.asList("","")),
            Collections.singletonList(Collections.singletonList("other")),Collections.singletonList(java.util.Arrays.asList("last","","")));
        assertEquals(expected,streamAi(book,ranges));
        book.put("spreadsheetId","wrong");org.junit.Assert.assertThrows(IOException.class,()->streamAi(book,ranges));book.put("spreadsheetId","fixture");
        two.getJSONObject("properties").put("sheetId",20000);org.junit.Assert.assertThrows(IOException.class,()->streamAi(book,ranges));
        two.getJSONObject("properties").put("sheetId",20001);
        last.put("startRow",0);org.junit.Assert.assertThrows(IOException.class,()->streamAi(book,ranges));last.put("startRow",2);
        other.put("startColumn",1);org.junit.Assert.assertThrows(IOException.class,()->streamAi(book,ranges));other.put("startColumn",0);
        JSONObject cell=other.getJSONArray("rowData").getJSONObject(0).getJSONArray("values").getJSONObject(0);
        for(String key:new String[]{"note","dataValidation"}){cell.put(key,JSONObject.NULL);org.junit.Assert.assertThrows(IOException.class,()->streamAi(book,ranges));cell.remove(key);}
        cell.put("userEnteredValue",new JSONObject().put("formulaValue","=1"));org.junit.Assert.assertThrows(IOException.class,()->streamAi(book,ranges));
        cell.put("userEnteredValue",new JSONObject().put("stringValue","other"));
        other.getJSONArray("rowData").getJSONObject(0).getJSONArray("values").put(new JSONObject());
        org.junit.Assert.assertThrows(IOException.class,()->streamAi(book,ranges));
    }
    private static List<List<List<String>>> streamAi(JSONObject json,List<R115LiteralStream.AiRange> ranges)throws IOException{
        return R115LiteralStream.parseAi(new ByteArrayInputStream(json.toString().getBytes(StandardCharsets.UTF_8)),"fixture",ranges);
    }
    private static void verifyRosterStreaming()throws Exception{
        List<R89ReadBatch.Range> ranges=java.util.Arrays.asList(new R89ReadBatch.Range(1,2),new R89ReadBatch.Range(3,4));
        JSONObject first=literalPage(0,"first"),second=literalPage(2,"second");
        JSONObject book=literalGroup(second,first);
        JSONObject props=book.getJSONArray("sheets").getJSONObject(0).getJSONObject("properties");
        props.put("title",R88Projection.TAB).put("sheetId",R88Projection.ID);
        List<List<List<String>>> expected=R88ProjectionJson.parsePages(book,"fixture",ranges);
        assertEquals(expected,streamRoster(book,ranges));
        assertEquals(2,expected.get(0).size());
        assertEquals(R88Projection.blank(),expected.get(0).get(1));
        JSONObject one=new JSONObject().put("spreadsheetId","fixture").put("sheets",new JSONArray().put(new JSONObject()
            .put("properties",props).put("data",new JSONArray().put(first))));
        assertEquals(Collections.singletonList(expected.get(0)),streamRoster(one,Collections.singletonList(ranges.get(0))));
        props.put("sheetId",R88Projection.ID+1);
        org.junit.Assert.assertThrows(IOException.class,()->streamRoster(book,ranges));
        props.put("sheetId",R88Projection.ID).put("title",SheetsSnapshot.TAB);
        org.junit.Assert.assertThrows(IOException.class,()->streamRoster(book,ranges));
        props.put("title",R88Projection.TAB);
        JSONObject cell=first.getJSONArray("rowData").getJSONObject(0).getJSONArray("values").getJSONObject(0);
        for(String key:new String[]{"note","dataValidation"}){
            cell.put(key,JSONObject.NULL);
            org.junit.Assert.assertThrows(IOException.class,()->streamRoster(book,ranges));
            cell.remove(key);
        }
        cell.put("userEnteredValue",new JSONObject().put("formulaValue","=1"));
        org.junit.Assert.assertThrows(IOException.class,()->streamRoster(book,ranges));
        cell.put("userEnteredValue",new JSONObject().put("stringValue","first"));
        second.put("startRow",0);
        org.junit.Assert.assertThrows(IOException.class,()->streamRoster(book,ranges));
        second.put("startRow",2).put("startColumn",1);
        org.junit.Assert.assertThrows(IOException.class,()->streamRoster(book,ranges));
        second.put("startColumn",0);
        first.put("rowData",new JSONArray().put(new JSONObject()).put(new JSONObject()).put(new JSONObject()));
        org.junit.Assert.assertThrows(IOException.class,()->streamRoster(book,ranges));
    }
    private static List<List<List<String>>> streamRoster(JSONObject json,List<R89ReadBatch.Range> ranges)throws IOException{
        return R115LiteralStream.parseRoster(new ByteArrayInputStream(json.toString().getBytes(StandardCharsets.UTF_8)),"fixture",ranges);
    }
    private static JSONObject literalPage(int start,String value)throws Exception{
        return new JSONObject().put("startRow",start).put("rowData",new JSONArray().put(new JSONObject().put("values",
            new JSONArray().put(new JSONObject().put("userEnteredValue",new JSONObject().put("stringValue",value))))));
    }
    private static JSONObject literalGroup(JSONObject a,JSONObject b)throws Exception{
        return new JSONObject().put("spreadsheetId","fixture").put("sheets",new JSONArray().put(new JSONObject()
            .put("properties",new JSONObject().put("title",SheetsSnapshot.TAB)).put("data",new JSONArray().put(a).put(b))));
    }
    private static void rejectsLiteralGroup(JSONObject response,List<R89ReadBatch.Range> ranges)throws Exception{
        try{R81GridJson.parsePages(response,"fixture",ranges);throw new AssertionError("Malformed literal group accepted");}
        catch(java.io.IOException expected){}
        org.junit.Assert.assertThrows(IOException.class,()->streamLiteral(response.toString(),ranges));
    }
    private static List<List<List<String>>> streamLiteral(String json,List<R89ReadBatch.Range> ranges)throws IOException{
        return R115LiteralStream.parse(new java.io.ByteArrayInputStream(json.getBytes(java.nio.charset.StandardCharsets.UTF_8)),"fixture",ranges);
    }

    @Test public void packedDetailsUsesStrictAndroidDecoder() throws Exception {
        java.util.List<java.util.List<String>> rows=java.util.Arrays.asList(AiCompactDetails.HEADER,
            java.util.Arrays.asList("9007199254740993","level",String.join("",Collections.nCopies(5000,"🦋"))+"\n=1","LAST_RECORDED","10","fixture"),
            java.util.Arrays.asList("9007199254740993","name","quote\"\\","UNKNOWN","",""),
            java.util.Arrays.asList("3","level","149","HISTORICAL_LAST_RECORDED","8","fixture"));
        AiPackedDetails.Packed p=AiPackedDetails.pack(rows);
        assertEquals("f552d3fd940b009c9a1f7f7b21717501189c79219c8b90769c7d2df51e039fa9",p.logicalSha);
        assertEquals("4a2985d8d0303f109ddd677131902cf8bb46087ce9c636b66aac477ce3d63d71",p.physicalSha);
        java.util.List<java.util.List<String>> observed=new java.util.ArrayList<>();
        AiPackedDetails.verify(p.rows,p.logicalRows,p.logicalSha,p.physicalSha,AiPackedAndroidDecoder::group,observed::add);
        assertEquals(rows,observed);
        org.junit.Assert.assertThrows(IOException.class,()->AiPackedAndroidDecoder.group("[[1,\"a\",\"b\",\"c\",\"d\",\"e\"]]"));
    }

    @Test public void capacityFailureIsSafeAndActionable() throws Exception {
        IOException blocked=org.junit.Assert.assertThrows(AiWorkbookCapacity.Exceeded.class,
            ()->AiWorkbookCapacity.require(9_400_000L,1_040_000L));
        IOException wrapped=AiStagedPublisher.during("verified source and plan",blocked);
        assertTrue(AiStagedPublisher.capacityBlocked(wrapped));
        String label=AiStagedPublisher.failureDetail(wrapped);
        assertTrue(label.contains("9400000 allocated, 1040000 additional needed, limit 10000000"));
        assertTrue(label.contains("Existing AI pointer and grids retained"));
        assertTrue(!AiStagedPublisher.capacityBlocked(new IOException("arbitrary error")));
    }

    @Test public void productionSizedLiteralLedgerBenchmark() throws Exception {
        List<List<String>> rows=R103LedgerFixture.rows();
        String single=benchmarkLedger("production-ledger-single",rows,false,false,27,()->true);
        String grouped=benchmarkLedger("production-ledger-grouped",rows,true,false,14,()->true);
        assertEquals("Complete literal checkpoint differs",single,grouped);
        String recovered=benchmarkLedger("production-ledger-fallback",rows,true,true,26,()->true);
        assertEquals("Fallback must preserve complete literal checkpoint",single,recovered);
        SpreadsheetFixture oversized=new SpreadsheetFixture(false,true);
        oversized.seedBenchmarkLedger(rows,R103LedgerFixture.GRID_ROWS);
        oversized.groupedReadFaults(SpreadsheetFixture.GroupedReadFault.OVERSIZE);
        GoogleSheetsTransport bounded=oversized.transport();bounded.fixtureLedgerGrouping(()->true);
        R80BulkIndex first=bounded.readBulkIndex(R103LedgerFixture.SCOPE);
        assertEquals(19,oversized.ledgerReadRequests());assertEquals(1,oversized.groupedFaults());
        assertEquals(single,AiStageJson.digest(first.encodeCheckpoint(SpreadsheetFixture.TRACKER)));
        first=null;
        oversized.advanceDuringNextLedgerRead();
        R80BulkIndex second=bounded.readBulkIndex(R103LedgerFixture.SCOPE);
        assertEquals(19+36,oversized.ledgerReadRequests());assertEquals(1,oversized.groupedFaults());
        assertEquals(235L,second.version());R103LedgerFixture.checkIndex(second);
        assertEquals(0,oversized.writes());
        second=null;bounded=null;oversized=null;
        String low=benchmarkLedger("production-ledger-low-headroom",rows,true,false,27,()->false);
        assertEquals("Low heap path must preserve complete literal checkpoint",single,low);
        int adaptiveReads=Runtime.getRuntime().maxMemory()<R89ReadBatch.MIN_GROUP_HEAP?27:-1;
        String adaptive=benchmarkLedger("production-ledger-actual-headroom",rows,true,false,adaptiveReads,R89ReadBatch::canGroupHistory);
        assertEquals("Adaptive heap path must preserve complete literal checkpoint",single,adaptive);
    }

    private static String benchmarkLedger(String phase,List<List<String>> rows,boolean grouped,boolean faults,int expectedReads,java.util.function.BooleanSupplier allowGroup)throws Exception{
        SpreadsheetFixture sheets=new SpreadsheetFixture(false,grouped);
        sheets.seedBenchmarkLedger(rows,R103LedgerFixture.GRID_ROWS);
        if(faults)sheets.groupedReadFaults(SpreadsheetFixture.GroupedReadFault.TIMEOUT,SpreadsheetFixture.GroupedReadFault.OVERSIZE);
        // Isolated phases, same input and parser. These are sampled process costs, not live network latency.
        System.gc();
        Runtime runtime=Runtime.getRuntime();
        java.util.concurrent.atomic.AtomicLong peak=new java.util.concurrent.atomic.AtomicLong(runtime.totalMemory()-runtime.freeMemory());
        java.util.concurrent.atomic.AtomicBoolean running=new java.util.concurrent.atomic.AtomicBoolean(true);
        Thread sampler=new Thread(()->{
            while(running.get()){
                long used=runtime.totalMemory()-runtime.freeMemory();peak.accumulateAndGet(used,Math::max);
                try{Thread.sleep(50);}catch(InterruptedException stop){return;}
            }
        },"ledger-memory-sampler");
        sampler.setDaemon(true);sampler.start();
        Debug.MemoryInfo memory=new Debug.MemoryInfo();Debug.getMemoryInfo(memory);int beforePss=memory.getTotalPss();
        long start=SystemClock.elapsedRealtime();
        R80BulkIndex index;
        try{
            GoogleSheetsTransport transport=sheets.transport();transport.fixtureLedgerGrouping(allowGroup);
            index=transport.readBulkIndex(R103LedgerFixture.SCOPE);
        }
        finally{running.set(false);sampler.interrupt();sampler.join(1000);}
        long elapsed=SystemClock.elapsedRealtime()-start;
        Debug.getMemoryInfo(memory);
        assertEquals(234L,index.version());
        assertEquals(faults?48:27,sheets.ledgerPageReads());
        if(expectedReads>=0)assertEquals(expectedReads,sheets.ledgerReadRequests());
        else {
            assertTrue(sheets.ledgerReadRequests()>=14&&sheets.ledgerReadRequests()<=27);
            if (runtime.maxMemory() == R89ReadBatch.MIN_GROUP_HEAP) {
                assertTrue("Actual 192 MiB heap policy must reduce literal reads", sheets.ledgerReadRequests() < 27);
            }
        }
        assertTrue(sheets.largestResponseBytes() < R89ReadBatch.HISTORY_GROUP_BYTES);
        assertEquals(sheets.ledgerReadRequests()+3,sheets.reads());assertEquals(0,sheets.writes());assertEquals(faults?2:0,sheets.groupedFaults());
        R103LedgerFixture.checkIndex(index);
        String proof=AiStageJson.digest(index.encodeCheckpoint(SpreadsheetFixture.TRACKER));
        Log.i("BF-Sync-Benchmark",phase+" rows="+index.lastRow()+" fields="+index.fieldCount()
            +" wall_ms="+elapsed+" baseline_pss_kib="+beforePss+" app_pss_kib="+memory.getTotalPss()
            +" sampled_peak_heap_bytes="+peak.get()+" heap_limit_bytes="+runtime.maxMemory()+" max_normal_response_bytes="+sheets.largestResponseBytes()
            +" logical_pages="+sheets.ledgerPageReads()+" literal_gets="+sheets.ledgerReadRequests()
            +" simulated_gets="+sheets.reads()+" simulated_posts="+sheets.writes()+" faults="+sheets.groupedFaults());
        return proof;
    }

    @Test public void syncAllExercisesSheetsWireAndRecovers() throws Exception {
        final int copies = 256;
        final SpreadsheetFixture sheets = new SpreadsheetFixture();
        launchFixture(200, copies, true, profile(copies, 140));
        Field authorization = MainActivity.class.getDeclaredField("sheetsAuthorization");
        authorization.setAccessible(true);
        instrumentation.runOnMainSync(() -> {
            try {
                authorization.set(activity, (Runnable) () -> activity.syncAuthorizedSheets(sheets.transport()));
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        });

        sync("initial-256-copies", sheets, "Bulk profile: written.");
        assertTrue("Large inventory split into bounded field and membership writes", sheets.appends() > 1);
        assertRoster(sheets, copies, "140");
        assertLedgerField(sheets.ledger(), "bulk-1", "sphere_by_slot", "9001,empty");
        assertLedgerField(sheets.ledger(), "bulk-1", "sp_skill_ids", "712,713");
        assertLedgerField(sheets.ledger(), "bulk-1", "imp_hp", "100");
        assertLedgerField(sheets.ledger(), "bulk-1", "omni_boost", "3");
        assertLedgerField(sheets.ledger(), "bulk-1-1", "slot_1_copy_id", "1");
        assertLedgerField(sheets.ledger(), "bulk-1-1", "slot_1_leader", "true");
        screenshot("integrated-android-sync");

        List<List<String>> original = sheets.ledger();
        int writes = sheets.writes();
        sync("unchanged", sheets, "Bulk profile: no changed fields.");
        assertEquals("No POST for unchanged data", writes, sheets.writes());
        assertEquals(original, sheets.ledger());

        launchFixture(200, copies, true, profile(copies, 141));
        int appends = sheets.appends();
        sheets.unavailableReads(1, null);
        sync("incremental-after-transient-read", sheets, "Bulk profile: written.");
        assertEquals(appends + 1, sheets.appends());
        assertEquals(original, sheets.ledger().subList(0, original.size()));
        assertSingleDelta(sheets, original.size(), "141");
        assertRoster(sheets, copies, "141");

        SpreadsheetFixture unavailable = new SpreadsheetFixture();
        GoogleSheetsTransport transport = unavailable.transport();
        unavailable.unavailableReads(2, null);
        org.junit.Assert.assertThrows(SheetsTransientFailure.class, transport::readHeader);
        assertEquals("A persistent 503 gets only one retry", 2, unavailable.reads());
        unavailable.unavailableReads(1, "60");
        org.junit.Assert.assertThrows(SheetsTransientFailure.class, transport::readHeader);
        assertEquals("Retry-After prevents the short retry", 3, unavailable.reads());
        assertEquals(0, unavailable.writes());

        launchFixture(200, copies, true, profile(copies, 142));
        sheets.fault(SpreadsheetFixture.Fault.CORRUPT_APPEND_READBACK);
        int oldRows = sheets.ledger().size();
        int oldProjectionWrites = sheets.rosterWrites();
        sync("conflicting-readback", sheets, "Sync needs attention");
        assertSingleDelta(sheets, oldRows, "142");
        assertEquals("Projection remains untouched before exact confirmation", oldProjectionWrites, sheets.rosterWrites());
        click("Close");
        appends = sheets.appends();
        sync("committed-recovery", sheets, "Bulk profile: no changed fields.");
        assertEquals("Confirmed prior append was never replayed", appends, sheets.appends());
        assertRoster(sheets, copies, "142");

        launchFixture(200, copies, true, profile(copies, 143));
        sheets.fault(SpreadsheetFixture.Fault.UNCOMMITTED_TIMEOUT);
        oldRows = sheets.ledger().size();
        sync("interrupted-before-commit", sheets, "Sync needs attention");
        assertEquals(oldRows, sheets.ledger().size());
        assertRoster(sheets, copies, "142");
        click("Close");
        sync("uncommitted-recovery", sheets, "Bulk profile: written.");
        assertSingleDelta(sheets, oldRows, "143");
        assertRoster(sheets, copies, "143");

        launchFixture(200, copies, true, profile(copies, 144));
        sheets.fault(SpreadsheetFixture.Fault.SHEETS_429);
        oldRows = sheets.ledger().size();
        sync("sheets-http-429", sheets, "Sync needs attention");
        assertEquals("429 cannot commit observations", oldRows, sheets.ledger().size());
        assertRoster(sheets, copies, "143");
        click("Close");
        SystemClock.sleep(1100);
        sync("sheets-429-retry", sheets, "Bulk profile: written.");
        assertSingleDelta(sheets, oldRows, "144");
        assertRoster(sheets, copies, "144");

        launchFixture(200, copies - 1, true, profile(copies - 1, 144));
        sync("membership-change-255-copies", sheets, "Bulk profile: written.");
        List<List<String>> history = sheets.roster();
        assertEquals(copies + 2, history.size());
        assertEquals(Integer.toString(copies - 1), history.get(0).get(3));
        assertEquals(R88Projection.HISTORICAL, history.get(history.size() - 1).get(8));
        verifyAiExport(copies - 1, copies);

        writes = sheets.writes();
        launchFixture(401, copies, true);
        click("Sync All");
        visible("My Summoner sign-in is required");
        assertEquals("Expired game session cannot reach Sheets", writes, sheets.writes());
    }

    private void verifyAiExport(int current, int historicalCopy) throws Exception {
        Context context = instrumentation.getTargetContext();
        String marker = activity.getPreferences(Context.MODE_PRIVATE).getString("r87_roster_marker", "");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        long start = SystemClock.elapsedRealtime();
        String digest = AiInventorySnapshot.write(ProvisionalCheckpointFile.bulkIndex(context).read(),
            ProvisionalCheckpointFile.verifiedRoster(context).read(), SpreadsheetFixture.TRACKER, marker, bytes);
        assertTrue(digest.matches("[a-f0-9]{64}"));
        JSONObject document = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
        assertEquals("Eight AI-readable tables", 8, document.length());
        JSONArray builds = document.getJSONArray("Unit builds");
        assertEquals(current + 1, builds.length());
        assertEquals(68, builds.getJSONArray(0).length());
        JSONArray metadata = document.getJSONArray("Metadata");
        assertAiCell(metadata, "comparison_status", "OFFLINE_FINAL_COMPARISON_MATCH");
        assertAiCell(metadata, "historical_copy_count", "1");
        JSONArray details = document.getJSONArray("Unit details");
        assertTrue("Historical copy remains in the details table", hasHistoricalField(details, historicalCopy));
        Debug.MemoryInfo memory = new Debug.MemoryInfo();
        Debug.getMemoryInfo(memory);
        Log.i("BF-Sync-Benchmark", "private-ai-projection-255-copies wall_ms="
            + (SystemClock.elapsedRealtime() - start) + " app_pss_kib=" + memory.getTotalPss()
            + " json_bytes=" + bytes.size());
        verifySystemSave(bytes.toByteArray());
    }

    @Test public void syncAllPublishesAndRecoversEightForegroundAiTables() throws Exception {
        final int large = 1201;
        SpreadsheetFixture sheets = new SpreadsheetFixture(true);
        launchFixture(200, large, true, profile(large, 140));
        Field authorization = MainActivity.class.getDeclaredField("sheetsAuthorization");
        authorization.setAccessible(true);
        instrumentation.runOnMainSync(() -> {
            try { authorization.set(activity, (Runnable) () -> activity.syncAuthorizedSheets(sheets.transport())); }
            catch (IllegalAccessException e) { throw new AssertionError(e); }
        });

        sheets.foregroundFault("no workbook approval");
        sync("foreground-ai-production-preflight", sheets, "Sync needs attention");
        assertEquals("Unprepared foreground destination blocks ledger writes", 0, sheets.writes());
        sheets.foregroundFault("");
        click("Close");
        sync("foreground-ai-1201-copies", sheets, "All eight AI tables verified.");
        assertForegroundTables(sheets, large, 0);
        assertForegroundMatchesPrivateExport(sheets);
        assertTrue("Initial export must use multiple RAW requests", sheets.aiValueWrites() > 8);
        screenshot("foreground-ai-eight-verified");

        int writes = sheets.writes();
        String pointer = sheets.foregroundPointer();
        sync("foreground-ai-unchanged", sheets, "AI tables unchanged and verified.");
        assertEquals(writes, sheets.writes());
        assertEquals(pointer, sheets.foregroundPointer());

        launchFixture(200, large, true, profile(large, 140, 9002));
        int values = sheets.aiValueWrites();
        sync("foreground-ai-equipment-change", sheets, "All eight AI tables verified.");
        Map<String,List<List<String>>> changed = sheets.verifiedAiTables();
        assertTrue(changed.get("Equipment").stream().anyMatch(r -> r.get(0).equals("1") && r.get(2).equals("9002")));
        assertTrue("Equipment edit is incremental", sheets.aiValueWrites() - values < values);

        launchFixture(200, large + 1, true, profile(large + 1, 140, 9002));
        pointer = sheets.foregroundPointer();
        sheets.foregroundFault("lost allocation");
        sync("foreground-ai-lost-allocation", sheets, "Sync needs attention");
        assertEquals(pointer, sheets.foregroundPointer());
        click("Close");
        int appends = sheets.appends();
        sync("foreground-ai-acquisition-recovery", sheets, "AI tables unchanged and verified.");
        assertEquals(appends, sheets.appends());
        assertForegroundTables(sheets, large + 1, 0);

        launchFixture(200, large, true, profile(large, 140, 9002));
        pointer = sheets.foregroundPointer();
        values = sheets.aiValueWrites();
        sheets.foregroundFault("lost write");
        sync("foreground-ai-lost-write", sheets, "Sync needs attention");
        assertEquals(pointer, sheets.foregroundPointer());
        assertEquals(values + 1, sheets.aiValueWrites());
        assertTrue(AiStageFileJournal.foregroundJournal(instrumentation.getTargetContext()).load().pending);
        click("Close");
        sync("foreground-ai-removal-recovery", sheets, "AI tables unchanged and verified.");
        assertForegroundTables(sheets, large, 1);

        launchFixture(200, large, true, profile(large, 140));
        pointer = sheets.foregroundPointer();
        values = sheets.aiValueWrites();
        sheets.foregroundFault("quota");
        sync("foreground-ai-quota", sheets, "Sync needs attention");
        assertEquals(pointer, sheets.foregroundPointer());
        assertEquals(values, sheets.aiValueWrites());
        click("Close");
        SystemClock.sleep(1100);
        sync("foreground-ai-quota-recovery", sheets, "AI tables unchanged and verified.");

        pointer = sheets.foregroundPointer();
        writes = sheets.writes();
        sheets.foregroundFault("stale revision");
        sync("foreground-ai-stale-revision", sheets, "Sync needs attention");
        assertEquals(writes, sheets.writes());
        assertEquals(pointer, sheets.foregroundPointer());
        click("Close");
        sync("foreground-ai-stale-revision-retry", sheets, "AI tables unchanged and verified.");

        pointer = sheets.foregroundPointer();
        writes = sheets.writes();
        sheets.foregroundFault("no workbook approval");
        sync("foreground-ai-unapproved-workbook", sheets, "Sync needs attention");
        assertEquals(writes, sheets.writes());
        assertEquals(pointer, sheets.foregroundPointer());
        sheets.foregroundFault("");
        click("Close");
        org.junit.Assert.assertThrows(java.io.IOException.class,
            () -> GoogleSheetsTransport.approvedForeground("synthetic-wrong-tracker", "synthetic-token",
                Collections.singletonList(TrackerGrant.SCOPE), null, false));

        writes = sheets.writes();
        int reads = sheets.reads();
        launchFixture(401, large, true);
        click("Sync All");
        visible("My Summoner sign-in is required");
        assertEquals(writes, sheets.writes());
        assertEquals(reads, sheets.reads());
    }

    @Test public void privateSyncRecoversCoalescedRevisionsAndExistingGrids() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        int copies = 1201;
        SpreadsheetFixture sheets = new SpreadsheetFixture(true, true);
        launchFixture(200, copies, true, profile(copies, 140));
        Field authorization = MainActivity.class.getDeclaredField("sheetsAuthorization");
        authorization.setAccessible(true);
        instrumentation.runOnMainSync(() -> {
            try { authorization.set(activity, (Runnable) () -> activity.syncAuthorizedSheets(sheets.transport())); }
            catch (IllegalAccessException e) { throw new AssertionError(e); }
        });
        sheets.foregroundFault("lost allocation");
        sync("foreground-ai-coalesced-allocation", sheets, "Sync needs attention");
        assertTrue("Many appends share only two Drive increments", sheets.appends() > 2);
        assertEquals(12L, sheets.observedRevision());
        assertEquals("Roster write has exact readback at the same revision", 1, sheets.rosterWrites());
        assertRoster(sheets, copies, "140");
        assertEquals(1, sheets.aiAllocations());
        Set<Integer> staged = new HashSet<>();
        for (int id = 20_000; id < 20_008; id++) staged.add(id);
        assertEquals(staged, sheets.aiGridIds());
        assertEquals("", sheets.foregroundPointer());
        assertEquals(0, sheets.aiValueWrites());
        click("Close");

        int appends = sheets.appends();
        sheets.advanceObservedRevision(15);
        sheets.foregroundFault("lost write");
        sync("foreground-ai-coalesced-resume", sheets, "Sync needs attention");
        assertEquals(1, sheets.aiAllocations());
        AiStagedPublisher.Progress pending = AiStageFileJournal.foregroundJournal(instrumentation.getTargetContext()).load();
        assertTrue(pending.pending);
        assertEquals(pending.pendingCount, sheets.aiValueWrites());
        assertEquals("", sheets.foregroundPointer());
        click("Close");

        Context context = instrumentation.getTargetContext();
        String scope = AiForegroundStage.pendingScope(context, SpreadsheetFixture.TRACKER);
        assertNotNull(scope);
        int beforeTransient=sheets.writes();
        sheets.foregroundFault("revision unavailable 503");
        org.junit.Assert.assertThrows(SheetsTransientFailure.class,()->AiBackgroundPublication.resumeAuthorized(
            context,SpreadsheetFixture.TRACKER,scope,sheets.transport(),()->{}));
        assertEquals(beforeTransient,sheets.writes());
        assertEquals(scope,AiForegroundStage.pendingScope(context,SpreadsheetFixture.TRACKER));
        int beforeStopReads=sheets.reads();
        org.junit.Assert.assertThrows(java.io.IOException.class,()->AiBackgroundPublication.resumeAuthorized(
            context,SpreadsheetFixture.TRACKER,scope,sheets.transport(),()->{throw new AiStagedPublisher.WorkStopped();}));
        assertEquals(beforeStopReads,sheets.reads());assertEquals(beforeTransient,sheets.writes());
        sheets.foregroundFault("unavailable after write");
        org.junit.Assert.assertThrows(SheetsTransientFailure.class,()->AiBackgroundPublication.resumeAuthorized(
            context,SpreadsheetFixture.TRACKER,scope,sheets.transport(),()->{}));
        assertEquals(beforeTransient+1,sheets.writes());
        assertTrue(AiStageFileJournal.foregroundJournal(context).load().pending);
        assertEquals(scope,AiForegroundStage.pendingScope(context,SpreadsheetFixture.TRACKER));
        assertEquals("",sheets.foregroundPointer());
        // Reconcile the committed group, then lose the next request before commit.
        int committedValues = sheets.aiValueWrites();
        sheets.foregroundFault("uncommitted write");
        org.junit.Assert.assertThrows(java.net.SocketTimeoutException.class,()->AiBackgroundPublication.resumeAuthorized(
            context,SpreadsheetFixture.TRACKER,scope,sheets.transport(),()->{}));
        assertEquals(committedValues,sheets.aiValueWrites());
        assertTrue(AiStageFileJournal.foregroundJournal(context).load().pending);
        assertEquals(scope,AiForegroundStage.pendingScope(context,SpreadsheetFixture.TRACKER));
        assertEquals("",sheets.foregroundPointer());
        // Actual source ledger and roster proof must pass before filling untouched ranges.
        sheets.foregroundFault("delayed metadata revision");
        assertTrue(AiBackgroundPublication.resumeAuthorized(context, SpreadsheetFixture.TRACKER, scope,
            sheets.transport(), () -> {}));
        assertNull(AiForegroundStage.pendingScope(context, SpreadsheetFixture.TRACKER));
        sync("foreground-ai-coalesced-pointer-last", sheets, "AI tables unchanged and verified.");
        assertEquals(16L, sheets.observedRevision());
        assertEquals(1, sheets.aiMetadataRaces());
        assertEquals(1, sheets.aiAllocations());
        assertEquals(appends, sheets.appends());
        assertEquals(staged, sheets.aiGridIds());
        assertForegroundTables(sheets, copies, 0);
        assertForegroundMatchesPrivateExport(sheets);
        int writes = sheets.writes();
        int ledgerReads = sheets.ledgerPageReads();
        int ledgerRequests = sheets.ledgerReadRequests();
        sync("foreground-ai-coalesced-unchanged", sheets, "AI tables unchanged and verified.");
        assertEquals(writes, sheets.writes());
        assertEquals("Unchanged cache hit requires one exact ledger pass", sheets.ledgerPages(), sheets.ledgerPageReads() - ledgerReads);
        assertEquals("Exact ledger pages grouped without omission", (sheets.ledgerPages()+1)/2, sheets.ledgerReadRequests()-ledgerRequests);

        String pointer = sheets.foregroundPointer();
        String previous = sheets.editFirstLevel("149");
        sync("foreground-ai-cache-rejects-unversioned-edit", sheets, "AI publication stopped at unchanged publication verification.");
        assertEquals(writes, sheets.writes());
        assertEquals(pointer, sheets.foregroundPointer());
        assertEquals(16L, sheets.observedRevision());
        sheets.editFirstLevel(previous);
        click("Close");

        // A delayed revision alone must not force redundant full-history scans.
        sheets.advanceObservedRevision(17);
        int beforeLateRevision = sheets.ledgerPageReads();
        sync("foreground-ai-late-revision-cache-hit", sheets, "AI tables unchanged and verified.");
        assertEquals(sheets.ledgerPages(), sheets.ledgerPageReads() - beforeLateRevision);
        assertEquals(writes, sheets.writes());
        assertEquals(pointer, sheets.foregroundPointer());
        // A moving revision during exact proof must still discard that proof.
        sheets.advanceObservedRevision(18);
        sheets.advanceDuringNextLedgerRead();
        int beforeRacedScan = sheets.ledgerPageReads();
        sync("foreground-ai-post-pointer-history-retry", sheets, "AI tables unchanged and verified.");
        assertEquals(19L, sheets.observedRevision());
        assertEquals("Discarded first literal scan and read again", 2 * sheets.ledgerPages(), sheets.ledgerPageReads() - beforeRacedScan);
        assertEquals(writes, sheets.writes());
        assertEquals(pointer, sheets.foregroundPointer());
        assertEquals(appends, sheets.appends());
        assertEquals(staged, sheets.aiGridIds());

        int beforeRebound = sheets.ledgerPageReads();
        sync("foreground-ai-rebound-receipt", sheets, "AI tables unchanged and verified.");
        assertEquals("Receipt rebound to persisted checkpoint", sheets.ledgerPages(), sheets.ledgerPageReads() - beforeRebound);
        assertEquals(writes, sheets.writes());
        assertEquals(pointer, sheets.foregroundPointer());

        // Even after a revision advance, a literal source mismatch blocks writes.
        sheets.advanceObservedRevision(20);
        previous = sheets.editFirstLevel("149");
        sync("foreground-ai-late-revision-rejects-edit", sheets, "AI publication stopped at unchanged publication verification.");
        assertEquals(writes, sheets.writes());
        assertEquals(pointer, sheets.foregroundPointer());
        sheets.editFirstLevel(previous);
        click("Close");

        launchFixture(200, copies, true, profile(copies, 141, 9002));
        sync("foreground-ai-cache-bypassed-for-delta", sheets, "All eight AI tables verified.");
        assertNotEquals(pointer, sheets.foregroundPointer());
        assertTrue(sheets.verifiedAiTables().get("Equipment").stream()
            .anyMatch(r -> r.get(0).equals("1") && r.get(2).equals("9002")));
        pointer = sheets.foregroundPointer();
        assertEquals(2, sheets.aiPointerWrites());

        launchFixture(200, copies, true, profile(copies, 142, 9002));
        sheets.foregroundFault("unversioned ledger edit");
        sync("foreground-ai-unversioned-interference", sheets, "Sync needs attention");
        visible("AI publication stopped at pointer preflight.");
        assertEquals(pointer, sheets.foregroundPointer());
        assertEquals(2, sheets.aiPointerWrites());
    }

    @Test public void privateProjectionHandoffRecoversDelayedRevision() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        assertEquals("com.hmoobgod.bfrevivedsync.acceptance",PACKAGE);
        // This method uses a fresh in-process workbook, not another method's
        // private acceptance fixture. Clear ONLY the emulator test package state.
        Context fixtureContext=instrumentation.getTargetContext();
        AiForegroundStage.clearPrivateState(fixtureContext);
        ProvisionalCheckpointFile.bulkIndex(fixtureContext).delete();
        ProvisionalCheckpointFile.projectionReceipt(fixtureContext).delete();
        ProvisionalCheckpointFile.verifiedRoster(fixtureContext).delete();
        assertTrue(fixtureContext.getSharedPreferences("bulk_append_receipts",Context.MODE_PRIVATE).edit().clear().commit());
        SpreadsheetFixture sheets=new SpreadsheetFixture(true,true);
        launchFixture(200,72,true,profile(72,140));
        Field authorization=MainActivity.class.getDeclaredField("sheetsAuthorization");
        authorization.setAccessible(true);
        instrumentation.runOnMainSync(()->{
            try{authorization.set(activity,(Runnable)()->activity.syncAuthorizedSheets(sheets.transport()));}
            catch(IllegalAccessException e){throw new AssertionError(e);}
        });
        sheets.foregroundFault("lost write");
        sync("foreground-ai-handoff-pending",sheets,"Sync needs attention");
        Context context=instrumentation.getTargetContext();
        assertNotNull(AiForegroundStage.pendingScope(context,SpreadsheetFixture.TRACKER));
        assertEquals("",sheets.foregroundPointer());
        assertEquals(0,sheets.aiPointerWrites());
        assertEquals(1,sheets.rosterWrites());
        List<List<String>> prior=sheets.ledger();
        click("Close");
        // Recovery of the previous publication precedes a real membership delta.
        launchFixture(200,73,true,profile(73,141,9002));
        sheets.advanceDuringSourceAfterRosterWrite();
        sync("foreground-ai-handoff-natural-delta",sheets,"All eight AI tables verified.");
        assertEquals(1,sheets.postRosterRevisionRaces());
        assertEquals(2,sheets.rosterWrites());
        assertEquals(2,sheets.aiPointerWrites());
        assertNull(AiForegroundStage.pendingScope(context,SpreadsheetFixture.TRACKER));
        assertNull(ProvisionalCheckpointFile.projectionReceipt(context).read());
        assertTrue(sheets.ledger().size()>prior.size());
        assertEquals(prior,sheets.ledger().subList(0,prior.size()));
        assertRoster(sheets,73,"141");
        assertForegroundTables(sheets,73,0);
        assertForegroundMatchesPrivateExport(sheets);
        int writes=sheets.writes(),appends=sheets.appends();
        String pointer=sheets.foregroundPointer();
        sync("foreground-ai-handoff-repeat",sheets,"AI tables unchanged and verified.");
        assertEquals(writes,sheets.writes());assertEquals(appends,sheets.appends());
        assertEquals(pointer,sheets.foregroundPointer());

        // Exercise the actual Android AtomicFile failure, not a mock save result.
        // Only the private acceptance package uses this synthetic file obstacle.
        launchFixture(200,74,true,profile(74,142,9002));
        File obstacle=new File(context.getNoBackupFilesDir(),"bulk-index-r89.bin.new");
        assertTrue(obstacle.mkdir());
        File guard=new File(obstacle,"fixture-only");
        assertTrue(guard.createNewFile());
        int oldAiWrites=sheets.aiValueWrites(),oldPointerWrites=sheets.aiPointerWrites();
        int oldRosterWrites=sheets.rosterWrites();
        try {
            sync("foreground-ai-handoff-storage-failure",sheets,"Verified ledger checkpoint could not be saved");
            assertEquals(oldRosterWrites+1,sheets.rosterWrites());
            assertEquals(oldAiWrites,sheets.aiValueWrites());
            assertEquals(oldPointerWrites,sheets.aiPointerWrites());
            assertEquals(pointer,sheets.foregroundPointer());
            assertNotNull(ProvisionalCheckpointFile.projectionReceipt(context).read());
            assertNull(AiForegroundStage.pendingScope(context,SpreadsheetFixture.TRACKER));
        } finally {
            assertTrue(guard.delete());
            assertTrue(obstacle.delete());
        }
        List<List<String>> committed=sheets.ledger();
        int committedAppends=sheets.appends(),committedRosterWrites=sheets.rosterWrites();
        click("Close");
        sync("foreground-ai-handoff-storage-recovered",sheets,"All eight AI tables verified.");
        assertEquals(committed,sheets.ledger());
        assertEquals(committedAppends,sheets.appends());
        assertEquals(committedRosterWrites,sheets.rosterWrites());
        assertEquals(oldPointerWrites+1,sheets.aiPointerWrites());
        assertNull(ProvisionalCheckpointFile.projectionReceipt(context).read());
        assertNotNull(ProvisionalCheckpointFile.bulkIndex(context).read());
        assertRoster(sheets,74,"142");
        assertForegroundTables(sheets,74,0);
        assertForegroundMatchesPrivateExport(sheets);

        // First interrupt allocation before it commits, leaving the genuine saved intent.
        launchFixture(200,75,true,profile(75,143,9002));
        sheets.foregroundFault("uncommitted allocation");
        int allocations=sheets.aiAllocations(),beforePointers=sheets.aiPointerWrites();
        sync("foreground-ai-allocation-untouched",sheets,"Sync needs attention");
        assertEquals(allocations,sheets.aiAllocations());
        String savedScope=AiForegroundStage.pendingScope(context,SpreadsheetFixture.TRACKER);
        assertNotNull(savedScope);
        List<List<String>> latest=sheets.ledger();
        int latestAppends=sheets.appends();
        int writesBeforeRefusals=sheets.writes();
        String oldPointer=sheets.foregroundPointer();
        sheets.replaceFixturePointer("unrelated pointer");
        try { org.junit.Assert.assertThrows(IOException.class,()->AiBackgroundPublication.resumeAuthorized(context,SpreadsheetFixture.TRACKER,savedScope,sheets.transport(),()->{})); }
        finally { sheets.replaceFixturePointer(oldPointer); }
        sheets.unexpectedFixtureGrid(true);
        try { org.junit.Assert.assertThrows(IOException.class,()->AiBackgroundPublication.resumeAuthorized(context,SpreadsheetFixture.TRACKER,savedScope,sheets.transport(),()->{})); }
        finally { sheets.unexpectedFixtureGrid(false); }
        String priorLevel=sheets.editFirstLevel("139");
        try { org.junit.Assert.assertThrows(IOException.class,()->AiBackgroundPublication.resumeAuthorized(context,SpreadsheetFixture.TRACKER,savedScope,sheets.transport(),()->{})); }
        finally { sheets.editFirstLevel(priorLevel); }
        assertEquals(writesBeforeRefusals,sheets.writes());
        assertEquals(savedScope,AiForegroundStage.pendingScope(context,SpreadsheetFixture.TRACKER));
        sheets.schedulePublicationRaces();
        AiForegroundStage.Planning planning=AiForegroundStage.stablePlanning(sheets.transport().foregroundStageBackend(""),1);
        assertEquals(oldPointer,planning.oldPointer);
        assertEquals(1,sheets.publicationRaceCount());
        // New transport and stage objects read the persisted intent and source.
        assertTrue(AiBackgroundPublication.resumeAuthorized(context,SpreadsheetFixture.TRACKER,savedScope,sheets.transport(),()->{}));
        assertEquals(allocations+1,sheets.aiAllocations());
        assertEquals(beforePointers+1,sheets.aiPointerWrites());
        assertEquals("Planning, allocation source, metadata, write fence, data and pointer readback races",6,sheets.publicationRaceCount());
        assertEquals(latest,sheets.ledger());assertEquals(latestAppends,sheets.appends());
        assertNull(AiForegroundStage.pendingScope(context,SpreadsheetFixture.TRACKER));
        assertForegroundTables(sheets,75,0);
        assertForegroundMatchesPrivateExport(sheets);
    }

    @Test public void privateCombinedProductionRecovery() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        assertEquals("com.hmoobgod.bfrevivedsync.acceptance",PACKAGE);
        Context context=instrumentation.getTargetContext();
        AiForegroundStage.clearPrivateState(context);
        ProvisionalCheckpointFile.bulkIndex(context).delete();
        ProvisionalCheckpointFile.projectionReceipt(context).delete();
        ProvisionalCheckpointFile.verifiedRoster(context).delete();
        GoogleSheetsTransport.clearBulkIndex();
        SpreadsheetFixture sheets=new SpreadsheetFixture(true,true);
        sheets.seedCombinedLedger();
        logCombinedHeap("seeded",sheets);
        final String tracker=SpreadsheetFixture.TRACKER,scope=R103LedgerFixture.SCOPE;
        final String oldPointer=sheets.foregroundPointer();
        final List<List<String>> original=sheets.ledger();
        assertEquals(R103LedgerFixture.ROWS,original.size());
        assertForegroundTablesScale(sheets,4079,1038);
        ProvisionalUnitSnapshot capture=R103LedgerFixture.nextSnapshot();
        GoogleSheetsTransport transport=combinedTransport(context,sheets);
        transport.verifyAiDestination();
        AiForegroundStage stage=new AiForegroundStage(context,transport,tracker,scope);
        sheets.advanceDuringSourceAfterRosterWrite();
        assertEquals(SheetsWriter.Outcome.WRITTEN,new SheetsWriter(transport).publishBulk(capture,new R79BulkUpload.Progress(s->{})));
        assertEquals(1,sheets.postRosterRevisionRaces());
        assertEquals(1,sheets.appends());assertEquals(1,sheets.rosterWrites());
        List<List<String>> committed=sheets.ledger();
        assertEquals(original,committed.subList(0,original.size()));
        assertEquals(original.size()+3,committed.size());
        logCombinedHeap("ledger-roster-committed",sheets);
        assertNotNull(ProvisionalCheckpointFile.bulkIndex(context).read());
        assertNull(ProvisionalCheckpointFile.projectionReceipt(context).read());
        sheets.foregroundFault("uncommitted allocation");
        org.junit.Assert.assertThrows(IOException.class,stage::publishLatest);
        assertEquals(0,sheets.aiAllocations());
        assertEquals(oldPointer,sheets.foregroundPointer());
        assertEquals(scope,AiForegroundStage.pendingScope(context,tracker));
        logCombinedHeap("allocation-interrupted",sheets);
        // Refuse actual literal source, layout and pointer changes with zero writes.
        int beforeRefusal=sheets.writes();
        sheets.replaceFixturePointer("unrelated pointer");
        try{org.junit.Assert.assertThrows(IOException.class,()->AiBackgroundPublication.resumeAuthorized(context,tracker,scope,sheets.transport(),()->{}));}
        finally{sheets.replaceFixturePointer(oldPointer);}
        sheets.unexpectedFixtureGrid(true);
        try{org.junit.Assert.assertThrows(IOException.class,()->AiBackgroundPublication.resumeAuthorized(context,tracker,scope,sheets.transport(),()->{}));}
        finally{sheets.unexpectedFixtureGrid(false);}
        String prior=sheets.editFirstLevel("139");
        try{org.junit.Assert.assertThrows(IOException.class,()->AiBackgroundPublication.resumeAuthorized(context,tracker,scope,sheets.transport(),()->{}));}
        finally{sheets.editFirstLevel(prior);}
        assertEquals(beforeRefusal,sheets.writes());
        logCombinedHeap("conflicts-refused",sheets);
        assertEquals(scope,AiForegroundStage.pendingScope(context,tracker));
        sheets.schedulePublicationRaces();
        AiForegroundStage.Planning planning=AiForegroundStage.stablePlanning(sheets.transport().foregroundStageBackend(""),1);
        assertEquals(oldPointer,planning.oldPointer);assertEquals(1,sheets.publicationRaceCount());
        // First pending data batch never commits. The next response is lost
        // after committing the same batch; the third attempt must not repost it.
        sheets.foregroundFault("uncommitted write");
        org.junit.Assert.assertThrows(IOException.class,()->AiBackgroundPublication.resumeAuthorized(context,tracker,scope,sheets.transport(),()->{}));
        assertEquals(1,sheets.aiAllocations());assertEquals(0,sheets.aiValueWrites());
        assertTrue(AiStageFileJournal.foregroundJournal(context).load().pending);
        assertEquals(oldPointer,sheets.foregroundPointer());
        sheets.foregroundFault("lost write");
        org.junit.Assert.assertThrows(IOException.class,()->AiBackgroundPublication.resumeAuthorized(context,tracker,scope,sheets.transport(),()->{}));
        assertTrue(sheets.aiValueWrites()>0);assertEquals(oldPointer,sheets.foregroundPointer());
        logCombinedHeap("committed-batch-response-lost",sheets);
        assertTrue(AiStageFileJournal.foregroundJournal(context).load().pending);
        assertTrue(AiBackgroundPublication.resumeAuthorized(context,tracker,scope,sheets.transport(),()->{}));
        assertEquals(1,sheets.aiAllocations());assertEquals(1,sheets.aiPointerWrites());
        assertEquals(6,sheets.publicationRaceCount());
        assertEquals(committed,sheets.ledger());assertEquals(1,sheets.appends());assertEquals(1,sheets.rosterWrites());
        assertNull(AiForegroundStage.pendingScope(context,tracker));
        assertForegroundTablesScale(sheets,4079,1038);
        assertNotEquals(oldPointer,sheets.foregroundPointer());
        logCombinedHeap("recovery-published",sheets);
        // Compare every published table against the real durable ledger source.
        assertCombinedSource(context,sheets);
        int writes=sheets.writes(),reads=sheets.reads();
        int ledgerRequests=sheets.ledgerReadRequests();
        int aiReads=sheets.aiLiteralReads();
        sheets.resetAiReadMeasurement();
        logCombinedHeap("before-unchanged-repeat",sheets);
        GoogleSheetsTransport repeat=combinedTransport(context,sheets);
        AiForegroundStage unchanged=new AiForegroundStage(context,repeat,tracker,scope);
        R79BulkUpload.Progress progress=new R79BulkUpload.Progress(s->{});
        assertTrue(unchanged.verifyCachedUnchanged(capture,progress));
        assertEquals(writes,sheets.writes());assertEquals(committed,sheets.ledger());
        assertEquals(1,sheets.aiPointerWrites());assertEquals(1,sheets.rosterWrites());
        logCombinedHeap("unchanged-repeat-verified",sheets);
        int unchangedGets=sheets.reads()-reads;
        int literalGets=sheets.ledgerReadRequests()-ledgerRequests;
        assertEquals("Wide streamed history proof must halve requests in the production-shaped fixture",(sheets.ledgerPages()+1)/2,literalGets);
        assertEquals("19 table batches and two pointer reads",21,sheets.aiLiteralReads()-aiReads);
        assertTrue(sheets.measuredAiReadCells() <= AiStagePlan.VERIFY_CELLS);
        assertTrue(sheets.measuredAiReadBytes() <= EvidenceStore.LIMIT);
        Log.i("BF-Sync-Benchmark","unchanged-ai-readback requests="+(sheets.aiLiteralReads()-aiReads)
            +" max_cells="+sheets.measuredAiReadCells()+" max_response_bytes="+sheets.measuredAiReadBytes()
            +" heap_before_ledger_bytes="+sheets.heapBeforeLedgerRead()
            +" max_heap_at_response_bytes="+sheets.measuredAiReadHeap());
        Log.i("BF-Sync-Benchmark","combined-production-recovery rows="+committed.size()+" current=4079 historical=1038"
            +" revision_moves="+sheets.publicationRaceCount()+" total_gets="+sheets.reads()+" total_posts="+writes
            +" unchanged_gets="+unchangedGets+" unchanged_posts=0 appends="+sheets.appends());
        Log.i("BF-Sync-Benchmark","unchanged-read-breakdown "+repeat.metrics().replace("\n"," | "));

        GoogleSheetsTransport preflight=sheets.transport();
        int beforePreflight=sheets.reads();
        preflight.verifyAiDestination();
        int preflightGets=sheets.reads()-beforePreflight;
        assertEquals(6,preflightGets);
        assertEquals(70,unchangedGets-literalGets+sheets.ledgerPages()+preflightGets);
        Log.i("BF-Sync-Benchmark","standalone-preflight-breakdown "+preflight.metrics().replace("\n"," | "));

        // Even on a valid unchanged checkpoint, an outstanding append receipt
        // must go through the original destination preflight and literal recovery.
        int first=original.size()+1;
        String cells="A"+first+":L"+committed.size();
        AtomicReference<String> pending=new AtomicReference<>(
            new R81RawReadback.Receipt(cells,R81RawReadback.digest(committed.subList(first-1,committed.size()))).encode());
        R81RawReadback.Journal appendReceipt=new R81RawReadback.Journal(){
            public String load(){return pending.get();}
            public void save(String value){throw new AssertionError("Unexpected new append receipt");}
            public void clear(){pending.set(null);}
        };
        repeat.receiptJournal(appendReceipt);
        int beforePending=sheets.reads();
        assertTrue("Pending append requires recovery",!unchanged.verifyCachedUnchanged(capture,progress));
        assertEquals(beforePending,sheets.reads());
        preflight.receiptJournal(appendReceipt);
        assertTrue(preflight.recoverReceipt());
        assertNull(pending.get());
        assertEquals(beforePending+1,sheets.reads());
        assertEquals(writes,sheets.writes());
    }

    private static void logCombinedHeap(String phase,SpreadsheetFixture sheets){
        Runtime runtime=Runtime.getRuntime();
        Log.i("BF-Sync-Benchmark","combined-phase="+phase+" heap_used_bytes="+(runtime.totalMemory()-runtime.freeMemory())
            +" heap_limit_bytes="+runtime.maxMemory()+" gets="+sheets.reads()+" posts="+sheets.writes());
    }

    private static GoogleSheetsTransport combinedTransport(Context context,SpreadsheetFixture sheets)throws IOException{
        GoogleSheetsTransport transport=sheets.transport();
        ProvisionalCheckpointFile receipt=ProvisionalCheckpointFile.projectionReceipt(context);
        transport.indexCheckpoint(ProvisionalCheckpointFile.bulkIndex(context));
        transport.projectionJournal(new R91ProjectionReceipt.Journal(){
            public byte[] load()throws IOException{return receipt.read();}
            public void save(byte[] bytes)throws IOException{receipt.write(bytes);}
            public void clear()throws IOException{receipt.delete();}
        });
        assertEquals(SheetsSnapshot.HEADER,transport.readHeader());
        return transport;
    }

    private static void assertForegroundTablesScale(SpreadsheetFixture sheets,int current,int historical)throws Exception{
        Map<String,List<List<String>>> tables=sheets.verifiedAiTables();
        assertEquals(8,tables.size());
        assertEquals(current+1,tables.get("Current roster").size());
        assertEquals(current+1,tables.get("Unit builds").size());
        assertEquals(68,tables.get("Unit builds").get(0).size());
        assertTrue(tables.get("Metadata").contains(java.util.Arrays.asList("historical_copy_count",Integer.toString(historical))));
    }

    private static void assertCombinedSource(Context context,SpreadsheetFixture sheets)throws Exception{
        R80BulkIndex index=R80BulkIndex.decodeLocalCheckpoint(ProvisionalCheckpointFile.bulkIndex(context).read(),
            SpreadsheetFixture.TRACKER,R103LedgerFixture.SCOPE);
        assertEquals(sheets.ledger().size(),index.lastRow());
        assertEquals(R103LedgerFixture.FIELDS,index.fieldCount());
        assertEquals(sheets.roster(),index.projection());
        Map<String,List<List<String>>> expected=AiInventorySnapshot.foregroundTables(index);
        long published=new JSONObject(sheets.foregroundPointer()).getLong("source_revision");
        Map<String,List<List<String>>> actual=sheets.verifiedAiTables();
        for(String name:AiStagePlan.NAMES){
            List<List<String>> rows=expected.get(name);
            if(name.equals("Metadata")){
                List<List<String>> normalized=new java.util.ArrayList<>();
                for(List<String> row:rows)normalized.add(row.get(0).equals("final_revision")||row.get(0).equals("ledger_revision")
                    ?java.util.Arrays.asList(row.get(0),Long.toString(published)):row);
                rows=normalized;
            }
            assertEquals(name,AiStagePlan.tableDigest(rows),AiStagePlan.tableDigest(actual.get(name)));
        }
    }

    @Test public void privatePendingPublicationRecoversUntouchedRanges() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        AndroidStageProtocol.runPendingRecovery(instrumentation.getTargetContext());
    }

    @Test public void privateObservedPublicationFinishes4079CopiesAnd122Chunks() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        AndroidStageProtocol.runObservedScale(instrumentation.getTargetContext());
    }

    @Test public void privateAcceptanceRejectsOtherWorkbooksBeforeWrites() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        assertEquals("com.hmoobgod.bfrevivedsync.acceptance", PACKAGE);
        assertTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        assertEquals("BFRevivedAcceptanceFixture", SpreadsheetFixture.TRACKER);
        org.junit.Assert.assertThrows(IllegalArgumentException.class,
            () -> new GoogleSheetsTransport(R88Projection.APPROVED, () -> "synthetic-token"));
        org.junit.Assert.assertThrows(IllegalArgumentException.class,
            () -> new GoogleSheetsTransport("another-synthetic-workbook", () -> "synthetic-token"));
        org.junit.Assert.assertThrows(java.io.IOException.class, () -> GoogleSheetsTransport.approvedForeground(
            SpreadsheetFixture.TRACKER, "synthetic-token", Collections.singletonList(TrackerGrant.SCOPE),
            R88Projection.APPROVED, true));

        SpreadsheetFixture sheets = new SpreadsheetFixture(true);
        launchFixture(200, 72, true, profile(72, 140));
        Field authorization = MainActivity.class.getDeclaredField("sheetsAuthorization");
        authorization.setAccessible(true);
        instrumentation.runOnMainSync(() -> {
            try { authorization.set(activity, (Runnable) () -> activity.syncAuthorizedSheets(sheets.transport())); }
            catch (IllegalAccessException e) { throw new AssertionError(e); }
        });
        sheets.foregroundFault("no workbook approval");
        sync("private-acceptance-unapproved", sheets, "Sync needs attention");
        assertEquals("Unprepared destination blocks even the first ledger write", 0, sheets.writes());
        assertEquals("", sheets.foregroundPointer());
        click("Close");

        sheets.foregroundFault("");
        sync("private-acceptance-prepared", sheets, "All eight AI tables verified.");
        assertForegroundTables(sheets, 72, 0);
        assertForegroundMatchesPrivateExport(sheets);
        int writes = sheets.writes();
        sync("private-acceptance-unchanged", sheets, "AI tables unchanged and verified.");
        assertEquals(writes, sheets.writes());
    }

    @Test public void backgroundAiWorkerRunsWithoutAuthorizationWhenOff() throws Exception {
        Context context = instrumentation.getTargetContext();
        assertTrue(!AiBackgroundPublication.enabled(context, SpreadsheetFixture.TRACKER));
        assertBackgroundWorkerSucceeds(context);
        AiForegroundStage.clearPrivateState(context);
        AiBackgroundPublication.enable(context, SpreadsheetFixture.TRACKER);
        try {
            assertTrue(AiBackgroundPublication.enabled(context, SpreadsheetFixture.TRACKER));
            assertBackgroundWorkerSucceeds(context);
        } finally {
            AiBackgroundPublication.disable(context);
        }
    }

    private static void assertBackgroundWorkerSucceeds(Context context) throws Exception {
        androidx.work.WorkManager manager = androidx.work.WorkManager.getInstance(context);
        androidx.work.OneTimeWorkRequest work = new androidx.work.OneTimeWorkRequest.Builder(AiBackgroundPublication.class).build();
        manager.enqueue(work).getResult().get(5, TimeUnit.SECONDS);
        androidx.work.WorkInfo info;
        long deadline = SystemClock.elapsedRealtime() + 20_000;
        do {
            info = manager.getWorkInfoById(work.getId()).get(5, TimeUnit.SECONDS);
            if (info != null && info.getState().isFinished()) break;
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < deadline);
        assertNotNull(info);
        assertEquals(androidx.work.WorkInfo.State.SUCCEEDED, info.getState());
    }

    private static void assertForegroundTables(SpreadsheetFixture sheets, int copies, int historical) throws Exception {
        Map<String,List<List<String>>> tables = sheets.verifiedAiTables();
        assertEquals(AiStagePlan.NAMES.size(), tables.size());
        assertEquals(copies + 1, tables.get("Current roster").size());
        assertEquals(copies + 1, tables.get("Unit builds").size());
        assertEquals(68, tables.get("Unit builds").get(0).size());
        assertTrue(tables.get("Metadata").contains(java.util.Arrays.asList("historical_copy_count", Integer.toString(historical))));
        if (historical > 0) assertTrue(tables.get("Unit details").stream().anyMatch(r ->
            r.get(0).equals(Integer.toString(copies + 1)) && r.get(3).startsWith("HISTORICAL_")));
    }

    private void assertForegroundMatchesPrivateExport(SpreadsheetFixture sheets) throws Exception {
        Context context = instrumentation.getTargetContext();
        String marker = activity.getPreferences(Context.MODE_PRIVATE).getString("r87_roster_marker", "");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AiInventorySnapshot.write(ProvisionalCheckpointFile.bulkIndex(context).read(),
            ProvisionalCheckpointFile.verifiedRoster(context).read(), SpreadsheetFixture.TRACKER, marker, output);
        JSONObject exported = new JSONObject(output.toString("UTF-8"));
        long publishedRevision = new JSONObject(sheets.foregroundPointer()).getLong("source_revision");
        for (Map.Entry<String,List<List<String>>> table : sheets.verifiedAiTables().entrySet()) {
            JSONArray expected = exported.getJSONArray(table.getKey());
            if (table.getKey().equals("Metadata")) {
                for (int i = 1; i < expected.length(); i++) {
                    JSONArray row = expected.getJSONArray(i);
                    if (row.getString(0).equals("final_revision") || row.getString(0).equals("ledger_revision")) {
                        row.put(1, Long.toString(publishedRevision));
                    }
                }
            }
            assertEquals(table.getKey(), expected.toString(), new JSONArray(table.getValue()).toString());
        }
    }

    private void verifySystemSave(byte[] expected) throws Exception {
        click("Collection");
        click("Export AI inventory");
        visible("BF Revived inventory.json");
        device.pressBack();
        visible("AI inventory export canceled.");

        click("Collection");
        click("Export AI inventory");
        visible("BF Revived inventory.json");
        UiObject2 roots = device.wait(Until.findObject(By.desc("Show roots")), 2_000);
        if (roots != null) {
            roots.click();
            visible("Save to");
            BySelector downloadRoot = By.res("android", "title").text("Downloads");
            click(downloadRoot, "Downloads root");
            assertTrue("Picker locations drawer closed", device.wait(Until.gone(By.text("Save to")), UI_TIMEOUT));
        }
        screenshot("ai-inventory-system-picker");
        click("Save");
        visible("AI inventory JSON saved. Exact SHA-256 readback verified.");
        screenshot("ai-inventory-save-confirmed");

        ByteArrayOutputStream saved = new ByteArrayOutputStream();
        // UiAutomation passes a tokenized command to Runtime.exec, so let find resolve the filename spaces.
        String readDownloads = "find /sdcard/Download -maxdepth 1 -type f -name BF?Revived?inventory.json -exec cat {} +";
        try (ParcelFileDescriptor.AutoCloseInputStream input = new ParcelFileDescriptor.AutoCloseInputStream(
                instrumentation.getUiAutomation().executeShellCommand(readDownloads))) {
            byte[] buffer = new byte[8192];
            for (int count; (count = input.read(buffer)) != -1;) saved.write(buffer, 0, count);
        }
        assertArrayEquals("Files saved by Android contain all eight tables byte for byte", expected, saved.toByteArray());
        File directory = instrumentation.getTargetContext().getExternalFilesDir("android-test");
        assertNotNull(directory);
        try (FileOutputStream output = new FileOutputStream(new File(directory, "ai-export-fixture.json"))) {
            saved.writeTo(output);
        }
    }

    @Test public void seedCompactProcessRestart() throws Exception {
        AndroidStageProtocol.seedCompactProcessRestart(instrumentation.getTargetContext());
    }
    @Test public void recoverCompactAfterProcessRestart() throws Exception {
        AndroidStageProtocol.recoverCompactProcessRestart(instrumentation.getTargetContext());
    }

    @Test public void seedPackedProcessRestart() throws Exception {
        AndroidStageProtocol.seedPackedProcessRestart(instrumentation.getTargetContext());
    }
    @Test public void recoverPackedAfterProcessRestart() throws Exception {
        AndroidStageProtocol.recoverPackedProcessRestart(instrumentation.getTargetContext());
    }

    @Test public void seedSegmentedProcessRestart() throws Exception {
        AndroidStageProtocol.seedSegmentedProcessRestart(instrumentation.getTargetContext());
    }
    @Test public void recoverSegmentedAfterProcessRestart() throws Exception {
        AndroidStageProtocol.recoverSegmentedProcessRestart(instrumentation.getTargetContext());
    }
    @Test public void internalArchiveScreenUsesExistingPackage() throws Exception {
        launchFixture(200,2,true);
        android.content.pm.ActivityInfo info=instrumentation.getTargetContext().getPackageManager().getActivityInfo(
            new android.content.ComponentName(PACKAGE,ArchiveOnlyActivity.class.getName()),0);
        assertEquals(PACKAGE,info.packageName);assertTrue(!info.exported);
        Instrumentation.ActivityMonitor monitor=instrumentation.addMonitor(ArchiveOnlyActivity.class.getName(),null,false);
        try {
            click("Settings");click("Recovery");click("Archive tracker (read-only)");
            android.app.Activity archive=instrumentation.waitForMonitorWithTimeout(monitor,UI_TIMEOUT);
            assertNotNull("Recovery must launch the internal archive activity",archive);
            assertTrue(archive instanceof ArchiveOnlyActivity);
            visible("Read-only tracker archive");
            UiObject2 authorize=device.wait(Until.findObject(By.pkg(PACKAGE).text(Pattern.compile("Authorize and verify archive",Pattern.CASE_INSENSITIVE))),UI_TIMEOUT);
            assertNotNull("Archive authorization button must be visible",authorize);
            assertTrue(authorize.isEnabled());
            UiObject2 readiness=device.wait(Until.findObject(By.pkg(PACKAGE).text("Check cleanup readiness")),UI_TIMEOUT);
            assertNotNull("Cleanup readiness action must be visible",readiness);assertTrue(readiness.isEnabled());
            UiObject2 save=device.wait(Until.findObject(By.pkg(PACKAGE).text(Pattern.compile("Save verified ZIP",Pattern.CASE_INSENSITIVE))),UI_TIMEOUT);
            assertNotNull("Archive save button must be visible",save);
            assertTrue(!save.isEnabled());
            // No Google authorization or network action requested.
            device.pressBack();visible("Sync All");
        } finally { instrumentation.removeMonitor(monitor); }
    }
    @Test public void privateLiteralLedgerArchiveReadOnly() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        SpreadsheetFixture sheets=new SpreadsheetFixture(true,true);
        R80BulkIndex index=sheets.seedCompactSource(R86MembershipTest.snapshot(100,1,3),20);
        File dir=new File(instrumentation.getTargetContext().getNoBackupFilesDir(),"r161-archive-fixture-"+System.nanoTime());
        assertTrue(dir.mkdir());File archive=new File(dir,"literal.zip");File bad=new File(dir,"interrupted.zip");
        try{
            GoogleSheetsTransport transport=sheets.transport(true);
            int writes=sheets.writes();List<List<String>> before=sheets.ledger();
            int reads=sheets.reads();
            // A normal write-capable transport must not acquire an archive.
            org.junit.Assert.assertThrows(IOException.class,()->sheets.transport().archiveLiteralLedger(bad));
            assertEquals(reads,sheets.reads());assertTrue(!bad.exists());
            assertTrue(MainActivity.tryAcquireBackgroundStorage());
            try{org.junit.Assert.assertThrows(IOException.class,()->ArchiveOnlyActivity.acquireWithStorageLock(transport,bad));
                assertEquals(reads,sheets.reads());assertTrue(!bad.exists());assertTrue(!MainActivity.tryAcquireBackgroundStorage());}
            finally{MainActivity.releaseBackgroundStorage();}
            R161LedgerArchive.Receipt receipt=ArchiveOnlyActivity.acquireWithStorageLock(transport,archive);
            assertTrue(MainActivity.tryAcquireBackgroundStorage());MainActivity.releaseBackgroundStorage();
            assertEquals(index.lastRow(),receipt.source.get("rows"));
            assertEquals(index.historyDigestHex(),receipt.source.get("history_sha256"));
            assertTrue(archive.isFile()&&receipt.bytes>0);assertEquals(writes,sheets.writes());assertEquals(before,sheets.ledger());
            org.junit.Assert.assertThrows(IOException.class,()->transport.appendRaw(before.subList(1,2)));
            assertEquals(writes,sheets.writes());assertTrue(!transport.attemptedWrite());
            File copy=new File(dir,"verified-copy.zip");
            try{R163ArchiveExport.save(archive,receipt,new R163ArchiveExport.Destination(){
                public java.io.OutputStream openWrite()throws IOException{return new java.io.FileOutputStream(copy); }
                public java.io.InputStream openRead()throws IOException{return new java.io.FileInputStream(copy); }
            });assertEquals(receipt.bytes,copy.length());}finally{copy.delete();}
            sheets.advanceDuringNextLedgerRead();
            org.junit.Assert.assertThrows(IOException.class,()->ArchiveOnlyActivity.acquireWithStorageLock(sheets.transport(true),bad));
            assertTrue(!bad.exists());assertEquals(writes,sheets.writes());assertEquals(before,sheets.ledger());
        }finally{archive.delete();bad.delete();dir.delete();}
    }
    @Test public void privateCleanupReadinessUsesGetOnlyNativeEvidence() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        SpreadsheetFixture sheets=new SpreadsheetFixture(true,true);
        R80BulkIndex index=sheets.seedCompactSource(R86MembershipTest.snapshot(100,1,3),20);
        sheets.installPackedLegacyPrior(AiInventorySnapshot.verifiedTables(index),AiStageJson.digest(index.encodeCheckpoint(TrackerBinding.APPROVED)),20,true);
        sheets.unexpectedFixtureGrid(true);
        int reads=sheets.reads(),writes=sheets.writes();String pointer=sheets.foregroundPointer();
        org.junit.Assert.assertThrows(IOException.class,()->sheets.transport().cleanupObservation());
        assertEquals(reads,sheets.reads());
        Context context=instrumentation.getTargetContext();
        GoogleSheetsTransport transport=sheets.transport(true);
        byte[] report=MainActivity.withArchiveStorageLock(()->{
            Map<String,Boolean> before=R173LocalEvidence.inspect(context,TrackerBinding.APPROVED);
            R173CleanupEvidence.Observation a=transport.cleanupObservation(),b=transport.cleanupObservation();
            Map<String,Boolean> after=R173LocalEvidence.inspect(context,TrackerBinding.APPROVED);
            return R173CleanupEvidence.report(TrackerBinding.APPROVED,context.getPackageName(),BuildConfig.VERSION_CODE,a,b,before,after);
        });
        JSONObject proof=new JSONObject(new String(report,StandardCharsets.UTF_8));
        assertEquals(20L,proof.getLong("observed_revision"));assertEquals(pointer,proof.getString("pointer"));
        assertEquals(8,proof.getJSONArray("active_ids").length());assertEquals(1,proof.getJSONArray("candidate_ids").length());
        assertEquals(29000,proof.getJSONArray("candidate_ids").getInt(0));assertEquals(4L,proof.getLong("candidate_cells"));
        assertTrue(proof.getBoolean("native_ownership_verified"));assertTrue(!proof.getBoolean("pending_state_verified"));
        assertTrue(!proof.getBoolean("delete_authorized"));assertTrue(!proof.getBoolean("write_authorized"));
        assertEquals(writes,sheets.writes());assertEquals(pointer,sheets.foregroundPointer());assertTrue(!transport.attemptedWrite());
        android.content.SharedPreferences p=context.getSharedPreferences("bulk_append_receipts",Context.MODE_PRIVATE);
        String key="r173-fixture-"+System.nanoTime();assertTrue(p.edit().putString(key,"fixture").commit());
        try{assertTrue(R173LocalEvidence.inspect(context,TrackerBinding.APPROVED).get("append_receipt"));}finally{p.edit().remove(key).commit();}
        sheets.foregroundFault("no workbook approval");
        org.junit.Assert.assertThrows(IOException.class,()->transport.cleanupObservation());assertEquals(writes,sheets.writes());
    }
    @Test public void privateCapacityPreflightRefusesBeforeLedgerAppend() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        SpreadsheetFixture sheets=new SpreadsheetFixture(true,true);
        sheets.capacityFixtureHeadroom(1);
        Context context=instrumentation.getTargetContext();
        ProvisionalCheckpointFile.bulkIndex(context).delete();ProvisionalCheckpointFile.projectionReceipt(context).delete();GoogleSheetsTransport.clearBulkIndex();
        try{
        GoogleSheetsTransport transport=combinedTransport(context,sheets);transport.verifyAiDestination();
        List<List<String>> original=sheets.ledger();String pointer=sheets.foregroundPointer();
        AiWorkbookCapacity.Exceeded e=org.junit.Assert.assertThrows(AiWorkbookCapacity.Exceeded.class,
            ()->new SheetsWriter(transport).publishBulk(R86MembershipTest.snapshot(100,1,3)));
        assertEquals(9999999L,e.allocated);assertTrue(e.additional>1);
        assertEquals(0,sheets.writes());assertEquals(original,sheets.ledger());assertEquals(pointer,sheets.foregroundPointer());
        sheets.capacityFixtureHeadroom(20000);
        GoogleSheetsTransport retry=combinedTransport(context,sheets);retry.verifyAiDestination();
        assertEquals(SheetsWriter.Outcome.WRITTEN,new SheetsWriter(retry).publishBulk(R86MembershipTest.snapshot(101,1,3)));
        assertTrue(sheets.appends()>0);assertEquals(1,sheets.rosterWrites());
        assertNull(ProvisionalCheckpointFile.projectionReceipt(context).read());
        assertNotNull(ProvisionalCheckpointFile.bulkIndex(context).read());
        }finally{ProvisionalCheckpointFile.bulkIndex(context).delete();ProvisionalCheckpointFile.projectionReceipt(context).delete();GoogleSheetsTransport.clearBulkIndex();}
    }
    @Test public void privateGroupedRetainedUsesExactNativeWire() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        AndroidStageProtocol.runRetainedWire();
    }
    @Test public void privateSegmentedLifecycleRecovery() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        AndroidStageProtocol.runSegmentedLifecycle(instrumentation.getTargetContext());
    }
    @Test public void privateSegmentedLifecycleScale() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        AndroidStageProtocol.runSegmentedLifecycleScale(instrumentation.getTargetContext());
    }
    @Test public void privateCurrentSegmentedLifecycleScale() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        AndroidStageProtocol.runCurrentSegmentedLifecycleScale(instrumentation.getTargetContext());
    }
    @Test public void privateSegmentedProductionScale() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        AndroidStageProtocol.runPackedProductionScale(instrumentation.getTargetContext(),true);
    }

    @Test public void privatePackedProductionScale() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        AndroidStageProtocol.runPackedProductionScale(instrumentation.getTargetContext());
    }

    @Test public void privateSegmentedForegroundUsesExactLedgerAndAllocation() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        AndroidStageProtocol.runPackedForeground(instrumentation.getTargetContext(),true);
    }

    @Test public void privatePackedForegroundUsesExactLedgerAndAllocation() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        AndroidStageProtocol.runPackedForeground(instrumentation.getTargetContext());
    }

    @Test public void privateCompactForegroundUsesExactLedgerAndAllocation() throws Exception {
        org.junit.Assume.assumeTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        AndroidStageProtocol.runCompactForeground(instrumentation.getTargetContext());
    }

    @Test public void compactWriterRecoversAllocationAndPointer() throws Exception {
        AndroidStageProtocol.runCompactWriter(instrumentation.getTargetContext());
    }

    @Test public void compactReaderUsesBoundedLiteralTransport() throws Exception {
        AndroidStageProtocol.runCompactReader(instrumentation.getTargetContext());
    }

    @Test public void stagedPublicationMatchesPythonAndReplaysFaults() throws Exception {
        AndroidStageProtocol.run(instrumentation.getTargetContext());
    }

    @Test public void stagedPublicationUsesSimulatedSheetsTransport() throws Exception {
        AndroidStageProtocol.runSheetsWire();
    }

    private static void assertAiCell(JSONArray rows, String key, String value) throws Exception {
        for (int i = 1; i < rows.length(); i++) {
            JSONArray row = rows.getJSONArray(i);
            if (key.equals(row.getString(0))) {
                assertEquals(value, row.getString(1));
                return;
            }
        }
        throw new AssertionError("Missing AI metadata field " + key);
    }

    private static boolean hasHistoricalField(JSONArray rows, int copy) throws Exception {
        for (int i = 1; i < rows.length(); i++) {
            JSONArray row = rows.getJSONArray(i);
            if (Integer.toString(copy).equals(row.getString(0)) && "level".equals(row.getString(1))
                && "HISTORICAL_LAST_RECORDED".equals(row.getString(3))) return true;
        }
        return false;
    }

    private void sync(String phase, SpreadsheetFixture sheets, String expected) {
        int reads = sheets.reads(), writes = sheets.writes();
        long start = SystemClock.elapsedRealtime();
        click("Sync All");
        visible("Review bulk Sync All");
        click("Upload bulk");
        visible(expected, phase.startsWith("foreground-ai-") ? 90_000 : UI_TIMEOUT);
        long elapsed = SystemClock.elapsedRealtime() - start;
        Debug.MemoryInfo memory = new Debug.MemoryInfo();
        Debug.getMemoryInfo(memory);
        Log.i("BF-Sync-Benchmark", phase + " wall_ms=" + elapsed + " app_pss_kib=" + memory.getTotalPss()
            + " simulated_gets=" + (sheets.reads() - reads) + " simulated_posts=" + (sheets.writes() - writes));
    }

    private static void assertSingleDelta(SpreadsheetFixture sheets, int offset, String level) {
        List<List<String>> rows = sheets.ledger();
        List<List<String>> appended = rows.subList(offset, rows.size());
        assertEquals("Only one changed data field", 1,
            appended.stream().filter(row -> "PROVISIONAL_FIELD".equals(row.get(11))).count());
        assertLedgerField(appended, "bulk-1", "level", level);
    }

    private static void assertLedgerField(List<List<String>> rows, String record, String field, String value) {
        assertTrue("Missing expected literal field " + field,
            rows.stream().anyMatch(row -> record.equals(row.get(5)) && field.equals(row.get(7)) && value.equals(row.get(8))));
    }

    private static void assertRoster(SpreadsheetFixture sheets, int copies, String level) throws Exception {
        List<List<String>> rows = sheets.roster();
        assertEquals(copies + 2, rows.size());
        assertEquals(rows, R88Projection.validate(rows, rows.get(0).get(1)));
        assertEquals("1", rows.get(2).get(0));
        assertEquals(level, rows.get(2).get(5));
        assertEquals(R88Projection.CURRENT, rows.get(2).get(8));
    }

    private static String profile(int copies, int level) {
        return profile(copies, level, 9001);
    }

    private static String profile(int copies, int level, int sphere) {
        StringBuilder units = new StringBuilder();
        for (int id = 1; id <= copies; id++) {
            if (id > 1) units.append(',');
            units.append("{\"user_unit_id\":").append(id)
                .append(",\"unit_id\":100,\"name\":\"Synthetic unit\",\"level\":")
                .append(id == 1 ? level : 140);
            if (id == 1) units.append(",\"omni_level\":3,\"imps\":{\"hp\":100},"
                + "\"sp\":{\"spent\":60,\"options\":[{\"skills\":[712,713]}]},\"sphere_by_slot\":[").append(sphere).append(",null]");
            units.append('}');
        }
        return "{\"ok\":true,\"data\":{\"units\":[" + units + "],"
            + "\"items\":[{\"item_id\":9001,\"name\":\"Synthetic sphere\",\"type\":3,\"owned\":2,\"stock\":1,\"worn\":1}],"
            + "\"squads\":[{\"deck_type\":1,\"number\":1,\"slots\":[{\"user_unit_id\":1,\"leader\":true}]}],"
            + "\"player\":{\"friend_id\":1234567,\"unit_box\":{\"used\":" + copies + ",\"capacity\":5000}}}}";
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

    private void launchFixture(int profileStatus, int declaredCopies, boolean signedIn) throws InterruptedException {
        launchFixture(profileStatus, declaredCopies, signedIn, null);
    }

    private void launchFixture(int profileStatus, int declaredCopies, boolean signedIn, String profileBody)
            throws InterruptedException {
        if (web == null) {
            activity = launchActivity();
            // The app's initial origin load is blocked by the emulator firewall.
            // Let that navigation finish before changing the serving client.
            visible("Page failed to load");
            visible("Webpage not available");
            instrumentation.runOnMainSync(() -> {
                // Synthetic uploads use only the in-process Sheets connection.
                assertTrue(activity.getPreferences(Context.MODE_PRIVATE).edit().putString("approved_tracker",
                    SpreadsheetFixture.TRACKER).commit());
                web = findWebView(activity.findViewById(android.R.id.content));
            });
        }
        assertNotNull(web);
        String fixtureUrl = HOME + "?bf_fixture=" + (++fixtureGeneration);
        instrumentation.runOnMainSync(() -> {
            web.stopLoading();
            WebViewClient original = web.getWebViewClient();
            if (original instanceof FixtureClient) original = ((FixtureClient) original).production;
            web.setWebViewClient(new FixtureClient(original, profileStatus, declaredCopies, signedIn,
                profileBody, fixtureUrl));
            web.loadUrl(fixtureUrl);
        });
        visible("Revived page loaded");
        String marker = signedIn ? "Fixture Items" : "Synthetic sign-in page";
        String ready = "location.href === " + JSONObject.quote(fixtureUrl) + " && document.readyState === 'complete'"
            + " && document.body !== null && document.body.textContent.includes(" + JSONObject.quote(marker) + ")";
        // A rendered WebView can retain stale accessibility nodes during a same-origin navigation.
        long deadline = SystemClock.elapsedRealtime() + UI_TIMEOUT;
        do {
            if ("true".equals(evaluate(ready))) return;
            SystemClock.sleep(75);
        } while (SystemClock.elapsedRealtime() < deadline);
        screenshot("webview-fixture-not-ready");
        throw new AssertionError("Synthetic WebView document did not finish loading: " + marker);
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
        return visible(text, UI_TIMEOUT);
    }

    private UiObject2 visible(String text, long timeout) {
        UiObject2 found = device.wait(Until.findObject(By.textContains(text)), timeout);
        if (found == null) {
            screenshot("failure-before-instrumentation-exit");
            assertNotNull("Expected Android text: " + text, found);
        }
        return found;
    }

    private void click(String text) {
        click(By.text(Pattern.compile(Pattern.quote(text), Pattern.CASE_INSENSITIVE)), text);
    }

    private void click(BySelector selector, String label) {
        for (int attempt = 0; attempt < 3; attempt++) {
            UiObject2 button = device.wait(Until.findObject(selector), UI_TIMEOUT);
            assertNotNull("Expected Android action: " + label, button);
            try {
                button.click();
                return;
            } catch (StaleObjectException e) {
                if (attempt == 2) throw e;
            }
        }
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
        private final String profileBody, fixtureUrl;

        FixtureClient(WebViewClient production, int profileStatus, int declaredCopies, boolean signedIn,
                String profileBody, String fixtureUrl) {
            this.production = production;
            this.profileStatus = profileStatus;
            this.declaredCopies = declaredCopies;
            this.signedIn = signedIn;
            this.profileBody = profileBody;
            this.fixtureUrl = fixtureUrl;
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            if ("GET".equals(request.getMethod()) && MainActivity.trusted(url)
                && (url.getQuery() == null || fixtureUrl.equals(url.toString()))) {
                String path = url.getPath();
                if ("/my-summoner/".equals(path)) {
                    return response("text/html", 200, "OK", signedIn
                        ? "<!doctype html><a href='/my-summoner/items'>Fixture Items</a>"
                        : "<!doctype html><h1>Synthetic sign-in page</h1>");
                }
                if ("/my-summoner/items".equals(path)) {
                    return response("text/html", 200, "OK", "<!doctype html><h1 id='bfc-pane-title'>Items</h1>"
                        + "<a href='/my-summoner/items'>Fixture Items</a>"
                        + "<main class='bfc-items'>Synthetic Items</main>"
                        // Make the expired response arrive before the page finishes. The 401 status must survive it.
                        + (profileStatus == 401 ? "<script src='/companion/api/profile'></script>"
                            : "<script>fetch('/companion/api/profile').then(r => r.json());</script>"));
                }
                if ("/companion/api/profile".equals(path)) {
                    profileRequests.incrementAndGet();
                    if (profileStatus != 200) return response("application/json", profileStatus,
                        profileStatus == 429 ? "Too Many Requests" : "Unauthorized", "{}");
                    if (profileBody != null) return response("application/json", 200, "OK", profileBody);
                    return response("application/json", 200, "OK", "{\"ok\":true,\"data\":{"
                        + "\"units\":[{\"user_unit_id\":1,\"unit_id\":100,\"level\":150,\"omni_level\":3,\"dual_bb\":true},"
                        + "{\"user_unit_id\":2,\"unit_id\":100,\"level\":150,\"dual_bb\":false}],"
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

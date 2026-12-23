package com.hmoobgod.bfrevivedsync;

import android.os.SystemClock;
import android.webkit.WebView;
import androidx.webkit.ScriptHandler;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TimeZone;
import java.util.concurrent.Executor;

/** One owner-initiated frontend navigation. All account values cross after native validation. */
final class R73BulkCapture {
    static final String ITEMS = "https://bfrevive.net/my-summoner/items";
    private static final String TAKE = "window.__bfBulkCapture ? window.__bfBulkCapture.take() : null";
    private static final String STOP = "if(window.__bfBulkCapture)window.__bfBulkCapture.stop()";
    private static final int TIMEOUT_MILLIS = 15000;
    private static final int MAX_CALLBACK = 5 * 1024 * 1024;

    interface Listener {
        void complete(ProvisionalUnitSnapshot snapshot, String summary);
        void stopped(String message);
    }

    private final WebView web;
    private final Executor worker;
    private final Listener listener;
    private ScriptHandler script;
    private boolean active;
    private boolean startedDocument;
    private boolean polling;
    private Runnable timeout;
    private long generation;
    private long retryAt;

    R73BulkCapture(WebView web, Executor worker, Listener listener) {
        this.web = web;
        this.worker = worker;
        this.listener = listener;
    }

    boolean active() { return active; }
    boolean rateLimited() { return SystemClock.elapsedRealtime() < retryAt; }

    private int previousCache;
    private String engine;
    private String retryScope;
    private boolean manualRefresh;
    boolean start(String source) { return start(source,false); }
    boolean start(String source,boolean manual) {
        if(active)return false;
        manualRefresh=manual;
        return start(source,null);
    }
    private boolean start(String source,String second) {
        if (active || rateLimited() || !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return false;
        try {
            script = WebViewCompat.addDocumentStartJavaScript(web, source, Collections.singleton("https://bfrevive.net"));
        } catch (RuntimeException unavailable) {
            return false;
        }
        previousCache=web.getSettings().getCacheMode();
        web.getSettings().setCacheMode(android.webkit.WebSettings.LOAD_NO_CACHE);
        engine=source;
        retryScope=second;
        final long current = ++generation;
        active = true;
        timeout = () -> {
            if (active && current == generation) fail("The Items page did not deliver a usable profile. Use Scan page.");
        };
        web.postDelayed(timeout,TIMEOUT_MILLIS);
        web.loadUrl(ITEMS);
        return true;
    }

    void pageStarted(String url) {
        if (!active) return;
        if (!ITEMS.equals(url) || startedDocument) {
            fail("Bulk sync cancelled after navigation.");
            return;
        }
        startedDocument = true;
    }

    void history(String url) {
        if (active && startedDocument && !ITEMS.equals(url)) fail("Bulk sync cancelled after navigation.");
    }

    void pageFinished(String url) {
        if (!active || !startedDocument || polling || !ITEMS.equals(url) || !ITEMS.equals(web.getUrl())) return;
        removeScript();
        polling = true;
        poll(generation);
    }

    void httpError(int status, Map<String,String> headers) {
        if (status == 429) {
            String header = null;
            if (headers != null) {
                for (Map.Entry<String,String> entry : headers.entrySet()) {
                    if ("Retry-After".equalsIgnoreCase(entry.getKey())) { header = entry.getValue(); break; }
                }
            }
            rememberRateLimit(header);
            if (active) fail("My Summoner is rate limiting requests. Sync stopped. Wait for Retry-After.");
        } else if (active && (status == 401 || status == 403)) {
            fail("My Summoner sign-in is required. Sign in and try Sync All again.");
        }
    }

    private void rememberRateLimit(String header) {
        final long now = SystemClock.elapsedRealtime();
        long millis = 60000;
        if (header != null) {
            try {
                if (header.matches("[0-9]+")) {
                    long seconds = Long.parseLong(header);
                    millis = Math.min(seconds,(Long.MAX_VALUE-now)/1000L)*1000L;
                } else {
                    SimpleDateFormat format = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'",Locale.US);
                    format.setTimeZone(TimeZone.getTimeZone("GMT"));
                    format.setLenient(false);
                    ParsePosition position = new ParsePosition(0);
                    Date date = format.parse(header,position);
                    if (date != null && position.getIndex() == header.length()) millis = Math.max(0,date.getTime()-System.currentTimeMillis());
                }
            } catch (NumberFormatException ignored) {
                millis = Long.MAX_VALUE-now;
            }
        }
        retryAt = Math.max(retryAt,now+Math.min(millis,Long.MAX_VALUE-now));
    }

    private void poll(long current) {
        if (!active || current != generation || !ITEMS.equals(web.getUrl())) return;
        web.evaluateJavascript(TAKE, raw -> {
            if (!active || current != generation || !ITEMS.equals(web.getUrl())) return;
            if (raw == null || "null".equals(raw)) {
                web.postDelayed(() -> poll(current),250);
                return;
            }
            if (raw.length() > MAX_CALLBACK) {
                fail("Bulk profile exceeds the supported size. Use Scan page.");
                return;
            }
            final long observedAt = System.currentTimeMillis();
            worker.execute(() -> decode(current,raw,observedAt));
        });
    }

    private void decode(long current, String raw, long observedAt) {
        try {
            JSONObject data = new JSONObject(raw);
            String code = data.getString("code");
            if (!"READY".equals(code)) {
                web.post(() -> {
                    if (!active || current != generation) return;
                    if ("HTTP_429".equals(code)) {
                        rememberRateLimit(data.optString("retryAfter",null));
                        fail("My Summoner is rate limiting requests. Sync stopped. Wait for Retry-After.");
                    } else if ("HTTP_401".equals(code) || "HTTP_403".equals(code)) {
                        fail("My Summoner sign-in is required. Sign in and try Sync All again.");
                    } else {
                        fail("Bulk profile coverage could not be confirmed. Use Scan page.");
                    }
                });
                return;
            }
            final boolean review=data.optBoolean("reviewEmptyBuild",false);
            final boolean incomplete=data.optBoolean("incompleteSquad",false);
            final int expected = data.getInt("expected"), detailed = data.getInt("detailed");
            if (detailed < 0 || detailed > expected) throw new IOException("bulk detail count");
            List<R73BulkData.Record> records = new ArrayList<>();
            readRecords(data.getJSONArray("units"),"UNITS",5000,records);
            readRecords(data.getJSONArray("items"),"ITEMS",2500,records);
            readRecords(data.getJSONArray("squads"),"SQUADS",100,records);
            Map<String,String> account = fields(data.getJSONObject("account"));
            if (!Integer.toString(expected).equals(account.get("unit_box_used"))) throw new IOException("bulk count mismatch");
            records.add(new R73BulkData.Record("ACCOUNT","current",account));
            final String scope = data.getString("scope");
            final ProvisionalUnitSnapshot snapshot = ProvisionalUnitSnapshot.createBulk(observedAt,expected,scope,records);
            final String summary = expected + " unique owned copies matched the profile’s box count. " +
                detailed + " copies included Imp, SP or ordered sphere evidence.\n" +
                count(records,"ITEMS") + " item records, " + count(records,"SPHERES") + " sphere records, " +
                count(records,"SQUADS") + " squad records, and " + account.size() + " account fields.\n\n" +
                "Owned copies with data\n" +
                coverage(records,"Typing","type") + coverage(records,"BB / SBB","bb_level","sbb_level") +
                coverage(records,"Imps","imp_hp","imp_atk","imp_def","imp_rec") +
                coverage(records,"SP spent / selection IDs","sp_spent","sp_skill_ids") +
                coverage(records,"Sphere assignments","sphere_by_slot","spheres") +
                coverage(records,"Elgif / Omni boost / evolution ID","elgif_id","omni_boost","evolution_id") +
                coverage(records,"DBB flag (dual_bb)","dual_bb") +
                omniSummary(records,expected) +
                candidateSummary(data.optJSONObject("candidateCounts"),expected) +
                detailSummary(data.optJSONObject("detailCounts"),expected) +
                dbbSummary(data.optJSONObject("dbbCounts"),expected) +
                ("UNVERIFIED".equals(scope)?"\nIncremental matching is unavailable for this capture.":"");
            web.post(() -> {
                if (!active || current != generation || !ITEMS.equals(web.getUrl())) return;
                String source=engine;
                if(retryScope!=null&&!retryScope.equals(scope)){
                    fail("Account changed during refresh. Capture cancelled.");return;
                }
                boolean again=(incomplete || (manualRefresh && review)) && retryScope==null && scope.startsWith("bulk-");
                stop();
                if(again && start(source,scope))return;
                snapshot.sourceCoverage=(incomplete?"Squad details incomplete • check SP and spheres.\n" :review?"Squad review • Level 150 with zero SP and empty spheres.\n":"")+summary;
                listener.complete(snapshot,summary);
            });
        } catch (JSONException | IOException | RuntimeException rejected) {
            web.post(() -> {
                if (active && current == generation) fail("Bulk profile could not be validated. Use Scan page.");
            });
        }
    }

    private static String omniSummary(List<R73BulkData.Record> records,int expected){
        int[] levels=new int[4];
        int known=0;
        for(R73BulkData.Record record:records){
            if(!"UNITS".equals(record.category))continue;
            String value=record.fields.get("omni_boost");
            if(value!=null){levels[Integer.parseInt(value)]++;known++;}
        }
        return "\nValidated Omni boost distribution: 0="+levels[0]+", +1="+levels[1]+", +2="+levels[2]+", +3="+levels[3]+", unknown="+(expected-known)+".\n";
    }
    private static String detailSummary(JSONObject counts,int expected)throws JSONException{
        if(counts==null)return "";
        String[] keys={"elgif","extra_skill_id","extra_passive_skill_id","extra_skill","elgif_id","sp_object","sp_options_array","sp_skill_objects","sp_skill_scalar_ids"};
        if(counts.length()!=keys.length)throw new JSONException("detail count shape");
        StringBuilder result=new StringBuilder("\nElgif/SP candidate shapes (diagnostic counts only):");
        for(String key:keys){
            Object raw=counts.get(key);
            if(!(raw instanceof Integer))throw new JSONException("detail count type");
            int n=(Integer)raw;if(n<0||n>expected)throw new JSONException("detail count");
            result.append("\n").append(key).append(" — ").append(n);
        }
        return result.append('\n').toString();
    }
    private static String dbbSummary(JSONObject counts,int expected)throws JSONException{
        if(counts==null)return "";
        String[] keys={"unit_unlocked","unit_partner","profile_info","profile_levels","profile_master","profile_recipes"};
        if(counts.length()!=keys.length)throw new JSONException("DBB count shape");
        StringBuilder result=new StringBuilder("\nDBB candidate presence (diagnostic only; zero does not mean locked):");
        for(String key:keys){Object raw=counts.get(key);if(!(raw instanceof Integer))throw new JSONException("DBB count type");
            int n=(Integer)raw;if(n<0||n>(key.startsWith("unit_")?expected:1))throw new JSONException("DBB count bounds");
            result.append("\n").append(key).append(" — ").append(n);}
        return result.append('\n').toString();
    }
    private static String candidateSummary(JSONObject counts,int expected)throws JSONException{
        if(counts==null)return "";
        String[] keys={"omni_level","fe_sp","fe_used_sp","fe_max_sp","fe_skill_info","extra_passive_skill_id2","add_extra_passive_skill_id"};
        if(counts.length()!=keys.length)throw new JSONException("candidate count shape");
        StringBuilder out=new StringBuilder("\nServer-schema field presence (counts only; Omni boost mapped separately):");
        for(String key:keys){int n=counts.getInt(key);if(n<0||n>expected)throw new JSONException("candidate count");out.append("\n").append(key).append(" — ").append(n);}
        return out.append('\n').toString();
    }
    private static String coverage(List<R73BulkData.Record> records,String label,String... fields) {
        StringBuilder result=new StringBuilder(label).append(" — ");
        for (int i=0;i<fields.length;i++) {
            if(i>0)result.append(" / ");
            int count=0;
            for (R73BulkData.Record record:records) {
                if ("UNITS".equals(record.category)&&record.fields.containsKey(fields[i]))count++;
            }
            result.append(count);
        }
        return result.append('\n').toString();
    }

    private static int count(List<R73BulkData.Record> records, String category) {
        int n = 0;
        for (R73BulkData.Record rec : records) if (category.equals(rec.category)) n++;
        return n;
    }

    private static Map<String,String> fields(JSONObject object) throws JSONException {
        if (object.length() > 50) throw new JSONException("bulk columns");
        Map<String,String> result = new TreeMap<>();
        for (Iterator<String> keys = object.keys(); keys.hasNext();) {
            String key = keys.next();
            Object value = object.get(key);
            if (!(value instanceof String)) throw new JSONException("bulk value");
            result.put(key,(String)value);
        }
        return result;
    }

    private static void readRecords(JSONArray list, String category, int max, List<R73BulkData.Record> result) throws JSONException, IOException {
        if (list.length() > max) throw new IOException("bulk record count");
        for (int i = 0; i < list.length(); i++) {
            JSONObject row = list.getJSONObject(i);
            Map<String,String> fields = fields(row.getJSONObject("fields"));
            String actual = "ITEMS".equals(category) && R73BulkData.isSphere(fields.get("type")) ? "SPHERES" : category;
            result.add(new R73BulkData.Record(actual,row.getString("id"),fields));
        }
    }

    private void removeScript() {
        if (script != null) { script.remove(); script = null; }
    }

    void fail(String message) {
        if (!active) return;
        stop();
        listener.stopped(message);
    }

    void stop() {
        if (!active) return;
        active = false;
        engine=null;retryScope=null;
        web.getSettings().setCacheMode(previousCache);
        startedDocument = false;
        polling = false;
        generation++;
        web.removeCallbacks(timeout);
        timeout = null;
        removeScript();
        if (ITEMS.equals(web.getUrl())) web.evaluateJavascript(STOP,null);
    }
}

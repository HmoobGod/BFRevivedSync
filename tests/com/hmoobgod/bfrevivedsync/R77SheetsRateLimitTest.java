package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public final class R77SheetsRateLimitTest {
    private static int checks;

    private static final class Time {
        long elapsed = 100;
        long wall = 1_445_412_480_000L; // Wed, 21 Oct 2015 07:28:00 GMT
        final SheetsRateLimit.Window quota = new SheetsRateLimit.Window(() -> elapsed, () -> wall);
    }

    private static final class Sheet implements SheetsWriter.Transport {
        final Time time = new Time();
        final List<List<String>> cells = new ArrayList<>(Collections.singletonList(SheetsSnapshot.HEADER));
        int reads;
        int appends;
        boolean limitAppend;
        boolean limitReadback;
        boolean loseAppendReply;

        @Override public List<List<String>> readOwnedTab() throws IOException {
            reads++;
            time.quota.check();
            return new ArrayList<>(cells);
        }

        @Override public void appendRaw(List<List<String>> rows) throws IOException {
            appends++;
            time.quota.check();
            if (limitAppend) throw time.quota.record("45");
            cells.addAll(rows);
            if (loseAppendReply) throw new IOException("Reply lost");
            if (limitReadback) throw time.quota.record("45");
        }
    }

    private interface Work { void run() throws IOException; }

    private static SheetsRateLimit limited(Work work) throws IOException {
        try {
            work.run();
        } catch (SheetsRateLimit e) {
            return e;
        }
        throw new AssertionError("Expected a Sheets pause");
    }

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        checks++;
    }

    private static void window() throws IOException {
        Time time = new Time();
        check(time.quota.record(" 90 ").remainingSeconds == 90, "delta Retry-After");
        time.elapsed += 89_001;
        time.wall += 500_000;
        check(limited(time.quota::check).remainingSeconds == 1, "use elapsed time for waiting");
        check(time.quota.record("0").remainingSeconds == 1, "do not shorten an active wait");
        time.elapsed += 999;
        time.quota.check();
        check(time.quota.record(null).remainingSeconds == 60, "missing header");
        check(new Time().quota.record("invalid").remainingSeconds == 60, "unreadable header");
        check(new Time().quota.record("Wed, 21 Oct 2015 07:28:12 GMT").remainingSeconds == 12, "HTTP date");
        check(new Time().quota.record("Wed, 21 Oct 2015 07:27:59 GMT").remainingSeconds == 0, "past HTTP date");
        check(new Time().quota.record("99999999999999999999999").remainingSeconds > 60, "delay overflow does not shorten wait");
    }

    private static ProvisionalUnitSnapshot bulk(long at) throws IOException {
        char[] account = new char[64];
        Arrays.fill(account, 'a');
        R73BulkData.Record unit = new R73BulkData.Record("UNITS", "101", Collections.singletonMap("unit_id", "1001"));
        return ProvisionalUnitSnapshot.createBulk(at, 1, "bulk-" + new String(account), Collections.singletonList(unit));
    }

    private static void bulkPublication() throws IOException {
        Sheet sheet = new Sheet();
        SheetsWriter writer = new SheetsWriter(sheet);
        sheet.limitAppend = true;
        check(limited(() -> writer.publishBulk(bulk(101))).remainingSeconds == 45, "429 reaches the caller");
        check(sheet.appends == 1 && sheet.reads == 2 && sheet.cells.size() == 1, "429 append skips reconciliation reads");
        sheet.time.elapsed += 45_000;
        sheet.limitAppend = false;
        sheet.limitReadback = true;
        limited(() -> writer.publishBulk(bulk(102)));
        check(sheet.appends == 2 && sheet.reads == 4 && sheet.cells.size() > 1, "committed append pauses if readback is limited");

        sheet.time.elapsed += 45_000;
        sheet.limitReadback = false;
        check(writer.publishBulk(bulk(103)) == SheetsWriter.Outcome.ALREADY_PRESENT && sheet.appends == 2,
            "manual retry verifies existing identical fields without a duplicate append");

        Sheet uncertain = new Sheet();
        uncertain.loseAppendReply = true;
        check(new SheetsWriter(uncertain).publishBulk(bulk(104)) == SheetsWriter.Outcome.WRITTEN &&
            uncertain.reads == 3 && uncertain.appends == 1, "a non-rate-limit lost reply still receives one readback");
    }

    private static void groupedPublication() throws IOException {
        Sheet sheet = new Sheet();
        sheet.limitAppend = true;
        ProvisionalCategorySnapshot category = ProvisionalCategorySnapshot.create("ACCOUNT", 100,
            Collections.singletonList(Collections.singletonMap("energy", "10")));
        Map<String,String> outcome = new SheetsWriter(sheet).publishProvisionalGrouped(Collections.singletonList(category));
        check(outcome.containsValue("RATE_LIMITED") && sheet.appends == 1 && sheet.reads == 1,
            "group publication stops without readback after a 429");
    }

    public static void main(String[] args) throws IOException {
        window();
        bulkPublication();
        groupedPublication();
        System.out.println(checks + " Sheets Retry-After and no-retry checks passed");
    }
}

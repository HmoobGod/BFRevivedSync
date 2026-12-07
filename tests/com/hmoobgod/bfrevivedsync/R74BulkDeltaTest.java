package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class R74BulkDeltaTest {
    private static final String A = scope('a'), B = scope('b');
    private static int checks;

    private static String scope(char hex) {
        char[] chars = new char[64];
        Arrays.fill(chars,hex);
        return "bulk-" + new String(chars);
    }

    private static final class Sheet implements SheetsWriter.Transport {
        final List<List<String>> rows = new ArrayList<>(Collections.singletonList(SheetsSnapshot.HEADER));
        int appends;
        boolean loseReceipt;
        boolean nativeReadback;
        int scans;

        @Override public List<List<String>> readOwnedTab() { return new ArrayList<>(rows); }

        @Override public List<List<String>> readForSnapshots(Set<String> ids) {
            scans++;
            List<List<String>> result = new ArrayList<>(Collections.singletonList(SheetsSnapshot.HEADER));
            for (List<String> row : rows) if (ids.contains(row.get(0))) result.add(row);
            return result;
        }

        @Override public boolean appendRawAndVerifyRange(List<List<String>> added) throws IOException {
            appendRaw(added);
            return nativeReadback && rows.subList(rows.size()-added.size(),rows.size()).equals(added);
        }

        @Override public void appendRaw(List<List<String>> added) throws IOException {
            appends++;
            rows.addAll(added);
            if (loseReceipt) throw new IOException("lost append reply");
        }
    }

    private static R73BulkData.Record record(String category, String id, String... keysAndValues) throws IOException {
        Map<String,String> fields = new TreeMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) fields.put(keysAndValues[i],keysAndValues[i+1]);
        return new R73BulkData.Record(category,id,fields);
    }
    private static ProvisionalUnitSnapshot snapshot(long at,String scope,String level,boolean withSphere,String stock) throws IOException {
        R73BulkData.Record unit = withSphere
            ? record("UNITS","100","unit_id","5","level",level,"sphere_by_slot","empty,12")
            : record("UNITS","100","unit_id","5","level",level);
        return ProvisionalUnitSnapshot.createBulk(at,1,scope,Arrays.asList(
            unit,record("SPHERES","12","type","6","stock",stock),record("ACCOUNT","current","unit_box_used","1","gems","0")));
    }

    private static void check(boolean condition,String label) {
        checks++;
        if (!condition) throw new AssertionError(label);
    }

    public static void main(String[] unused)throws IOException {
        Sheet sheet = new Sheet();
        SheetsWriter writer = new SheetsWriter(sheet);
        check(writer.publishBulk(snapshot(101,A,"120",true,"1")) == SheetsWriter.Outcome.WRITTEN,"initial snapshot");
        int originalRows = sheet.rows.size();
        check(writer.publishBulk(snapshot(102,A,"120",false,"1")) == SheetsWriter.Outcome.ALREADY_PRESENT,"missing field never clears");
        check(sheet.rows.size() == originalRows && sheet.appends == 1,"no append for unchanged or missing fields");
        sheet.loseReceipt = true;
        ProvisionalUnitSnapshot next = snapshot(103,A,"150",false,"0");
        check(writer.publishBulk(next) == SheetsWriter.Outcome.WRITTEN,"uncertain append checked by readback");
        check(sheet.rows.stream().anyMatch(r -> r.get(7).equals("stock") && r.get(8).equals("0")),"explicit zero preserved");
        check(sheet.rows.subList(originalRows,sheet.rows.size()).stream()
            .filter(r -> r.get(11).equals("PROVISIONAL_FIELD")).count() == 2,"only changed fields written");
        check(writer.publishBulk(next) == SheetsWriter.Outcome.ALREADY_PRESENT && sheet.appends == 2,"same snapshot retry");
        sheet.loseReceipt = false;
        check(writer.publishBulk(snapshot(104,B,"150",false,"0")) == SheetsWriter.Outcome.WRITTEN,"account scope isolation");
        try {
            writer.publishBulk(snapshot(102,A,"130",true,"1"));
            throw new AssertionError("old history accepted");
        } catch (IOException expected) { check(sheet.appends == 3,"stale observation rejected before append"); }
        check(writer.publishBulk(snapshot(105,"UNVERIFIED","150",false,"0")) == SheetsWriter.Outcome.WRITTEN,"unscoped append remains available");
        try {
            record("ACCOUNT","current","friend_id","543");
            throw new AssertionError("private field accepted");
        } catch (IOException expected) { check(true,"native account field allowlist"); }
        check("A19116:L19315".equals(SheetsWriter.readbackCells("'BF Sync Observations v1'!A19116:L19315",200)),"valid managed append range");
        check(SheetsWriter.readbackCells("'Owned roster'!A19116:L19315",200)==null,"reject a different sheet");
        check(SheetsWriter.readbackCells("'BF Sync Observations v1'!A1:L200",200)==null,"reject header overwrite");
        check(SheetsWriter.readbackCells("'BF Sync Observations v1'!A19116:L19315",199)==null,"reject receipt count mismatch");
        sheet.nativeReadback = true;
        int scans = sheet.scans;
        check(writer.publishBulk(snapshot(106,A,"150",false,"2")) == SheetsWriter.Outcome.WRITTEN,"narrow readback accepted");
        check(sheet.scans == scans+1,"changed append avoids a full-grid readback");
        System.out.println(checks + " incremental bulk and readback checks passed");
    }
}

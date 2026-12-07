package com.hmoobgod.bfrevivedsync;

import android.content.Context;
import android.os.Debug;
import android.os.SystemClock;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.hmoobgod.bfrevivedsync.AiStagePlan.NAMES;
import static com.hmoobgod.bfrevivedsync.AiStagedPublisher.publish;
import static org.junit.Assert.*;

/** Android parity receipts and fault replay, entirely in synthetic storage. */
final class AndroidStageProtocol {
    private static final String LONG_ID = "12345678901234567890123456789012";
    private static final long REVISION = 221;

    static void run(Context context) throws Exception {
        File evidence = context.getExternalFilesDir("android-test");
        assertNotNull(evidence);
        replayBoundaries(plan(fixture(3), "new", hex('a'), REVISION, true), context, evidence);
        byte[] exported = readFile(new File(evidence, "ai-export-fixture.json"));
        Map<String, List<List<String>>> tables = decode(exported);
        long revision = Long.parseLong(tables.get("Metadata").stream()
            .filter(row -> row.get(0).equals("final_revision")).findFirst().get().get(1));
        AiStagePlan exportedPlan = plan(tables, "android-fixture", AiStageJson.digest(exported), revision, false);
        successfulRestart(exportedPlan);
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(new File(evidence, "ai-java-plan.zip")))) {
            evidence(out, "picker", exportedPlan);
            Map<String, List<List<String>>> large = largeFixture();
            long start = SystemClock.elapsedRealtime();
            AiStagePlan benchmark = plan(large, "new", hex('a'), REVISION, true);
            long elapsed = SystemClock.elapsedRealtime() - start;
            assertTrue(benchmark.chunks.size() > 100);
            int max = 0;
            long total = 0;
            for (AiStagePlan.Chunk chunk : benchmark.chunks) {
                int length = chunk.rawBytes().length;
                assertTrue(length <= AiStagePlan.MAX_BYTES);
                assertTrue(chunk.rows.size() <= AiStagePlan.MAX_ROWS);
                assertTrue(chunk.rows.size() * chunk.width() <= AiStagePlan.MAX_CELLS);
                max = Math.max(max, length);
                total += length;
            }
            Debug.MemoryInfo memory = new Debug.MemoryInfo();
            Debug.getMemoryInfo(memory);
            Log.i("BF-Sync-Benchmark", "staged-java-plan-5000-copies wall_ms=" + elapsed
                + " app_pss_kib=" + memory.getTotalPss() + " chunks=" + benchmark.chunks.size()
                + " max_raw_bytes=" + max + " total_raw_bytes=" + total);
            evidence(out, "rotation", benchmark);
        }
    }

    private static void evidence(ZipOutputStream out, String name, AiStagePlan plan) throws IOException {
        entry(out, name + "/fingerprint.txt", plan.fingerprint.getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < plan.chunks.size(); i++) {
            entry(out, name + "/" + i + ".raw.json", plan.chunks.get(i).rawBytes());
        }
        entry(out, name + "/pointer.raw.json", plan.pointer.rawBytes());
    }

    private static void entry(ZipOutputStream out, String name, byte[] data) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(data);
        out.closeEntry();
    }

    private static void replayBoundaries(AiStagePlan plan, Context context, File evidence) throws Exception {
        Memory normal = new Memory(plan);
        MemoryJournal journal = new MemoryJournal();
        publish(plan, normal, journal);
        int backendCalls = normal.calls;
        int journalCalls = journal.calls;
        assertCompleted(plan, normal, journal);
        for (int boundary = 1; boundary <= backendCalls; boundary++) {
            Memory backend = new Memory(plan);
            MemoryJournal progress = new MemoryJournal();
            backend.failAt = boundary;
            assertThrows(Interrupted.class, () -> publish(plan, backend, progress));
            backend.failAt = 0;
            replay(plan, backend, progress);
        }
        for (int boundary = 1; boundary <= journalCalls; boundary++) {
            for (boolean after : new boolean[]{false, true}) {
                Memory backend = new Memory(plan);
                MemoryJournal progress = new MemoryJournal();
                progress.failAt = boundary;
                progress.failAfterSave = after;
                assertThrows(Interrupted.class, () -> publish(plan, backend, progress));
                progress.failAt = 0;
                replay(plan, backend, progress);
            }
        }
        Log.i("BF-Sync-Benchmark", "staged-java-replay backend_boundaries=" + backendCalls
            + " journal_boundaries=" + journalCalls * 2);
        verifyFaults(plan);
        verifyPlannerRefusals(plan);
        verifyFileJournal(plan, context, evidence);
    }

    private static void replay(AiStagePlan plan, Memory backend, MemoryJournal journal) throws Exception {
        try {
            publish(plan, backend, journal);
            assertCompleted(plan, backend, journal);
        } catch (IOException expected) {
            assertTrue("Only an unresolved write intent can block", journal.progress.pending);
            assertEquals(journal.progress.revision, backend.revision);
        }
        assertUniqueAndPointerLast(plan, backend);
    }

    private static void successfulRestart(AiStagePlan plan) throws Exception {
        Memory backend = new Memory(plan);
        MemoryJournal journal = new MemoryJournal();
        AiStagedPublisher.Receipt result = publish(plan, backend, journal);
        assertEquals("OFFLINE_SYNTHETIC_VERIFIED", result.status);
        assertEquals(plan.generation, result.generation);
        assertEquals(plan.revision + plan.chunks.size() + 1, result.revision);
        assertCompleted(plan, backend, journal);
    }

    private static void assertCompleted(AiStagePlan plan, Memory backend, AiStagedPublisher.Journal journal)
            throws IOException {
        assertEquals(plan.chunks.size() + 1, backend.writes.size());
        assertEquals(plan.pointer.rows, backend.values.get(plan.pointer));
        int writes = backend.writes.size();
        assertEquals(backend.revision, publish(plan, backend, journal).revision);
        assertEquals("Verified replay performs zero writes", writes, backend.writes.size());
        assertUniqueAndPointerLast(plan, backend);
    }

    private static void assertUniqueAndPointerLast(AiStagePlan plan, Memory backend) {
        assertEquals(backend.writes.size(), new HashSet<>(backend.writes).size());
        if (backend.writes.contains(plan.pointer)) {
            assertEquals(plan.chunks.size() + 1, backend.writes.size());
            assertSame(plan.pointer, backend.writes.get(backend.writes.size() - 1));
        }
        for (AiStagePlan.Chunk chunk : backend.writes) {
            assertTrue(chunk == plan.pointer || (chunk.sheet >= 100 && chunk.sheet <= 107));
        }
    }

    private static void verifyFaults(AiStagePlan plan) throws Exception {
        for (String kind : Arrays.asList("write quota", "read quota", "delay", "overshoot", "source",
                "revision", "grid", "dirty", "nonliteral", "note", "pointer", "corrupt", "tamper")) {
            Memory backend = new Memory(plan);
            MemoryJournal journal = new MemoryJournal();
            backend.fault = kind;
            IOException failed = assertThrows(kind, IOException.class, () -> publish(plan, backend, journal));
            switch (kind) {
                case "write quota":
                    assertEquals(1_000, ((AiStagedPublisher.QuotaRejected) failed).retryAfterMillis);
                    assertFalse(journal.progress.pending);
                    assertEquals(0, backend.writes.size());
                    backend.fault = "";
                    publish(plan, backend, journal);
                    assertCompleted(plan, backend, journal);
                    break;
                case "read quota":
                    assertTrue(failed instanceof AiStagedPublisher.QuotaRejected);
                    assertNull(journal.progress);
                    assertTrue(backend.writes.isEmpty());
                    break;
                case "delay":
                    assertTrue(failed.getMessage().contains("not settled"));
                    assertTrue(journal.progress.pending);
                    assertEquals(1, backend.writes.size());
                    backend.fault = "";
                    backend.delay = 0;
                    publish(plan, backend, journal);
                    assertCompleted(plan, backend, journal);
                    break;
                case "overshoot":
                    assertTrue(failed.getMessage().contains("unexpected revision"));
                    assertTrue(journal.progress.pending);
                    assertEquals(1, backend.writes.size());
                    break;
                case "corrupt":
                    assertTrue(failed.getMessage().contains("literal readback mismatch"));
                    assertTrue(journal.progress.pending);
                    backend.fault = "";
                    assertThrows(IOException.class, () -> publish(plan, backend, journal));
                    assertEquals(1, backend.writes.size());
                    break;
                case "tamper":
                    assertTrue(failed.getMessage().contains("staged generation mismatch"));
                    assertEquals(plan.chunks.size(), backend.writes.size());
                    assertEquals(plan.oldPointer, backend.values.get(plan.pointer).get(0).get(0));
                    break;
                default: assertTrue(kind, backend.writes.isEmpty());
            }
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void verifyPlannerRefusals(AiStagePlan oldPlan) {
        for (String kind : Arrays.asList("quota", "overlap", "active", "preappend", "bad id", "mismatch",
                "typed value", "giant row", "surrogate", "owner", "trailing JSON")) {
            Map<String, List<List<String>>> tables = fixture(3);
            Map<String, Integer> target = targets();
            List<AiStagePlan.Grid> grids = grids(tables, "new", true);
            String old = oldPlan.oldPointer;
            String generation = "new";
            switch (kind) {
                case "quota": grids.add(new AiStagePlan.Grid(2, 10_000_000, 1, "manual")); break;
                case "overlap": target.put("Equipment", target.get("Squads")); break;
                case "active": generation = "old"; break;
                case "preappend": tables.get("Metadata").get(1).set(1, "PRE_APPEND_ONLY"); break;
                case "bad id": tables.get("Unit builds").get(1).set(0, "0"); break;
                case "mismatch": tables.get("Unit builds").get(1).set(0, "999"); break;
                case "typed value": ((List) tables.get("Equipment")).set(1, Arrays.asList("1", 123)); break;
                case "surrogate": tables.get("Equipment").get(1).set(1, String.valueOf((char) 0xd800)); break;
                case "owner": grids.set(1, new AiStagePlan.Grid(target.get("Current roster"), 4, 2, "manual")); break;
                case "trailing JSON": old += "{}"; break;
                case "giant row":
                    tables.put("Equipment", Arrays.asList(header(128), Collections.nCopies(128, repeat("x", 20_000))));
                    grids = grids(tables, "new", true);
                    break;
                default: throw new AssertionError(kind);
            }
            String pointer = old, name = generation;
            List<AiStagePlan.Grid> allocation = grids;
            assertThrows(kind, IOException.class,
                () -> AiStagePlan.create(tables, allocation, target, 99, pointer, name, hex('a'), REVISION));
        }
    }

    private static void verifyFileJournal(AiStagePlan plan, Context context, File evidence) throws IOException {
        AiStageFileJournal journal = AiStageFileJournal.privateJournal(context);
        assertNull(journal.load());
        Memory backend = new Memory(plan);
        backend.fault = "lost acknowledgment";
        assertThrows(Interrupted.class, () -> publish(plan, backend, journal));
        AiStageFileJournal reopened = AiStageFileJournal.privateJournal(context);
        assertTrue(reopened.load().pending);
        File privateFile = new File(context.getNoBackupFilesDir(), "ai-stage-synthetic-v1.json");
        try {
            assertFalse(new String(readFile(privateFile), StandardCharsets.UTF_8).contains(LONG_ID));
            backend.fault = "";
            publish(plan, backend, reopened);
            assertCompleted(plan, backend, reopened);
            byte[] receipt = readFile(privateFile);
            try (FileOutputStream saved = new FileOutputStream(new File(evidence, "ai-stage-file-journal.json"))) {
                saved.write(receipt);
            }
            JSONObject tampered = new JSONObject(new String(receipt, StandardCharsets.UTF_8));
            tampered.getJSONObject("state").put("next", 0);
            try (FileOutputStream output = new FileOutputStream(privateFile)) {
                output.write(tampered.toString().getBytes(StandardCharsets.UTF_8));
            }
            assertTrue(assertThrows(IOException.class, () -> reopened.load()).getMessage().contains("checksum"));
        } catch (org.json.JSONException e) {
            throw new IOException(e);
        } finally {
            assertTrue(privateFile.delete());
        }
    }

    private static AiStagePlan plan(Map<String, List<List<String>>> tables, String generation,
            String source, long revision, boolean rotate) throws IOException {
        String old = "";
        if (rotate) {
            Map<String, Object> pointer = new HashMap<>();
            pointer.put("schema", "bf-ai-stage-v1");
            pointer.put("generation", "old");
            List<Map<String, Object>> manifest = new ArrayList<>();
            for (int i = 0; i < NAMES.size(); i++) {
                Map<String, Object> item = new HashMap<>();
                item.put("name", NAMES.get(i));
                item.put("sheetId", 200 + i);
                item.put("rows", 10);
                item.put("cols", 5);
                item.put("sha256", hex('e'));
                manifest.add(item);
            }
            pointer.put("tables", manifest);
            old = new String(AiStageJson.encode(pointer), StandardCharsets.UTF_8);
        }
        return AiStagePlan.create(tables, grids(tables, generation, rotate), targets(), 99, old,
            generation, source, revision);
    }

    private static Map<String, Integer> targets() {
        Map<String, Integer> targets = new HashMap<>();
        for (int i = 0; i < NAMES.size(); i++) targets.put(NAMES.get(i), 100 + i);
        return targets;
    }

    private static List<AiStagePlan.Grid> grids(Map<String, List<List<String>>> tables, String generation,
            boolean rotate) {
        List<AiStagePlan.Grid> grids = new ArrayList<>();
        grids.add(new AiStagePlan.Grid(99, 1, 1, "pointer"));
        for (int i = 0; i < NAMES.size(); i++) {
            List<List<String>> table = tables.get(NAMES.get(i));
            grids.add(new AiStagePlan.Grid(100 + i, table.size(), table.get(0).size(), "stage:" + generation));
            if (rotate) grids.add(new AiStagePlan.Grid(200 + i, 10, 5, "stage:old"));
        }
        grids.add(new AiStagePlan.Grid(1, 100, rotate ? 100 : 30, "manual"));
        return grids;
    }

    private static Map<String, List<List<String>>> fixture(int copies) {
        Map<String, List<List<String>>> result = new HashMap<>();
        for (String name : NAMES) {
            if (name.equals("Metadata")) continue;
            List<List<String>> rows = new ArrayList<>();
            rows.add(Arrays.asList("copy_id", "value"));
            for (int i = 1; i <= copies; i++) {
                String value = name.equals("Equipment") && i == 1
                    ? "=literal 🙂 / \\ \" \b\t\n\f\r" + (char) 1 + (char) 0x2028
                    : "=literal 🙂";
                rows.add(Arrays.asList(i == copies ? LONG_ID : Integer.toString(i), value));
            }
            result.put(name, rows);
        }
        result.put("Metadata", Arrays.asList(Arrays.asList("key", "value"),
            Arrays.asList("comparison_status", "OFFLINE_FINAL_COMPARISON_MATCH"),
            Arrays.asList("ledger_revision", "221"), Arrays.asList("final_revision", "221"),
            Arrays.asList("membership_count", Integer.toString(copies)), Arrays.asList("membership_sha256", hex('b')),
            Arrays.asList("roster_sha256", hex('c'))));
        return result;
    }

    private static Map<String, List<List<String>>> largeFixture() {
        Map<String, List<List<String>>> result = fixture(5_000);
        List<List<String>> wide = new ArrayList<>();
        List<String> columns = header(68);
        columns.set(0, "copy_id");
        wide.add(columns);
        List<List<String>> details = new ArrayList<>();
        details.add(Arrays.asList("copy_id", "field", "value", "state", "recorded_at", "source"));
        String value = repeat("🙂\\\"", 3);
        for (List<String> current : result.get("Current roster").subList(1, 5_001)) {
            String id = current.get(0);
            List<String> build = new ArrayList<>(Collections.nCopies(68, value));
            build.set(0, id);
            wide.add(build);
            for (int field = 0; field < 28; field++) {
                details.add(Arrays.asList(id, Integer.toString(field), "", "UNKNOWN", "", ""));
            }
        }
        result.put("Unit builds", wide);
        result.put("Unit details", details);
        return result;
    }

    private static List<String> header(int width) {
        List<String> columns = new ArrayList<>();
        for (int column = 0; column < width; column++) columns.add("c" + column);
        return columns;
    }

    private static String repeat(String value, int count) {
        return String.join("", Collections.nCopies(count, value));
    }

    private static String hex(char c) { return repeat(Character.toString(c), 64); }

    private static byte[] readFile(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] block = new byte[8192];
            for (int n; (n = in.read(block)) != -1;) out.write(block, 0, n);
            return out.toByteArray();
        }
    }

    private static Map<String, List<List<String>>> decode(byte[] data) throws Exception {
        JSONObject document = new JSONObject(new String(data, StandardCharsets.UTF_8));
        Map<String, List<List<String>>> tables = new HashMap<>();
        for (Iterator<String> keys = document.keys(); keys.hasNext();) {
            String name = keys.next();
            JSONArray values = document.getJSONArray(name);
            List<List<String>> rows = new ArrayList<>();
            for (int i = 0; i < values.length(); i++) {
                JSONArray row = values.getJSONArray(i);
                List<String> cells = new ArrayList<>();
                for (int j = 0; j < row.length(); j++) {
                    Object literal = row.get(j);
                    assertTrue(literal instanceof String);
                    cells.add((String) literal);
                }
                rows.add(cells);
            }
            tables.put(name, rows);
        }
        return tables;
    }

    private static final class Interrupted extends IOException {}

    private static final class MemoryJournal implements AiStagedPublisher.Journal {
        AiStagedPublisher.Progress progress;
        int calls, failAt;
        boolean failAfterSave;

        @Override public AiStagedPublisher.Progress load() { return progress; }

        @Override public void save(AiStagedPublisher.Progress next) throws IOException {
            boolean fail = ++calls == failAt;
            if (fail && !failAfterSave) throw new Interrupted();
            progress = next;
            if (fail) throw new Interrupted();
        }
    }

    private static final class Memory implements AiStagedPublisher.Backend {
        final AiStagePlan plan;
        final Map<AiStagePlan.Chunk, List<List<String>>> values = new HashMap<>();
        final List<AiStagePlan.Chunk> writes = new ArrayList<>();
        long revision;
        int calls, failAt, delay;
        String fault = "";

        Memory(AiStagePlan plan) {
            this.plan = plan;
            revision = plan.revision;
            values.put(plan.pointer, Collections.singletonList(Collections.singletonList(plan.oldPointer)));
        }

        private void tick() throws IOException {
            if (++calls == failAt) throw new Interrupted();
        }

        @Override public AiStagedPublisher.Inspection inspect() throws IOException {
            tick();
            List<AiStagePlan.Grid> grids = new ArrayList<>(plan.grids);
            if (fault.equals("grid")) grids.add(new AiStagePlan.Grid(2, 1, 1, "manual"));
            long visible = delay > 0 ? revision - 1 : revision;
            if (delay > 0) delay--;
            return new AiStagedPublisher.Inspection(visible + (fault.equals("revision") ? 1 : 0),
                fault.equals("source") ? hex('d') : plan.source, grids);
        }

        @Override public List<? extends List<?>> read(AiStagePlan.Chunk chunk) throws IOException {
            tick();
            if (fault.equals("read quota")) throw new AiStagedPublisher.QuotaRejected(1_000);
            if (chunk == plan.chunks.get(0)) {
                if (fault.equals("dirty")) return altered(chunk, "manual");
                if (fault.equals("nonliteral")) {
                    return Collections.nCopies(chunk.rows.size(), Collections.nCopies(chunk.width(), 123));
                }
                if (fault.equals("note")) throw new IOException("Provider rejected nonliteral notes");
            }
            if (chunk == plan.pointer && fault.equals("pointer")) return altered(chunk, "external");
            return values.containsKey(chunk) ? values.get(chunk)
                : Collections.nCopies(chunk.rows.size(), Collections.nCopies(chunk.width(), ""));
        }

        @Override public void write(AiStagePlan.Chunk chunk) throws IOException {
            tick();
            if (fault.equals("write quota")) throw new AiStagedPublisher.QuotaRejected(1_000);
            writes.add(chunk);
            revision++;
            values.put(chunk, fault.equals("corrupt") ? altered(chunk, "changed") : chunk.rows);
            if (fault.equals("delay")) delay = 5;
            if (fault.equals("overshoot")) revision++;
            if (fault.equals("tamper") && writes.size() == plan.chunks.size()) {
                AiStagePlan.Chunk first = plan.chunks.get(0);
                values.put(first, altered(first, "changed"));
            }
            if (fault.equals("lost acknowledgment")) throw new Interrupted();
            tick();
        }

        private static List<List<String>> altered(AiStagePlan.Chunk chunk, String value) {
            List<List<String>> copy = new ArrayList<>(chunk.rows);
            List<String> row = new ArrayList<>(copy.get(0));
            row.set(0, value);
            copy.set(0, row);
            return copy;
        }
    }
}

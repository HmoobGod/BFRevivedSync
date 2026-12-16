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
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.hmoobgod.bfrevivedsync.AiStagePlan.NAMES;
import static com.hmoobgod.bfrevivedsync.AiStagedPublisher.publish;
import static org.junit.Assert.*;

/** Android parity receipts and fault replay, entirely in synthetic storage. */
final class AndroidStageProtocol {
    private static final String LONG_ID = "12345678901234567890123456789012";
    private static final long REVISION = 221;

    static void runObservedScale(Context context) throws Exception {
        long[] clock = {0};
        R79BulkUpload.Pacer pace = new R79BulkUpload.Pacer(() -> clock[0], delay -> clock[0] += delay);
        pace.await(R79BulkUpload.Pacer.Lane.SHEETS_READ);
        pace.await(R79BulkUpload.Pacer.Lane.SHEETS_WRITE);
        pace.await(R79BulkUpload.Pacer.Lane.DRIVE_REVISION);
        assertEquals(0L, clock[0]);
        pace.await(R79BulkUpload.Pacer.Lane.DRIVE_REVISION);
        assertEquals(250L, clock[0]);
        pace.await(R79BulkUpload.Pacer.Lane.SHEETS_READ);
        pace.await(R79BulkUpload.Pacer.Lane.SHEETS_WRITE);
        assertEquals(1100L, clock[0]);

        int copies = 4079;
        Map<String, List<List<String>>> tables = fixture(copies);
        int[][] shapes = {{4080,10},{4098,8},{20,2},{68,15},{331,5},{401,11},{4080,68},{114213,6}};
        for (int i = 0; i < NAMES.size(); i++) {
            String name = NAMES.get(i);
            int length = shapes[i][0], width = shapes[i][1];
            if (name.equals("Metadata")) {
                setStageRevision(tables, 18);
                List<List<String>> meta = new ArrayList<>(tables.get(name));
                while (meta.size() < length) meta.add(Arrays.asList("synthetic_" + meta.size(), "value"));
                tables.put(name, meta);
                continue;
            }
            boolean membership = name.equals("Current roster") || name.equals("Unit builds");
            List<List<String>> rows = new ArrayList<>(length);
            List<String> header = header(width);
            if (membership) header.set(0, "copy_id");
            rows.add(header);
            List<String> literal = new ArrayList<>(Collections.nCopies(width, ""));
            literal.set(0, "=synthetic literal");
            literal.set(width - 1, "synthetic");
            for (int row = 1; row < length; row++) {
                if (membership) {
                    List<String> member = new ArrayList<>(literal);
                    member.set(0, Integer.toString(row));
                    rows.add(member);
                } else rows.add(literal);
            }
            tables.put(name, rows);
        }
        List<AiStagePlan.Grid> layout = new ArrayList<>(Arrays.asList(
            new AiStagePlan.Grid(1, 2000, 12, "manual"),
            new AiStagePlan.Grid(19, 2, 2, "manual"),
            new AiStagePlan.Grid(901, 1, 1, "pointer")));
        Map<String, Integer> targets = new HashMap<>();
        for (String name : NAMES) stageTarget(tables, layout, targets, name, 20_000 + targets.size(), "live-scale");
        AiStagePlan plan = AiStagePlan.foreground(tables, layout, targets, 901, "", "live-scale", hex('a'), 18, 19);
        assertEquals(122, plan.chunks.size());
        SpreadsheetFixture sheets = new SpreadsheetFixture(true, true);
        AiStageSheetsBackend backend = sheets.observedStage(plan);
        File receipt = new File(context.getNoBackupFilesDir(), "ai-observed-scale-test.json");
        AiStageFileJournal journal = new AiStageFileJournal(receipt);
        journal.clear();
        // The v88 journal recorded only one pending chunk. Its response had not been reconciled.
        journal.save(new AiStagedPublisher.Progress(plan.fingerprint, 0, 18, true));
        assertEquals(1, new AiStageFileJournal(receipt).load().pendingCount);
        sheets.foregroundFault("lost write");
        long start = SystemClock.elapsedRealtime();
        assertThrows(java.net.SocketTimeoutException.class, () -> AiStagedPublisher.publishObserved(plan, backend, journal));
        assertEquals(1, sheets.aiMetadataRaces());
        assertEquals(19L, sheets.observedRevision());
        assertTrue("Recover the committed range without scanning unwritten ranges", sheets.aiLiteralReadsAtNextBatch() <= 4);
        AiStagedPublisher.Progress pending = new AiStageFileJournal(receipt).load();
        assertEquals(1, pending.next);
        assertTrue(pending.pendingCount > 1);
        assertEquals(1 + pending.pendingCount, sheets.aiValueWrites());
        assertEquals("", sheets.foregroundPointer());

        sheets.foregroundFault("quota");
        assertThrows(AiStagedPublisher.QuotaRejected.class, () -> AiStagedPublisher.publishObserved(plan, backend,
            new AiStageFileJournal(receipt)));
        assertFalse(journal.load().pending);
        assertEquals(1 + pending.pendingCount, sheets.aiValueWrites());
        int beforeStop = sheets.writes();
        sheets.foregroundFault("background stopped");
        assertThrows(IOException.class, () -> AiStagedPublisher.publishObserved(plan, backend, journal));
        assertEquals(beforeStop, sheets.writes());
        assertFalse(journal.load().pending);
        assertEquals("", sheets.foregroundPointer());
        sheets.foregroundFault("coalesced write");
        sheets.scheduleLargePublicationRaces();
        AiStagedPublisher.Receipt result = AiStagedPublisher.publishObserved(plan, backend, new AiStageFileJournal(receipt));
        assertEquals(3,sheets.publicationRaceCount());
        assertEquals(24L, result.revision);
        assertEquals(122, sheets.aiValueWrites());
        assertEquals(122, sheets.aiWritesAtFirstPointer());
        assertEquals(1, sheets.aiPointerWrites());
        assertEquals(targets.values().size(), sheets.aiGridIds().size());
        assertEquals(copies + 1, sheets.verifiedAiTables().get("Current roster").size());
        assertEquals(plan.pointer.rows.get(0).get(0), sheets.foregroundPointer());
        int writes = sheets.writes(), reads = sheets.aiLiteralReads();
        assertTrue("Use bounded multi-range reads including repeated exact pointer proof", reads < 220);
        assertTrue("Use bounded multi-range writes", writes < 42);
        Log.i("BF-Sync-Benchmark", "observed-publication-4079 copies=" + copies + " data_chunks=" + plan.chunks.size()
            + " reads_before_first_new_post=" + sheets.aiLiteralReadsAtNextBatch()
            + " literal_gets=" + reads + " new_posts=" + writes + " wall_ms=" + (SystemClock.elapsedRealtime() - start));
        int beforeCompletedReplay = sheets.aiLiteralReads();
        AiStagedPublisher.publishObserved(plan, backend, new AiStageFileJournal(receipt));
        int completedReplayReads = sheets.aiLiteralReads() - beforeCompletedReplay;
        assertTrue("Completed replay uses bounded read-only groups", completedReplayReads <= 22);
        assertEquals("Completed replay writes nothing", writes, sheets.writes());
        sheets.foregroundFault("wide literal response timeout");
        AiStagedPublisher.publishObserved(plan, backend, new AiStageFileJournal(receipt));
        assertEquals("Completed replay splits oversized reads without writes", writes, sheets.writes());
        AiStagePlan same = AiStagePlan.foreground(tables, layout, Collections.emptyMap(), 901,
            sheets.foregroundPointer(), "live-scale-verify", hex('a'), 18, 24);
        int beforeUnchanged = sheets.aiLiteralReads();
        long unchangedStart = SystemClock.elapsedRealtime();
        assertEquals(24L, AiStagedPublisher.verifyUnchangedObserved(same, backend));
        int unchangedReads = sheets.aiLiteralReads() - beforeUnchanged;
        assertTrue("Large unchanged generation uses larger read-only groups", unchangedReads <= 22);
        Log.i("BF-Sync-Benchmark", "observed-unchanged-4079 copies=" + copies + " literal_gets=" + unchangedReads
            + " wall_ms=" + (SystemClock.elapsedRealtime() - unchangedStart));
        sheets.foregroundFault("wide literal response timeout");
        assertEquals(24L, AiStagedPublisher.verifyUnchangedObserved(same, backend));
        assertEquals(writes, sheets.writes());
        journal.clear();
    }

    static void runPendingRecovery(Context context) throws Exception {
        Map<String, List<List<String>>> tables = fixture(3);
        setStageRevision(tables, 18);
        List<AiStagePlan.Grid> layout = new ArrayList<>(Arrays.asList(
            new AiStagePlan.Grid(1, 2000, 12, "manual"),
            new AiStagePlan.Grid(19, 2, 2, "manual"),
            new AiStagePlan.Grid(901, 1, 1, "pointer")));
        Map<String, Integer> targets = new HashMap<>();
        for (String name : NAMES) stageTarget(tables, layout, targets, name, 20_000 + targets.size(), "pending-repair");
        AiStagePlan plan = AiStagePlan.foreground(tables, layout, targets, 901, "", "pending-repair", hex('a'), 18, 19);
        File file = new File(context.getNoBackupFilesDir(), "ai-pending-recovery-test.json");
        AiStageFileJournal journal = new AiStageFileJournal(file);
        journal.clear();
        SpreadsheetFixture sheets = new SpreadsheetFixture(true, true);
        AiStageSheetsBackend backend = sheets.observedStage(plan);
        journal.save(new AiStagedPublisher.Progress(plan.fingerprint, 0, 18, true));
        // Old singleton pending chunk really committed; the next batch never did.
        sheets.foregroundFault("uncommitted write");
        assertThrows(java.net.SocketTimeoutException.class, () -> AiStagedPublisher.publishObserved(plan, backend, journal));
        AiStagedPublisher.Progress saved = new AiStageFileJournal(file).load();
        assertEquals(1, saved.next);
        assertTrue(saved.pendingCount > 1);
        assertEquals(1, sheets.aiValueWrites());
        assertEquals("", sheets.foregroundPointer());
        int writes = sheets.writes();
        // A mismatching source must not disarm the pending intent.
        sheets.foregroundFault("source mismatch");
        assertThrows(IOException.class, () -> AiStagedPublisher.publishObserved(plan, backend, journal));
        assertEquals(writes, sheets.writes());
        assertEquals(saved.pendingCount, journal.load().pendingCount);
        sheets.foregroundFault("uncommitted pointer");
        assertThrows(java.net.SocketTimeoutException.class, () -> AiStagedPublisher.publishObserved(plan, backend, new AiStageFileJournal(file)));
        assertEquals(plan.chunks.size(), sheets.aiValueWrites());
        assertEquals(plan.chunks.size(), journal.load().next);
        assertEquals(1, journal.load().pendingCount);
        assertEquals("", sheets.foregroundPointer());
        assertEquals(0, sheets.aiPointerWrites());
        // An unrelated pointer is never replaced, even when all tables match.
        sheets.alterObservedCell(plan.pointer, "unrelated pointer");
        writes = sheets.writes();
        assertThrows(IOException.class, () -> AiStagedPublisher.publishObserved(plan, backend, journal));
        assertEquals(writes, sheets.writes());
        assertTrue(journal.load().pending);
        sheets.alterObservedCell(plan.pointer, "");
        sheets.foregroundFault("lost write");
        assertThrows(java.net.SocketTimeoutException.class, () -> AiStagedPublisher.publishObserved(plan, backend, journal));
        assertEquals(1, sheets.aiPointerWrites());
        assertEquals(plan.chunks.size(), sheets.aiWritesAtFirstPointer());
        writes = sheets.writes();
        AiStagedPublisher.publishObserved(plan, backend, new AiStageFileJournal(file));
        assertEquals(writes, sheets.writes());
        assertEquals(plan.pointer.rows.get(0).get(0), sheets.foregroundPointer());
        assertEquals(plan.chunks.size()+1, journal.load().next);
        assertFalse(journal.load().pending);
        journal.clear();

        // Mixed outcomes and completed-prefix corruption must remain fail closed.
        for (boolean mixed : new boolean[]{true,false}) {
            SpreadsheetFixture unsafe = new SpreadsheetFixture(true,true);
            AiStageSheetsBackend target = unsafe.observedStage(plan);
            if (mixed) target.write(plan.chunks.get(1));
            else unsafe.alterObservedCell(plan.chunks.get(0), "changed completed range");
            journal.save(new AiStagedPublisher.Progress(plan.fingerprint, 1, 18, 2));
            int before = unsafe.writes();
            assertThrows(IOException.class, () -> AiStagedPublisher.publishObserved(plan,target,journal));
            assertEquals(before,unsafe.writes());
            assertEquals(1,journal.load().next);
            assertEquals(2,journal.load().pendingCount);
            assertEquals("",unsafe.foregroundPointer());
            journal.clear();
        }
        Log.i("BF-Sync-Benchmark", "R108 pending repair: untouched batch, source refusal, pointer refusal, committed pointer, mixed and completed-prefix refusal passed");
    }

    static void runSheetsWire() throws IOException {
        AiStagePlan staged = plan(fixture(3), "new", hex('a'), REVISION, true);
        GoogleSheetsTransport live = new GoogleSheetsTransport(GoogleSheetsTransport.STAGED_TEST_WORKBOOK,
            () -> { throw new AssertionError("The live connection must be rejected before authorization"); });
        assertThrows(IOException.class, () -> live.publishStagedAi(staged, new MemoryJournal()));
        assertThrows(IOException.class, () -> new SpreadsheetFixture().transport()
            .publishStagedAi(staged, new MemoryJournal()));

        SpreadsheetFixture sheets = new SpreadsheetFixture(staged);
        MemoryJournal journal = new MemoryJournal();
        sheets.stageFault("lost acknowledgement");
        assertThrows(java.net.SocketTimeoutException.class, () -> sheets.transport().publishStagedAi(staged, journal));
        assertTrue(journal.progress.pending);
        assertEquals(1, sheets.stageCommits());
        assertEquals(staged.oldPointer, sheets.stagePointer());
        int requestsBeforeResume = sheets.reads();
        AiStagedPublisher.Receipt receipt = sheets.transport().publishStagedAi(staged, journal);
        assertEquals("OFFLINE_SYNTHETIC_VERIFIED", receipt.status);
        assertEquals(staged.pointer.rows.get(0).get(0), sheets.stagePointer());
        assertEquals(staged.chunks.size() + 1, sheets.writes());
        assertEquals(sheets.stageCommits(), sheets.writes());
        int requestsBeforeReplay = sheets.reads();
        assertEquals(receipt.revision, sheets.transport().publishStagedAi(staged, journal).revision);
        assertEquals("Confirmed staged replay has no POST", staged.chunks.size() + 1, sheets.writes());
        assertTrue("Metadata is reused across reads of the same revision", sheets.stageMetadataReads() < sheets.reads());
        Log.i("BF-Sync-Benchmark", "staged-sheets-wire reads=" + sheets.reads() + " writes=" + sheets.writes()
            + " metadata_reads=" + sheets.stageMetadataReads() + " reads_on_resume=" + (requestsBeforeReplay - requestsBeforeResume)
            + " reads_on_confirmed_replay=" + (sheets.reads() - requestsBeforeReplay));

        for (String fault : Arrays.asList("ownership", "annotated", "formula")) {
            SpreadsheetFixture unsafe = new SpreadsheetFixture(staged);
            unsafe.stageFault(fault);
            assertThrows(IOException.class, () -> unsafe.transport().publishStagedAi(staged, new MemoryJournal()));
            assertEquals(fault, 0, unsafe.writes());
            assertEquals(fault, staged.oldPointer, unsafe.stagePointer());
        }
        verifyIncrementalSheets();
        SpreadsheetFixture limited = new SpreadsheetFixture(staged);
        limited.stageFault("quota");
        MemoryJournal rejected = new MemoryJournal();
        assertThrows(AiStagedPublisher.QuotaRejected.class, () -> limited.transport().publishStagedAi(staged, rejected));
        assertFalse(rejected.progress.pending);
        assertEquals(0, limited.stageCommits());
    }

    private static void verifyIncrementalSheets() throws IOException {
        AiStagePlan original = plan(fixture(3), "old", hex('a'), REVISION, false);
        long revision = original.revision + original.chunks.size() + 1;
        Map<String, List<List<String>>> tables = fixture(3);
        setStageRevision(tables, revision);
        tables.get("Equipment").get(1).set(1, "=new literal equipment");
        String oldPointer = original.pointer.rows.get(0).get(0);

        List<AiStagePlan.Grid> fullGrids = new ArrayList<>(original.grids);
        Map<String, Integer> fullTargets = new HashMap<>();
        for (String name : NAMES) stageTarget(tables, fullGrids, fullTargets, name, 500 + fullTargets.size(), "full");
        AiStagePlan full = AiStagePlan.create(tables, fullGrids, fullTargets, 99, oldPointer, "full", hex('c'), revision);
        SpreadsheetFixture fullSheets = new SpreadsheetFixture(full);
        fullSheets.transport().publishStagedAi(full, new MemoryJournal());

        List<AiStagePlan.Grid> allocated = new ArrayList<>(original.grids);
        Map<String, Integer> targets = new HashMap<>();
        stageTarget(tables, allocated, targets, "Metadata", 200, "delta");
        stageTarget(tables, allocated, targets, "Equipment", 201, "delta");
        AiStagePlan delta = AiStagePlan.incremental(tables, allocated, targets, 99, oldPointer, "delta", hex('c'), revision);
        assertEquals(2, delta.chunks.size());
        assertEquals(6, delta.retained.size());
        assertThrows(IOException.class, () -> AiStagePlan.incremental(tables, allocated,
            Collections.singletonMap("Metadata", 200), 99, oldPointer, "delta", hex('c'), revision));

        SpreadsheetFixture corrupted = new SpreadsheetFixture(delta);
        corrupted.stageFault("corrupt retained");
        assertThrows(IOException.class, () -> corrupted.transport().publishStagedAi(delta, new MemoryJournal()));
        assertEquals("A changed retained tab is rejected before staging", 0, corrupted.writes());
        assertEquals(oldPointer, corrupted.stagePointer());

        SpreadsheetFixture sheets = new SpreadsheetFixture(delta);
        AiStagedPublisher.Receipt receipt = sheets.transport().publishStagedAi(delta, new MemoryJournal());
        assertEquals(9, fullSheets.writes());
        assertEquals(3, sheets.writes());
        assertTrue("Incremental stage must perform fewer reads", sheets.reads() < fullSheets.reads());
        Log.i("BF-Sync-Benchmark", "staged-ai-incremental full_reads=" + fullSheets.reads() + " delta_reads="
            + sheets.reads() + " full_writes=" + fullSheets.writes() + " delta_writes=" + sheets.writes());

        setStageRevision(tables, receipt.revision);
        tables.get("Sphere catalog").get(1).set(1, "=new literal sphere");
        Map<String, Integer> nextTargets = new HashMap<>();
        stageTarget(tables, allocated, nextTargets, "Metadata", 300, "next");
        stageTarget(tables, allocated, nextTargets, "Sphere catalog", 301, "next");
        AiStagePlan next = AiStagePlan.incremental(tables, allocated, nextTargets, 99, sheets.stagePointer(),
            "next", hex('d'), receipt.revision);
        assertEquals(6, next.retained.size());
        assertTrue(next.retained.stream().anyMatch(chunk -> chunk.sheet == 201));
        SpreadsheetFixture rotated = new SpreadsheetFixture(next);
        rotated.transport().publishStagedAi(next, new MemoryJournal());
        assertEquals(3, rotated.writes());
    }

    private static void setStageRevision(Map<String, List<List<String>>> tables, long revision) {
        for (List<String> row : tables.get("Metadata")) {
            if (row.get(0).equals("ledger_revision") || row.get(0).equals("final_revision")) {
                row.set(1, Long.toString(revision));
            }
        }
    }

    private static void stageTarget(Map<String, List<List<String>>> tables, List<AiStagePlan.Grid> grids,
            Map<String, Integer> targets, String name, int id, String generation) {
        List<List<String>> rows = tables.get(name);
        grids.add(new AiStagePlan.Grid(id, rows.size(), rows.get(0).size(), "stage:" + generation));
        targets.put(name, id);
    }

    static void runCompactReader(Context context) throws Exception {
        final int copies=5867, total=1+copies*28;
        AiCompactDetails.Rows base=(start,count,sink)->{
            for(int i=start;i<start+count;i++){
                if(i==0)sink.row(AiCompactDetails.HEADER);
                else sink.row(Arrays.asList(Integer.toString((i-1)/28+1),"field"+((i-1)%28),"001","LAST_RECORDED","123","fixture"));
            }
        };
        AiCompactDetails.HashRows all=new AiCompactDetails.HashRows();
        List<AiCompactDetails.Group> groups=new ArrayList<>();
        for(int i=0;i<=copies;i++){
            int start=i==0?0:1+(i-1)*28,n=i==0?1:28;
            AiCompactDetails.HashRows group=new AiCompactDetails.HashRows();
            base.read(start,n,row->{byte[] b=AiStageJson.encode(row);all.add(b);group.add(b);});
            groups.add(new AiCompactDetails.Group(i==0?"HEADER":Integer.toString(i),"base",start,n,group.finish()));
        }
        List<AiCompactDetails.Span> spans=new ArrayList<>();
        for(Object v:AiCompactDetails.compact(groups)){List<?> a=(List<?>)v;spans.add(new AiCompactDetails.Span((String)a.get(0),(Integer)a.get(1),(Integer)a.get(2),(String)a.get(3)));}
        String sha=all.finish();
        Map<String,AiCompactDetails.Rows> inputs=Collections.singletonMap("base",base);
        AiCompactDetails.State state=new AiCompactDetails.State(hex('a'),hex('d'),221,9242230L,sha,total,
            Collections.singletonMap("base",new AiCompactDetails.Source(total,sha)),spans);
        Map<String,AiCompactDetails.Rows> direct=new HashMap<>();Map<String,AiCompactDetails.Source> sizes=new HashMap<>();Map<String,Integer> widths=new HashMap<>();
        for(Map.Entry<String,List<List<String>>> e:AiCompactBundleTest.direct().entrySet()){
            direct.put(e.getKey(),AiCompactDetailsTest.memory(e.getValue()));sizes.put(e.getKey(),new AiCompactDetails.Source(e.getValue().size(),AiCompactBundleTest.h(e.getValue())));widths.put(e.getKey(),e.getValue().get(0).size());
        }
        AiCompactBundleTest.Book book=new AiCompactBundleTest.Book(state,inputs,direct,sizes,widths,hex('b'),hex('c'));
        String tracker=GoogleSheetsTransport.STAGED_TEST_WORKBOOK,pointer=AiCompactBundleTest.text(book.pointer);
        int[] pages={0},metadata={0},writes={0};long[] revision={500};boolean[] move={false};
        AiStageSheetsBackend backend=new AiStageSheetsBackend(tracker,state.source,new AiStageSheetsBackend.Sheets(){
            public long revision(){return revision[0];}
            public JSONObject metadata()throws IOException{
                metadata[0]++;
                try{
                    JSONArray tabs=new JSONArray();for(AiCompactBundle.Grid g:book.grids){
                        JSONObject props=new JSONObject().put("sheetId",g.id).put("title","Fixture "+g.id).put("sheetType","GRID").put("gridProperties",new JSONObject().put("rowCount",g.rows).put("columnCount",g.cols));
                        JSONArray owner=new JSONArray();if(!g.owner.equals("manual"))owner.put(new JSONObject().put("metadataKey",AiStageSheetsBackend.OWNER_KEY).put("metadataValue",g.owner).put("location",new JSONObject().put("sheetId",g.id)));
                        tabs.put(new JSONObject().put("properties",props).put("developerMetadata",owner));
                    }return new JSONObject().put("spreadsheetId",tracker).put("sheets",tabs);
                }catch(org.json.JSONException e){throw new IOException(e);}
            }
            public JSONObject read(String range)throws IOException{throw new IOException("unexpected object decoder");}
            public List<List<List<String>>> readLiteralRanges(List<String> ranges,List<R115LiteralStream.AiRange> specs)throws IOException{
                pages[0]++;assertEquals(1,specs.size());R115LiteralStream.AiRange spec=specs.get(0);List<List<String>> rows=new ArrayList<>();
                if(spec.sheet==99){assertEquals(1,spec.count);rows.add(Collections.singletonList(pointer));}
                else book.rows(spec.sheet).read(spec.start,spec.count,rows::add);
                if(move[0]&&spec.sheet!=99){revision[0]++;move[0]=false;}
                return Collections.singletonList(rows);
            }
            public void write(byte[] bytes)throws IOException{writes[0]++;throw new IOException("unexpected write");}
        },false);
        File dir=new File(context.getNoBackupFilesDir(),"compact-reader-fixture");assertTrue(dir.mkdir()||dir.isDirectory());
        long start=SystemClock.elapsedRealtime();
        try(AiStageSheetsBackend.CompactReadSession session=backend.compactSyntheticReader(dir,99)){
            AiCompactBundle.Result verified=AiCompactBundle.verify(book.pointer,session);assertEquals(state.receipt(),verified.state.receipt());
            assertEquals(28,verified.details.copy("5867").size());
            AiCompactDetails.Rows target=(a,n,sink)->base.read(a,n,row->{List<String> changed=new ArrayList<>(row);if(row.get(0).equals("5867"))changed.set(2,"002");sink.row(changed);});
            AiCompactDetails.HashRows targetHash=new AiCompactDetails.HashRows();target.read(0,total,row->targetHash.add(AiStageJson.encode(row)));
            AiCompactDetails.Planned plan=verified.plan(target,total,targetHash.finish(),"patch",AiStageJson.digest(pointer.getBytes(StandardCharsets.UTF_8)),hex('e'),222,0);
            assertEquals(28,plan.patchRows);
            try(AiCompactSpool patch=AiCompactPatch.emit(dir,plan,target,verified.details.sources,"patch")){assertNotNull(patch);}
        }
        assertEquals(0,writes[0]);assertEquals(0,dir.list().length);
        move[0]=true;try(AiStageSheetsBackend.CompactReadSession session=backend.compactSyntheticReader(dir,99)){
            assertThrows(IOException.class,()->AiCompactBundle.verify(book.pointer,session));
        }
        assertEquals(0,writes[0]);assertEquals(0,dir.list().length);assertTrue(dir.delete());
        Debug.MemoryInfo info=new Debug.MemoryInfo();Debug.getMemoryInfo(info);
        Log.i("BF-Sync-Benchmark","compact-reader-synthetic rows="+total+" literal_callbacks="+pages[0]+" metadata_callbacks="+metadata[0]+" writes="+writes[0]+" elapsed_ms="+(SystemClock.elapsedRealtime()-start)+" app_pss_kib="+info.getTotalPss());
    }

    /** Real injected transport and streaming decoder, without allocating or writing any grid. */
    static void runRetainedWire()throws Exception{
        assertTrue(TrackerBinding.PRIVATE_ACCEPTANCE);
        SpreadsheetFixture sheet=new SpreadsheetFixture(true,true);
        String scope=R80BulkIndexTest.scope(),tracker=SpreadsheetFixture.TRACKER;
        R80BulkIndex index=sheet.seedCompactSource(R80BulkIndexTest.snapshot(1796710000000L,"150",3),20);
        Map<String,List<List<String>>> tables=AiInventorySnapshot.foregroundTables(index);
        String source=AiStageJson.digest(index.encodeCheckpoint(tracker));
        sheet.installPackedLegacyPrior(tables,source,20,true);
        GoogleSheetsTransport transport=sheet.transport(true);
        boolean[] group={true};transport.fixtureLedgerGrouping(()->group[0]);
        AiStageSheetsBackend backend=transport.foregroundStageBackend(source,index);
        List<List<String>> roster=tables.get("Current roster"),metadata=tables.get("Metadata");
        AiStagePlan.Chunk a=AiStagePlan.retainedReadChunk(20000,0,roster.get(0).size(),roster.subList(0,1));
        AiStagePlan.Chunk b=AiStagePlan.retainedReadChunk(20000,1,roster.get(0).size(),roster.subList(1,2));
        AiStagePlan.Chunk c=AiStagePlan.retainedReadChunk(20002,0,2,metadata.subList(0,1));
        try(AiStageSheetsBackend.CompactReadSession session=backend.compactForegroundPreviewReader(null,901)){
            AiCompactBundle.Observation before=session.inspect();
            long grouped=retainedSample(session,transport,sheet,Arrays.asList(a,b),1,0,0);
            // Reversed ranges in a single sheet, and ranges on separate sheets.
            retainedSample(session,transport,sheet,Arrays.asList(a,c),1,0,0);
            group[0]=false;
            long sequential=retainedSample(session,transport,sheet,Arrays.asList(a,b),2,0,0);
            group[0]=true;
            sheet.foregroundFault("retained pair timeout");
            retainedSample(session,transport,sheet,Arrays.asList(a,b),3,1,0);
            sheet.foregroundFault("retained pair oversize");
            retainedSample(session,transport,sheet,Arrays.asList(a,b),3,1,EvidenceStore.LIMIT+1L);
            // A literal mismatch must fail immediately, not retry a smaller group.
            long[] prior=transport.fixtureAiReadStats();int requests=sheet.reads();
            sheet.alterObservedCell(a,"corrupt retained literal");
            try{assertThrows(IOException.class,()->session.compareRetained(Arrays.asList(a,b)));}
            finally{sheet.alterObservedCell(a,a.rows.get(0).get(0));}
            assertEquals(1,sheet.reads()-requests);
            assertEquals(1L,transport.fixtureAiReadStats()[0]-prior[0]);
            // Pointer and ownership are never accepted as retained stage ranges.
            AiStagePlan.Chunk invalid=AiStagePlan.retainedReadChunk(901,0,1,Collections.singletonList(Collections.singletonList("")));
            requests=sheet.reads();assertThrows(IOException.class,()->session.compareRetained(Arrays.asList(a,invalid)));assertEquals(requests,sheet.reads());
            assertTrue(before.same(session.inspect()));assertEquals(0,sheet.writes());
            Log.i("BF-Sync-Benchmark","R198 retained native wire: grouped_gets=1 sequential_gets=2 grouped_decoded_bytes="+grouped+" sequential_decoded_bytes="+sequential+" timeout_gets=3 oversize_gets=3 writes=0 PASS");
        }
    }
    private static long retainedSample(AiStageSheetsBackend.CompactReadSession session,GoogleSheetsTransport transport,
            SpreadsheetFixture sheet,List<AiStagePlan.Chunk> chunks,int expectedRequests,int failures,long rejectedBytes)throws IOException{
        long[] before=transport.fixtureAiReadStats();int reads=sheet.reads();long bytes=sheet.successfulAiResponseBytes();
        session.compareRetained(chunks);
        long[] after=transport.fixtureAiReadStats();long decoded=after[3]-before[3];
        assertEquals(expectedRequests,sheet.reads()-reads);assertEquals((long)expectedRequests,after[0]-before[0]);
        assertEquals((long)failures,after[2]-before[2]);assertEquals(sheet.successfulAiResponseBytes()-bytes+rejectedBytes,decoded);
        assertTrue(decoded>0);assertEquals(0,sheet.writes());return decoded;
    }

    /** Small genuine ledger/roster fixture through the actual foreground HTTP
     * encoder, source proof, allocation request, and durable Android journal. */
    /** Private fixture only: v2 -> v4 over the real transport and durable journal. */
    static void runPackedForeground(Context context)throws Exception{runPackedForeground(context,false);}
    static void runPackedForeground(Context context,boolean segmented)throws Exception{
        assertTrue(TrackerBinding.PRIVATE_ACCEPTANCE);String tracker=SpreadsheetFixture.TRACKER,scope=R80BulkIndexTest.scope();
        SpreadsheetFixture sheet=new SpreadsheetFixture(true,true);GoogleSheetsTransport transport=sheet.transport();int copies=segmented?530:2;
        R80BulkIndex old=sheet.seedCompactSource(R80BulkIndexTest.snapshot(1796710000000L,"150",copies),20);
        byte[] oldCheckpoint=old.encodeCheckpoint(tracker);String oldSource=AiStageJson.digest(oldCheckpoint);
        Map<String,Object> pointer=sheet.installPackedLegacyPrior(AiInventorySnapshot.verifiedTables(old),oldSource,20,segmented);
        File dir=new File(context.getNoBackupFilesDir(),segmented?"segmented-native-foreground-fixture":"packed-native-foreground-fixture");assertTrue(dir.mkdir()||dir.isDirectory());
        File recovery=new File(dir,"plan.bin"),journal=new File(dir,"journal.json");
        try{
            // Simulate migration after a raw sync already advanced the ledger.
            // Do not use the old local checkpoint to admit the prior generation.
            R80BulkIndex current=sheet.seedCompactSource(R80BulkIndexTest.snapshot(1796710001000L,"151",copies),21);byte[] checkpoint=current.encodeCheckpoint(tracker);
            Map<String,List<List<String>>> target=AiInventorySnapshot.verifiedTables(current);
            if(segmented){
                // Independently replay the fixture ledger; the new foreground schema
                // must append exactly these three literal anchor rows to legacy Metadata.
                List<List<String>> ledger=sheet.ledger();
                assertEquals(SheetsSnapshot.HEADER,ledger.get(0));
                R80BulkIndex.HistoryProof history=new R80BulkIndex.HistoryProof();
                for(int i=1;i<ledger.size();i++)history.observe(ledger.get(i));
                assertTrue(history.matches(current));assertEquals(ledger.size(),history.rows());
                List<List<String>> metadata=new ArrayList<>(target.get("Metadata"));
                metadata.add(Arrays.asList("ledger_anchor_schema","bf-ordered-history-v1"));
                metadata.add(Arrays.asList("ledger_row_count",Integer.toString(history.rows())));
                metadata.add(Arrays.asList("ledger_history_sha256",history.digestHex()));
                target=new HashMap<>(target);target.put("Metadata",metadata);
                assertEquals(target,AiInventorySnapshot.foregroundTables(current));
            }
            AiCompactPublication.Plan plan;AiPackedBundle.Proof prior;
            try(AiStageSheetsBackend.CompactWriteSession changed=transport.compactForegroundFixture(dir,901,checkpoint,scope,null,segmented)){
                changed.verifySource(21,AiStageJson.digest(checkpoint));
                assertThrows(IOException.class,()->AiPackedBundle.verify(pointer,changed));
                prior=AiPackedBundle.verifyPrior(pointer,changed);assertEquals(20,prior.revision);
                plan=segmented?AiSegmentedPlanner.plan(prior,changed.inspect(),changed,target,"segmented-next",21):AiPackedPlanner.plan(prior,changed.inspect(),target,"packed-next",21);
            }
            if(segmented){
                assertTrue(plan.additions.size()>AiStagePlan.NAMES.size());assertEquals(AiSegmentedBundle.LIVE_VERSION,plan.candidate.get("schema"));
                int beforeWrites=sheet.writes();AiCompactPublication.Plan preview=transport.previewSegmented(dir,checkpoint,scope);
                assertEquals(plan.base.pointer,preview.base.pointer);assertEquals(plan.candidate.get("tables"),preview.candidate.get("tables"));assertEquals(plan.additions.size(),preview.additions.size());assertEquals(beforeWrites,sheet.writes());
                assertThrows(IOException.class,()->AiManifestAndroidDecoder.decode("{\"a\":1,\"a\":1}"));
                assertThrows(IOException.class,()->AiManifestAndroidDecoder.decode("{\"a\":1.0}"));
                plan=preview;
            }
            final AiCompactPublication.Plan selected=plan;sheet.expectCompactPublication(selected.candidate);sheet.foregroundFault("lost allocation");
            assertThrows(IOException.class,()->AiForegroundStage.compactFixturePublish(sheet.transport(),tracker,scope,checkpoint,recovery,journal,selected));
            assertEquals(1,sheet.aiAllocations());assertEquals(prior.observed.pointer,sheet.foregroundPointer());assertTrue(new AiStageFileJournal(journal).load().pending);
            sheet.foregroundFault("coalesced write");AiForegroundStage.compactFixturePublish(sheet.transport(),tracker,scope,checkpoint,recovery,journal,null);
            assertEquals(1,sheet.aiAllocations());assertEquals(1,sheet.aiPointerWrites());assertFalse(new AiStageFileJournal(journal).load().pending);int writes=sheet.writes();
            AiForegroundStage.compactFixturePublish(sheet.transport(),tracker,scope,checkpoint,recovery,journal,null);assertEquals(writes,sheet.writes());
            assertEquals(plan.pointer,sheet.foregroundPointer());assertThrows(IOException.class,()->sheet.transport().verifyAiDestination());
            Log.i("BF-Sync-Benchmark",(segmented?"segmented":"packed")+"-foreground-source-proof native_gets="+sheet.reads()+" native_posts="+sheet.writes()+" allocation="+sheet.aiAllocations()+" PASS");
        }finally{for(File f:dir.listFiles())assertTrue(f.delete());assertTrue(dir.delete());}
    }
    /** Exercise the coordinator and authorized retry entry point against an
     * injected foreground-format workbook, not an independent writer. */
    static void runSegmentedLifecycle(Context context)throws Exception{
        assertTrue(TrackerBinding.PRIVATE_ACCEPTANCE);runWideLedgerWire();
        String tracker=SpreadsheetFixture.TRACKER,scope=R80BulkIndexTest.scope();
        AiForegroundStage.clearPrivateState(context);GoogleSheetsTransport.clearBulkIndex();
        SpreadsheetFixture sheet=new SpreadsheetFixture(true,true);GoogleSheetsTransport transport=sheet.transport();transport.enableSegmentedLifecycleFixture();
        ProvisionalCheckpointFile changesFile=ProvisionalCheckpointFile.changeJournal(context),deltaReceipt=ProvisionalCheckpointFile.changeReceipt(context);
        changesFile.delete();deltaReceipt.delete();
        try{
            R80BulkIndex old=sheet.seedCompactSource(R80BulkIndexTest.snapshot(1796710000000L,"150",3),20);
            sheet.installPackedLegacyPrior(AiInventorySnapshot.verifiedTables(old),AiStageJson.digest(old.encodeCheckpoint(tracker)),20,true);
            R80BulkIndex current=sheet.seedCompactSource(R80BulkIndexTest.snapshot(1796710001000L,"151",3),21);
            R190ChangeIndex.Capture change=new R190ChangeIndex.Capture(old);
            List<List<String>> suffix=sheet.ledger().subList(old.lastRow(),current.lastRow());
            for(List<String> row:suffix)change.observe(old,row);change.audited(suffix.size());
            R191ChangeJournal.save(new R191ChangeJournal.Store(){public byte[] read()throws IOException{return changesFile.read();}public void write(byte[] b)throws IOException{changesFile.write(b);}},tracker,change,current);
            byte[] checkpoint=current.encodeCheckpoint(tracker);ProvisionalCheckpointFile.bulkIndex(context).write(checkpoint);
            transport.verifyAiDestination();AiCompactPublication.Plan preview=transport.previewSegmented(context.getNoBackupFilesDir(),checkpoint,scope);
            Map<String,List<List<String>>> anchored=AiInventorySnapshot.foregroundTables(current);
            assertEquals(anchored,AiInventorySnapshot.compactSourceTables(current,preview.candidate));
            assertTrue(anchored.get("Metadata").contains(Arrays.asList("ledger_history_sha256",current.historyDigestHex())));
            sheet.expectCompactPublication(preview.candidate);sheet.foregroundFault("lost allocation");
            AiForegroundStage stage=new AiForegroundStage(context,transport,tracker,scope);
            assertThrows(IOException.class,stage::publishLatest);assertEquals(scope,AiForegroundStage.pendingScope(context,tracker));
            assertEquals(1,sheet.aiAllocations());assertEquals(preview.base.pointer,sheet.foregroundPointer());int writes=sheet.writes();assertNull(deltaReceipt.read());
            assertThrows(IOException.class,()->new AiForegroundStage(context,transport,tracker,"bulk-"+AiStageJson.digest(new byte[]{1})).resume());
            assertThrows(IOException.class,stage::publishLatest);assertEquals(writes,sheet.writes());
            byte[] tampered=checkpoint.clone();tampered[tampered.length-1]^=1;ProvisionalCheckpointFile.segmentedSource(context).write(tampered);
            try{assertThrows(IOException.class,stage::resume);assertEquals(writes,sheet.writes());}finally{ProvisionalCheckpointFile.segmentedSource(context).write(checkpoint);}
            GoogleSheetsTransport unauthorized=sheet.transport();assertThrows(IOException.class,()->new AiForegroundStage(context,unauthorized,tracker,scope).resume());
            assertEquals(writes,sheet.writes());
            GoogleSheetsTransport retry=sheet.transport();retry.enableSegmentedLifecycleFixture();
            assertThrows(IOException.class,()->AiBackgroundPublication.resumeAuthorized(context,tracker,scope,retry,()->{throw new AiStagedPublisher.WorkStopped();}));
            assertEquals(writes,sheet.writes());assertEquals(scope,AiForegroundStage.pendingScope(context,tracker));
            sheet.foregroundFault("lost write");GoogleSheetsTransport retry2=sheet.transport();retry2.enableSegmentedLifecycleFixture();
            assertThrows(IOException.class,()->AiBackgroundPublication.resumeAuthorized(context,tracker,scope,retry2,()->{}));
            assertEquals(scope,AiForegroundStage.pendingScope(context,tracker));assertEquals(1,sheet.aiAllocations());
            GoogleSheetsTransport retry3=sheet.transport();retry3.enableSegmentedLifecycleFixture();
            assertTrue(AiBackgroundPublication.resumeAuthorized(context,tracker,scope,retry3,()->{}));
            assertEquals(preview.pointer,sheet.foregroundPointer());assertEquals(1,sheet.aiAllocations());assertEquals(1,sheet.aiPointerWrites());assertNull(AiForegroundStage.pendingScope(context,tracker));
            assertNotNull(ProvisionalCheckpointFile.aiStageReceipt(context).read());
            byte[] bound=deltaReceipt.read();assertNotNull(bound);byte[] savedChanges=changesFile.read();
            ByteArrayOutputStream report=new ByteArrayOutputStream();R192ChangeReceipt.export(bound,savedChanges,tracker,scope,report);
            R210VerifiedExport staged=R210VerifiedExport.stage(context.getCacheDir(),true,out->R192ChangeReceipt.export(bound,savedChanges,tracker,scope,out));
            File destination=File.createTempFile("r210-changes-",".json",context.getCacheDir());
            try{
                assertTrue(staged.changes);assertEquals(AiStageJson.digest(report.toByteArray()),staged.sha256);
                staged.save(new R163ArchiveExport.Destination(){
                    public java.io.OutputStream openWrite()throws IOException{return new FileOutputStream(destination);}
                    public java.io.InputStream openRead()throws IOException{return new FileInputStream(destination);}
                });
                assertArrayEquals(report.toByteArray(),readFile(destination));
                assertThrows(IOException.class,()->staged.save(new R163ArchiveExport.Destination(){
                    public java.io.OutputStream openWrite()throws IOException{return new FileOutputStream(destination);}
                    public java.io.InputStream openRead(){return new java.io.ByteArrayInputStream(new byte[]{1});}
                }));
            }finally{staged.discard();assertTrue(destination.delete());}
            JSONObject document=new JSONObject(report.toString("UTF-8"));assertEquals(preview.pointer,document.getString("pointer"));
            assertEquals(current.historyDigestHex(),document.getString("to_history_sha256"));
            assertEquals("NOT_ACKNOWLEDGED",document.getString("review_status"));
            int after=sheet.writes();GoogleSheetsTransport unchanged=sheet.transport();unchanged.enableSegmentedLifecycleFixture();unchanged.verifyAiDestination();
            int beforeReads=sheet.reads(),beforeLedger=sheet.ledgerReadRequests();long[] beforeAi=unchanged.fixtureAiReadStats();
            assertEquals("AI tables unchanged and verified.",new AiForegroundStage(context,unchanged,tracker,scope).publishLatest());
            int unchangedGets=sheet.reads()-beforeReads,unchangedLedger=sheet.ledgerReadRequests()-beforeLedger;
            long unchangedBytes=unchanged.fixtureAiReadStats()[3]-beforeAi[3];
            assertTrue(unchangedLedger>0&&unchangedBytes>0);assertArrayEquals(savedChanges,changesFile.read());
            assertEquals(after,sheet.writes());assertFalse(AiBackgroundPublication.resumeAuthorized(context,tracker,scope,unchanged,()->{}));
            assertEquals(after,sheet.writes());
            // A new confirmed source must fail the unchanged prefilter without
            // a full ledger or prior-grid scan. Planning is intentionally separate.
            byte[] lastReceipt=deltaReceipt.read();R80BulkIndex next=sheet.seedCompactSource(R80BulkIndexTest.snapshot(1796710002000L,"152",3),sheet.observedRevision()+1);
            GoogleSheetsTransport changed=sheet.transport();changed.enableSegmentedLifecycleFixture();
            beforeReads=sheet.reads();beforeLedger=sheet.ledgerReadRequests();beforeAi=changed.fixtureAiReadStats();
            assertNull(changed.verifySegmentedUnchanged(context.getNoBackupFilesDir(),next.encodeCheckpoint(tracker),scope));
            int rejectedGets=sheet.reads()-beforeReads;long rejectedBytes=changed.fixtureAiReadStats()[3]-beforeAi[3];
            assertEquals(0,sheet.ledgerReadRequests()-beforeLedger);assertEquals(1L,changed.fixtureAiReadStats()[0]-beforeAi[0]);
            assertArrayEquals(lastReceipt,deltaReceipt.read());assertEquals(after,sheet.writes());
            Log.i("BF-Sync-Benchmark","R199 segmented-lifecycle unchanged_gets="+unchangedGets+" unchanged_ledger_gets="+unchangedLedger+" unchanged_ai_bytes="+unchangedBytes+" changed_prefilter_gets="+rejectedGets+" changed_prefilter_ai_bytes="+rejectedBytes+" writes=0 PASS");
        }finally{changesFile.delete();deltaReceipt.delete();AiForegroundStage.clearPrivateState(context);ProvisionalCheckpointFile.bulkIndex(context).delete();GoogleSheetsTransport.clearBulkIndex();}
    }
    /** Real injected Android wire: complete sparse pages, widened request,
     * then a timeout at the exact same position with a pair fallback. */
    private static void runWideLedgerWire()throws Exception{
        String scope=R80BulkIndexTest.scope();
        List<List<String>> rows=new ArrayList<>(25000);rows.add(SheetsSnapshot.HEADER);
        List<String> sparse=new ArrayList<>(Collections.nCopies(12,""));sparse.set(0,"wide-fixture");sparse.set(1,"legacy-scope");
        while(rows.size()<25000)rows.add(sparse);
        R80BulkIndex expected=new R80BulkIndex(scope);
        for(int i=1;i<rows.size();i++)expected.observe(rows.get(i));
        SpreadsheetFixture sheet=new SpreadsheetFixture(true,true);sheet.seedWideLedgerFixture(rows);
        GoogleSheetsTransport transport=sheet.transport();transport.enableSegmentedLifecycleFixture();
        R80BulkIndex first=transport.readBulkIndex(scope);
        assertTrue(first.sameHistory(expected));assertEquals(234L,first.version());
        assertEquals(2,sheet.ledgerReadRequests());assertEquals(5,sheet.ledgerPageReads());
        int before=sheet.ledgerReadRequests();sheet.groupedReadFaults(SpreadsheetFixture.GroupedReadFault.TIMEOUT);
        R80BulkIndex recovered=transport.readBulkIndex(scope);
        assertTrue(recovered.sameHistory(expected));assertEquals(234L,recovered.version());
        assertEquals(4,sheet.ledgerReadRequests()-before);assertEquals(1,sheet.groupedFaults());
        assertEquals(10,sheet.ledgerPageReads());assertEquals(0,sheet.writes());
        Log.i("BF-Sync-Benchmark","R208 wide ledger native wire: rows=25000 grouped_gets=2 pair_gets=3 timeout_fallback_gets=4 exact_history="+expected.historyDigestHex()+" writes=0 PASS");
    }
    /** Full-sized coordinator path: persist intent, reconcile a lost allocation
     * acknowledgement through authorized recovery, then verify unchanged replay. */
    static void runSegmentedLifecycleScale(Context context)throws Exception{
        assertTrue(TrackerBinding.PRIVATE_ACCEPTANCE);String tracker=SpreadsheetFixture.TRACKER,scope=R151PackedLedgerFixture.SCOPE;
        AiForegroundStage.clearPrivateState(context);GoogleSheetsTransport.clearBulkIndex();
        SpreadsheetFixture sheet=new SpreadsheetFixture(true,true);byte[][] old={null};long start=SystemClock.elapsedRealtime();
        try{
            sheet.seedPackedScalePrior(old,true);old[0]=null;
            byte[] checkpoint=sheet.advancePackedScaleSource();ProvisionalCheckpointFile.bulkIndex(context).write(checkpoint);
            GoogleSheetsTransport transport=sheet.transport();transport.enableSegmentedLifecycleFixture();transport.verifyAiDestination();
            AiCompactPublication.Plan preview=transport.previewSegmented(context.getNoBackupFilesDir(),checkpoint,scope);
            String expected=preview.pointer,prior=preview.base.pointer;long added=0;for(AiCompactBundle.Grid g:preview.additions)added+=(long)g.rows*g.cols;
            assertEquals(R151PackedLedgerFixture.CELLS,preview.base.cells);assertTrue(added<=611666);assertTrue(preview.additions.size()>8);
            sheet.expectCompactPublication(preview.candidate);preview=null;checkpoint=null;
            AiForegroundStage stage=new AiForegroundStage(context,transport,tracker,scope);sheet.foregroundFault("lost allocation");
            assertThrows(IOException.class,stage::publishLatest);assertEquals(scope,AiForegroundStage.pendingScope(context,tracker));
            assertEquals(1,sheet.aiAllocations());assertEquals(prior,sheet.foregroundPointer());
            GoogleSheetsTransport retry=sheet.transport();retry.enableSegmentedLifecycleFixture();
            assertTrue(AiBackgroundPublication.resumeAuthorized(context,tracker,scope,retry,()->{}));
            assertNull(AiForegroundStage.pendingScope(context,tracker));assertEquals(expected,sheet.foregroundPointer());
            assertEquals(1,sheet.aiAllocations());assertEquals(1,sheet.aiPointerWrites());assertNotNull(ProvisionalCheckpointFile.aiStageReceipt(context).read());
            // The observed mock revision stays unchanged across allocation/RAW writes.
            // The retained source must therefore match the exact published digest.
            byte[] retained=ProvisionalCheckpointFile.bulkIndex(context).read();
            assertEquals(R151PackedLedgerFixture.REVISION,R80BulkIndex.decodeLocalCheckpoint(retained,tracker,scope).version());
            assertEquals(AiManifestAndroidDecoder.decode(expected).get("source_sha256"),AiStageJson.digest(retained));retained=null;
            int writes=sheet.writes(),reads=sheet.reads();GoogleSheetsTransport unchanged=sheet.transport();unchanged.enableSegmentedLifecycleFixture();
            assertEquals("AI tables unchanged and verified.",new AiForegroundStage(context,unchanged,tracker,scope).publishLatest());
            assertEquals(writes,sheet.writes());assertEquals(R151PackedLedgerFixture.ROWS,sheet.ledger().size());
            Debug.MemoryInfo info=new Debug.MemoryInfo();Debug.getMemoryInfo(info);
            Log.i("BF-Sync-Benchmark","segmented-lifecycle-scale native_gets="+sheet.reads()+" native_posts="+writes+" unchanged_gets="+(sheet.reads()-reads)+" added_cells="+added+" max_ai_heap_bytes="+sheet.measuredAiReadHeap()+" pss_kib="+info.getTotalPss()+" elapsed_ms="+(SystemClock.elapsedRealtime()-start)+" PASS");
        }finally{AiForegroundStage.clearPrivateState(context);ProvisionalCheckpointFile.bulkIndex(context).delete();GoogleSheetsTransport.clearBulkIndex();}
    }
    static void runCurrentSegmentedLifecycleScale(Context context)throws Exception{
        assertTrue(TrackerBinding.PRIVATE_ACCEPTANCE);String tracker=SpreadsheetFixture.TRACKER,scope=R223CurrentLedgerFixture.SCOPE;
        AiForegroundStage.clearPrivateState(context);GoogleSheetsTransport.clearBulkIndex();
        SpreadsheetFixture sheet=new SpreadsheetFixture(true,true);byte[][] old={null};long start=SystemClock.elapsedRealtime();
        try{
            sheet.seedCurrentScalePrior(old);old[0]=null;
            byte[] checkpoint=sheet.advanceCurrentScaleSource(false);ProvisionalCheckpointFile.bulkIndex(context).write(checkpoint);
            GoogleSheetsTransport transport=sheet.transport();transport.enableSegmentedLifecycleFixture();transport.verifyAiDestination();
            AiCompactPublication.Plan preview=transport.previewSegmented(context.getNoBackupFilesDir(),checkpoint,scope);
            String expected=preview.pointer,prior=preview.base.pointer;long added=0;for(AiCompactBundle.Grid g:preview.additions)added+=(long)g.rows*g.cols;
            assertEquals(R223CurrentLedgerFixture.CELLS,preview.base.cells);assertTrue(added<=1000000);assertTrue(preview.additions.size()>8);
            sheet.expectCompactPublication(preview.candidate);preview=null;checkpoint=null;
            AiForegroundStage stage=new AiForegroundStage(context,transport,tracker,scope);sheet.foregroundFault("lost allocation");
            assertThrows(IOException.class,stage::publishLatest);assertEquals(scope,AiForegroundStage.pendingScope(context,tracker));
            assertEquals(1,sheet.aiAllocations());assertEquals(prior,sheet.foregroundPointer());
            GoogleSheetsTransport retry=sheet.transport();retry.enableSegmentedLifecycleFixture();
            assertTrue(AiBackgroundPublication.resumeAuthorized(context,tracker,scope,retry,()->{}));
            assertNull(AiForegroundStage.pendingScope(context,tracker));assertEquals(expected,sheet.foregroundPointer());
            assertEquals(1,sheet.aiAllocations());assertEquals(1,sheet.aiPointerWrites());assertNotNull(ProvisionalCheckpointFile.aiStageReceipt(context).read());
            // The observed mock revision stays unchanged across allocation/RAW writes.
            // The retained source must therefore match the exact published digest.
            byte[] retained=ProvisionalCheckpointFile.bulkIndex(context).read();
            assertEquals(R223CurrentLedgerFixture.REVISION,R80BulkIndex.decodeLocalCheckpoint(retained,tracker,scope).version());
            assertEquals(AiManifestAndroidDecoder.decode(expected).get("source_sha256"),AiStageJson.digest(retained));retained=null;
            int writes=sheet.writes(),reads=sheet.reads();GoogleSheetsTransport unchanged=sheet.transport();unchanged.enableSegmentedLifecycleFixture();
            assertEquals("AI tables unchanged and verified.",new AiForegroundStage(context,unchanged,tracker,scope).publishLatest());
            assertEquals(writes,sheet.writes());assertEquals(R223CurrentLedgerFixture.ROWS,sheet.ledger().size());
            int unchangedGets=sheet.reads()-reads;
            Set<Integer> priorIds=sheet.aiGridIds();int oldRows=sheet.ledger().size();
            // Append another complete membership with one copy leaving and one returning.
            byte[] second=sheet.advanceCurrentScaleSource(true);ProvisionalCheckpointFile.bulkIndex(context).write(second);
            GoogleSheetsTransport next=sheet.transport();next.enableSegmentedLifecycleFixture();
            AiCompactPublication.Plan nextPlan=next.previewSegmented(context.getNoBackupFilesDir(),second,scope);
            long secondAdded=0;for(AiCompactBundle.Grid g:nextPlan.additions)secondAdded+=(long)g.rows*g.cols;
            assertTrue(secondAdded>0);assertTrue(nextPlan.base.cells+secondAdded<=AiWorkbookCapacity.LIMIT);
            String secondPointer=nextPlan.pointer;sheet.expectCompactPublication(nextPlan.candidate);nextPlan=null;second=null;
            assertEquals("All eight AI tables verified.",new AiForegroundStage(context,next,tracker,scope).publishLatest());
            assertEquals(secondPointer,sheet.foregroundPointer());assertEquals(2,sheet.aiPointerWrites());assertTrue(sheet.aiGridIds().containsAll(priorIds));
            assertTrue(sheet.ledger().size()>oldRows);assertEquals(0,sheet.appends());assertEquals(0,sheet.rosterWrites());
            int finalWrites=sheet.writes();GoogleSheetsTransport finalReplay=sheet.transport();finalReplay.enableSegmentedLifecycleFixture();
            assertEquals("AI tables unchanged and verified.",new AiForegroundStage(context,finalReplay,tracker,scope).publishLatest());assertEquals(finalWrites,sheet.writes());
            Log.i("BF-Sync-Benchmark","R223 second membership publication added_cells="+secondAdded+" final_rows="+sheet.ledger().size()+" retained_grids="+sheet.aiGridIds().size()+" PASS");
            Debug.MemoryInfo info=new Debug.MemoryInfo();Debug.getMemoryInfo(info);
            Log.i("BF-Sync-Benchmark","R223 current-segmented-lifecycle-scale native_gets="+sheet.reads()+" native_posts="+sheet.writes()+" unchanged_gets="+unchangedGets+" added_cells="+added+" max_ai_response_bytes="+sheet.measuredAiReadBytes()+" max_ai_heap_bytes="+sheet.measuredAiReadHeap()+" pss_kib="+info.getTotalPss()+" elapsed_ms="+(SystemClock.elapsedRealtime()-start)+" PASS");
        }finally{AiForegroundStage.clearPrivateState(context);ProvisionalCheckpointFile.bulkIndex(context).delete();GoogleSheetsTransport.clearBulkIndex();}
    }
    /** Full-sized native wire migration, with a real synthetic ledger/roster
     * checkpoint, metadata-only occupied capacity and durable grouped recovery. */
    static void runPackedProductionScale(Context context)throws Exception{runPackedProductionScale(context,false);}
    static void runPackedProductionScale(Context context,boolean segmented)throws Exception{
        assertTrue(TrackerBinding.PRIVATE_ACCEPTANCE);String tracker=SpreadsheetFixture.TRACKER,scope=R151PackedLedgerFixture.SCOPE;
        SpreadsheetFixture sheet=new SpreadsheetFixture(true,true);byte[][] priorBytes={null};
        Map<String,Object> pointer=sheet.seedPackedScalePrior(priorBytes);
        File dir=new File(context.getNoBackupFilesDir(),segmented?"segmented-production-fixture":"packed-production-fixture");assertTrue(dir.mkdir()||dir.isDirectory());File recovery=new File(dir,"plan.bin"),journal=new File(dir,"journal.json");
        long start=SystemClock.elapsedRealtime();
        try{
            AiPackedBundle.Proof prior;
            try(AiStageSheetsBackend.CompactWriteSession reader=sheet.transport().compactForegroundFixture(dir,901,priorBytes[0],scope)){
                reader.verifySource(R151PackedLedgerFixture.OLD_REVISION,AiStageJson.digest(priorBytes[0]));prior=AiPackedBundle.verify(pointer,reader);assertEquals(R151PackedLedgerFixture.CELLS,prior.observed.cells);
            }priorBytes[0]=null;
            byte[] checkpoint=sheet.advancePackedScaleSource();AiCompactPublication.Plan plan;
            try(AiStageSheetsBackend.CompactWriteSession changed=sheet.transport().compactForegroundFixture(dir,901,checkpoint,scope)){
                changed.verifySource(R151PackedLedgerFixture.REVISION,AiStageJson.digest(checkpoint));
                Map<String,List<List<String>>> target=AiInventorySnapshot.verifiedTables(R80BulkIndex.decodeLocalCheckpoint(checkpoint,tracker,scope));
                plan=segmented?AiSegmentedPlanner.plan(prior,changed.inspect(),changed,target,"segmented-scale-next",R151PackedLedgerFixture.REVISION):AiPackedPlanner.plan(prior,changed.inspect(),target,"packed-scale-next",R151PackedLedgerFixture.REVISION);
            }
            long added=0;for(AiCompactBundle.Grid g:plan.additions)added+=(long)g.rows*g.cols;
            assertEquals(R151PackedLedgerFixture.CELLS,plan.base.cells);assertTrue(added<=611666);if(segmented)assertTrue(plan.additions.size()>8);
            Map<?,?> candidate=plan.candidate;String expected=plan.pointer;int chunks=plan.parts.size();sheet.expectCompactPublication(candidate);
            sheet.foregroundFault("lost allocation");final AiCompactPublication.Plan initial=plan;
            assertThrows(IOException.class,()->AiForegroundStage.compactFixturePublish(sheet.transport(),tracker,scope,checkpoint,recovery,journal,initial));
            assertEquals(1,sheet.aiAllocations());assertEquals(prior.observed.pointer,sheet.foregroundPointer());
            sheet.foregroundFault("lost write");assertThrows(IOException.class,()->AiForegroundStage.compactFixturePublish(sheet.transport(),tracker,scope,checkpoint,recovery,journal,null));
            AiStagedPublisher.Progress pending=new AiStageFileJournal(journal).load();assertTrue(pending.pending&&pending.pendingCount>0);assertEquals(prior.observed.pointer,sheet.foregroundPointer());
            int writesBeforeConflict=sheet.writes();String oldLevel=sheet.editFirstLevel("139");try{assertThrows(IOException.class,()->AiForegroundStage.compactFixturePublish(sheet.transport(),tracker,scope,checkpoint,recovery,journal,null));}finally{sheet.editFirstLevel(oldLevel);}assertEquals(writesBeforeConflict,sheet.writes());
            AiForegroundStage.compactFixturePublish(sheet.transport(),tracker,scope,checkpoint,recovery,journal,null);
            assertEquals(expected,sheet.foregroundPointer());assertEquals(1,sheet.aiAllocations());assertEquals(1,sheet.aiPointerWrites());assertEquals(chunks,sheet.aiValueWrites());
            int writes=sheet.writes(),reads=sheet.reads(),ledgerReads=sheet.ledgerReadRequests();AiForegroundStage.compactFixturePublish(sheet.transport(),tracker,scope,checkpoint,recovery,journal,null);
            assertEquals(writes,sheet.writes());assertEquals(R151PackedLedgerFixture.ROWS,sheet.ledger().size());assertFalse(new AiStageFileJournal(journal).load().pending);
            Debug.MemoryInfo info=new Debug.MemoryInfo();Debug.getMemoryInfo(info);
            Log.i("BF-Sync-Benchmark",(segmented?"segmented-production-native rows=":"packed-production-native rows=")+R151PackedLedgerFixture.ROWS+" current="+R151PackedLedgerFixture.CURRENT+" historical="+(R151PackedLedgerFixture.TOTAL-R151PackedLedgerFixture.CURRENT)+" added_cells="+added+" chunks="+chunks+" gets="+sheet.reads()+" posts="+writes+" ledger_reads="+sheet.ledgerReadRequests()+" completed_replay_gets="+(sheet.reads()-reads)+" completed_replay_ledger_reads="+(sheet.ledgerReadRequests()-ledgerReads)+" max_ai_response_bytes="+sheet.measuredAiReadBytes()+" max_ai_heap_bytes="+sheet.measuredAiReadHeap()+" pss_kib="+info.getTotalPss()+" elapsed_ms="+(SystemClock.elapsedRealtime()-start)+" PASS");
        }finally{for(File f:dir.listFiles())assertTrue(f.delete());assertTrue(dir.delete());}
    }
    static void runCompactForeground(Context context)throws Exception{
        assertTrue(TrackerBinding.PRIVATE_ACCEPTANCE);String tracker=SpreadsheetFixture.TRACKER,scope=R80BulkIndexTest.scope();
        SpreadsheetFixture sheet=new SpreadsheetFixture(true,true);GoogleSheetsTransport transport=sheet.transport();
        R80BulkIndex old=sheet.seedCompactSource(R80BulkIndexTest.snapshot(1796710000000L,"150",2),20);
        byte[] oldCheckpoint=old.encodeCheckpoint(tracker);String oldSource=AiStageJson.digest(oldCheckpoint);
        Map<String,List<List<String>>> oldTables=new HashMap<>(AiInventorySnapshot.verifiedTables(old));
        List<List<String>> base=oldTables.remove("Unit details");String sha=AiStagePlan.tableDigest(base);
        List<AiCompactDetails.Group> groups=new ArrayList<>();for(int start=0;start<base.size();){int end=start+1;String key=start==0?"HEADER":base.get(start).get(0);while(start!=0&&end<base.size()&&key.equals(base.get(end).get(0)))end++;groups.add(new AiCompactDetails.Group(key,"base",start,end-start,AiStagePlan.tableDigest(base.subList(start,end))));start=end;}
        List<AiCompactDetails.Span> spans=new ArrayList<>();for(Object value:AiCompactDetails.compact(groups)){List<?> x=(List<?>)value;spans.add(new AiCompactDetails.Span((String)x.get(0),(Integer)x.get(1),(Integer)x.get(2),(String)x.get(3)));}
        AiCompactDetails.State state=new AiCompactDetails.State(hex('a'),oldSource,20,50000,sha,base.size(),Collections.singletonMap("base",new AiCompactDetails.Source(base.size(),sha)),spans);
        Map<String,AiCompactDetails.Rows> direct=new HashMap<>();Map<String,AiCompactDetails.Source> sizes=new HashMap<>();Map<String,Integer> widths=new HashMap<>();Map<String,String> meta=new HashMap<>();for(List<String> row:oldTables.get("Metadata"))meta.put(row.get(0),row.get(1));
        for(Map.Entry<String,List<List<String>>> e:oldTables.entrySet()){direct.put(e.getKey(),AiCompactDetailsTest.memory(e.getValue()));sizes.put(e.getKey(),new AiCompactDetails.Source(e.getValue().size(),AiStagePlan.tableDigest(e.getValue())));widths.put(e.getKey(),e.getValue().get(0).size());}
        AiCompactBundleTest.Book book=new AiCompactBundleTest.Book(state,Collections.singletonMap("base",AiCompactDetailsTest.memory(base)),direct,sizes,widths,meta.get("membership_sha256"),meta.get("roster_sha256"));sheet.installCompactPrior(book);
        File dir=new File(context.getNoBackupFilesDir(),"compact-native-foreground-fixture");assertTrue(dir.mkdir()||dir.isDirectory());
        File recovery=new File(dir,"plan.bin"),journal=new File(dir,"journal.json");
        try(AiStageSheetsBackend.CompactWriteSession reader=transport.compactForegroundFixture(dir,901,oldCheckpoint,scope)){
            reader.verifySource(20,oldSource);AiCompactBundle.Result prior=AiCompactBundle.verify(book.pointer,reader);
            R80BulkIndex current=sheet.seedCompactSource(R80BulkIndexTest.snapshot(1796710001000L,"151",2),21);byte[] checkpoint=current.encodeCheckpoint(tracker);String source=AiStageJson.digest(checkpoint);
            Map<String,List<List<String>>> next=AiInventorySnapshot.verifiedTables(current);List<List<String>> target=next.get("Unit details");String targetSha=AiStagePlan.tableDigest(target);
            Map<AiCompactBundle.Grid,AiCompactDetails.Rows> staged=new HashMap<>();List<Object> manifest=new ArrayList<>();long other=0;int id=20000;Map<String,String> nm=new HashMap<>();for(List<String> row:next.get("Metadata"))nm.put(row.get(0),row.get(1));
            for(Object value:(List<?>)book.pointer.get("tables")){Map<?,?> ref=(Map<?,?>)value;String name=(String)ref.get("name");if(name.equals("Unit details")){manifest.add(AiCompactBundleTest.obj("name",name,"rows",target.size(),"cols",6,"sha256",targetSha,"storage","compact"));continue;}
                List<List<String>> rows=next.get(name);String digest=AiStagePlan.tableDigest(rows);if(digest.equals(ref.get("sha256"))){manifest.add(ref);continue;}
                AiCompactBundle.Grid g=new AiCompactBundle.Grid(id++,rows.size(),rows.get(0).size(),"stage:next");staged.put(g,AiCompactDetailsTest.memory(rows));other+=(long)g.rows*g.cols;Map<String,Object> entry=AiCompactBundleTest.entry(g,digest);entry.put("name",name);manifest.add(entry);
            }
            try(AiStageSheetsBackend.CompactWriteSession changed=transport.compactForegroundFixture(dir,901,checkpoint,scope)){
                AiCompactBundle.Observation observed=changed.inspect();String parent=AiStageJson.digest(observed.pointer.getBytes(StandardCharsets.UTF_8));AiCompactDetails.Rows targetRows=AiCompactDetailsTest.memory(target);
                AiCompactDetails.Planned planned=prior.plan(targetRows,target.size(),targetSha,"p1",parent,source,21,other);assertTrue(planned.patchRows>0);
                try(AiCompactSpool patch=AiCompactPatch.emit(dir,planned,targetRows,prior.details.sources,"p1")){
                    AiCompactBundle.Grid pg=new AiCompactBundle.Grid(id++,planned.patchRows,6,"stage:next");staged.put(pg,patch);List<List<String>> ix=new ArrayList<>(),ds=new ArrayList<>();ix.add(AiCompactBundle.INDEX);ds.add(AiCompactBundle.DESCRIPTORS);
                    for(AiCompactDetails.Span sp:planned.state.spans)ix.add(Arrays.asList(sp.source,Integer.toString(sp.start),Integer.toString(sp.count),sp.sha));
                    int oldDesc=(Integer)((Map<?,?>)((Map<?,?>)book.pointer.get("overlay")).get("descriptors")).get("sheetId");book.data.get(oldDesc).read(1,1,ds::add);ds.add(Arrays.asList("p1",Integer.toString(pg.id),pg.owner,planned.state.sources.get("p1").sha));
                    AiCompactBundle.Grid ig=new AiCompactBundle.Grid(id++,ix.size(),4,"stage:next"),dg=new AiCompactBundle.Grid(id++,ds.size(),4,"stage:next");staged.put(ig,AiCompactDetailsTest.memory(ix));staged.put(dg,AiCompactDetailsTest.memory(ds));assertTrue(staged.size()<=8);
                    Map<String,Object> candidate=AiCompactBundleTest.obj("schema",AiCompactBundle.VERSION,"generation","next","proof_scope","OFFLINE_SYNTHETIC_ONLY","source_revision",21,"source_sha256",source,"membership_sha256",nm.get("membership_sha256"),"roster_sha256",nm.get("roster_sha256"),"tables",manifest,"overlay",AiCompactBundleTest.obj("parent_pointer_sha256",parent,"state_sha256",planned.state.receipt(),"allocated",planned.state.allocated,"index",AiCompactBundleTest.entry(ig,AiStagePlan.tableDigest(ix)),"descriptors",AiCompactBundleTest.entry(dg,AiStagePlan.tableDigest(ds))));
                    AiCompactPublication.Plan plan=new AiCompactPublication.Plan(prior,observed,candidate,staged);
                    sheet.expectCompactPublication(candidate);sheet.foregroundFault("lost allocation");assertThrows(IOException.class,()->AiForegroundStage.compactFixturePublish(sheet.transport(),tracker,scope,checkpoint,recovery,journal,plan));
                    assertEquals(1,sheet.aiAllocations());assertEquals(observed.pointer,sheet.foregroundPointer());assertTrue(new AiStageFileJournal(journal).load().pending);
                }
            }
            sheet.foregroundFault("coalesced write");AiForegroundStage.compactFixturePublish(sheet.transport(),tracker,scope,checkpoint,recovery,journal,null);
            assertEquals(1,sheet.aiAllocations());assertEquals(1,sheet.aiPointerWrites());assertFalse(new AiStageFileJournal(journal).load().pending);int writes=sheet.writes();
            AiForegroundStage.compactFixturePublish(sheet.transport(),tracker,scope,checkpoint,recovery,journal,null);assertEquals(writes,sheet.writes());
            assertThrows(IOException.class,()->sheet.transport().verifyAiDestination()); // legacy reader refuses v3
            Log.i("BF-Sync-Benchmark","compact-foreground-source-proof native_gets="+sheet.reads()+" native_posts="+sheet.writes()+" allocation="+sheet.aiAllocations());
        }finally{for(File f:dir.listFiles())assertTrue(f.delete());assertTrue(dir.delete());}
    }
    static void seedSegmentedProcessRestart(Context context)throws Exception{
        File root=new File(context.getNoBackupFilesDir(),"segmented-process-restart-fixture");assertTrue(root.mkdir());
        try(FileOutputStream out=new FileOutputStream(new File(root,"pid"))){out.write(Integer.toString(android.os.Process.myPid()).getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
        AiSegmentedPublicationTest.restart(root,true,AiStageFileJournal::new);
    }
    static void recoverSegmentedProcessRestart(Context context)throws Exception{
        File root=new File(context.getNoBackupFilesDir(),"segmented-process-restart-fixture");
        assertNotEquals(Integer.toString(android.os.Process.myPid()),new String(readFile(new File(root,"pid")),StandardCharsets.UTF_8));
        AiSegmentedPublicationTest.restart(root,false,AiStageFileJournal::new);
        for(String name:Arrays.asList("allocation","batch","pointer")){File dir=new File(root,name);for(File file:dir.listFiles())assertTrue(file.delete());assertTrue(dir.delete());}
        assertTrue(new File(root,"pid").delete());assertTrue(root.delete());
        Log.i("BF-Sync-Benchmark","segmented forced process restart allocation, batch and pointer recovery PASS");
    }

    static void seedPackedProcessRestart(Context context)throws Exception{
        File root=new File(context.getNoBackupFilesDir(),"packed-process-restart-fixture");assertTrue(root.mkdir());
        try(FileOutputStream out=new FileOutputStream(new File(root,"pid"))){out.write(Integer.toString(android.os.Process.myPid()).getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
        AiPackedBatchTest.seedRestart(root,AiStageFileJournal::new);
    }
    static void recoverPackedProcessRestart(Context context)throws Exception{
        File root=new File(context.getNoBackupFilesDir(),"packed-process-restart-fixture");
        assertNotEquals(Integer.toString(android.os.Process.myPid()),new String(readFile(new File(root,"pid")),StandardCharsets.UTF_8));
        AiPackedBatchTest.recoverRestart(root,AiStageFileJournal::new);
        for(String name:Arrays.asList("allocation","batch","pointer")){File dir=new File(root,name);for(File file:dir.listFiles())assertTrue(file.delete());assertTrue(dir.delete());}
        assertTrue(new File(root,"pid").delete());assertTrue(root.delete());
        Log.i("BF-Sync-Benchmark","packed forced process restart allocation, batch and pointer recovery PASS");
    }

    static void seedCompactProcessRestart(Context context)throws Exception{
        File root=new File(context.getNoBackupFilesDir(),"compact-process-restart-fixture");assertTrue(root.mkdir());
        try(FileOutputStream out=new FileOutputStream(new File(root,"pid"))){out.write(Integer.toString(android.os.Process.myPid()).getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
        for(boolean pointer:new boolean[]{false,true})try(AiCompactPublicationTest.Fixture f=new AiCompactPublicationTest.Fixture(3,root)){
            File d=new File(root,pointer?"pointer":"allocation");assertTrue(d.mkdir());File plan=new File(d,"plan.bin"),journal=new File(d,"journal.json");
            f.remote.revisionStep=0;f.remote.failAt=pointer?f.plan.total()-1:0;f.remote.committed=true;
            assertThrows(IOException.class,()->AiCompactRecovery.startObserved(plan,f.plan,f.remote,new AiStageFileJournal(journal)));
            assertTrue(new AiStageFileJournal(journal).load().pending);AiCompactPublicationTest.saveRemote(f.remote,new File(d,"mock-server.bin"));
        }
    }
    static void recoverCompactProcessRestart(Context context)throws Exception{
        File root=new File(context.getNoBackupFilesDir(),"compact-process-restart-fixture");
        assertNotEquals(Integer.toString(android.os.Process.myPid()),new String(readFile(new File(root,"pid")),StandardCharsets.UTF_8));
        for(String name:Arrays.asList("allocation","pointer"))try(AiCompactPublicationTest.Fixture f=new AiCompactPublicationTest.Fixture(3,root)){
            File d=new File(root,name);File plan=new File(d,"plan.bin"),journal=new File(d,"journal.json");
            AiCompactPublicationTest.restoreRemote(f.remote,new File(d,"mock-server.bin"));f.remote.revisionStep=0;f.patch.close();
            AiCompactRecovery.resumeObserved(plan,f.remote,new AiStageFileJournal(journal));assertEquals(1,f.remote.alloc);assertEquals(f.plan.total()-1,f.remote.writes);assertEquals(f.plan.pointer,f.remote.pointer);assertFalse(new AiStageFileJournal(journal).load().pending);
            for(File file:d.listFiles())assertTrue(file.delete());assertTrue(d.delete());
        }
        assertTrue(new File(root,"pid").delete());assertTrue(root.delete());Log.i("BF-Sync-Benchmark","compact forced process restart allocation and pointer recovery PASS");
    }

    static void runCompactWriter(Context context)throws Exception {
        try(AiCompactPublicationTest.Fixture f=new AiCompactPublicationTest.Fixture(164277,context.getNoBackupFilesDir())){
            AiCompactPublicationTest.Remote r=f.remote;String tracker=GoogleSheetsTransport.STAGED_TEST_WORKBOOK;
            int[] pages={0},metadata={0},raw={0};
            AiStageSheetsBackend backend=new AiStageSheetsBackend(tracker,r.source,new AiStageSheetsBackend.Sheets(){
                public long revision(){return r.revision;}
                public JSONObject metadata()throws IOException{
                    metadata[0]++;try{
                        JSONArray tabs=new JSONArray();for(AiCompactBundle.Grid g:r.grids.values()){
                            JSONObject props=new JSONObject().put("sheetId",g.id).put("title","Fixture "+g.id).put("sheetType","GRID").put("gridProperties",new JSONObject().put("rowCount",g.rows).put("columnCount",g.cols));
                            JSONArray owner=new JSONArray();if(!g.owner.equals("manual"))owner.put(new JSONObject().put("metadataKey",AiStageSheetsBackend.OWNER_KEY).put("metadataValue",g.owner).put("location",new JSONObject().put("sheetId",g.id)));
                            tabs.put(new JSONObject().put("properties",props).put("developerMetadata",owner));
                        }return new JSONObject().put("spreadsheetId",tracker).put("sheets",tabs);
                    }catch(org.json.JSONException e){throw new IOException(e);}
                }
                public JSONObject read(String range)throws IOException{throw new IOException("unexpected object decoder");}
                public List<List<List<String>>> readLiteralRanges(List<String> ranges,List<R115LiteralStream.AiRange> specs)throws IOException{
                    pages[0]++;assertEquals(1,specs.size());R115LiteralStream.AiRange spec=specs.get(0);List<List<String>> rows=new ArrayList<>();r.rows(spec.sheet).read(spec.start,spec.count,rows::add);return Collections.singletonList(rows);
                }
                public void write(byte[] bytes)throws IOException{
                    raw[0]++;try{
                        JSONObject doc=new JSONObject(new String(bytes,StandardCharsets.UTF_8));assertEquals("RAW",doc.getString("valueInputOption"));JSONArray data=doc.getJSONArray("data");assertEquals(1,data.length());JSONObject item=data.getJSONObject(0),range=item.getJSONObject("dataFilter").getJSONObject("gridRange");JSONArray values=item.getJSONArray("values");List<List<String>> rows=new ArrayList<>();
                        for(int i=0;i<values.length();i++){JSONArray row=values.getJSONArray(i);List<String> cells=new ArrayList<>();for(int j=0;j<row.length();j++){Object v=row.get(j);assertTrue(v instanceof String);cells.add((String)v);}rows.add(cells);}
                        AiStagePlan.Chunk chunk=AiStagePlan.compactChunk(range.getInt("sheetId"),range.getInt("startRowIndex"),range.getInt("endColumnIndex"),rows);assertArrayEquals(bytes,chunk.rawBytes());r.write(chunk);
                    }catch(org.json.JSONException e){throw new IOException(e);}
                }
            },false);
            File journalFile=new File(f.dir,"android-compact-journal.json"), recoveryFile=new File(f.dir,"android-compact-recovery.bin");long start=SystemClock.elapsedRealtime();
            r.failAt=0;r.committed=true;
            try(AiStageSheetsBackend.CompactWriteSession session=backend.compactSyntheticWriter(f.dir,99,r::allocate,r::verifySource)){
                assertThrows(IOException.class,()->AiCompactRecovery.start(recoveryFile,f.plan,session,new AiStageFileJournal(journalFile)));
            }
            assertEquals(1,r.alloc);assertEquals(f.plan.base.pointer,r.pointer);assertTrue(new AiStageFileJournal(journalFile).load().pending);assertTrue(recoveryFile.isFile());f.patch.close();
            r.failAt=f.plan.total()-1;r.committed=true;
            try(AiStageSheetsBackend.CompactWriteSession session=backend.compactSyntheticWriter(f.dir,99,r::allocate,r::verifySource)){
                assertThrows(IOException.class,()->AiCompactRecovery.resume(recoveryFile,session,new AiStageFileJournal(journalFile)));
            }
            assertEquals(f.plan.pointer,r.pointer);assertTrue(new AiStageFileJournal(journalFile).load().pending);
            try(AiStageSheetsBackend.CompactWriteSession session=backend.compactSyntheticWriter(f.dir,99,r::allocate,r::verifySource)){
                AiCompactRecovery.resume(recoveryFile,session,new AiStageFileJournal(journalFile));
            }
            assertEquals(1,r.alloc);assertEquals(f.plan.total()-1,r.writes);assertEquals(r.writes,raw[0]);assertFalse(new AiStageFileJournal(journalFile).load().pending);assertEquals(f.plan.total(),new AiStageFileJournal(journalFile).load().next);
            Debug.MemoryInfo info=new Debug.MemoryInfo();Debug.getMemoryInfo(info);
            Log.i("BF-Sync-Benchmark","compact-writer-durable-synthetic rows=164277 recovery_bytes="+recoveryFile.length()+" allocation="+r.alloc+" raw_writes="+raw[0]+" literal_callbacks="+pages[0]+" metadata_callbacks="+metadata[0]+" elapsed_ms="+(SystemClock.elapsedRealtime()-start)+" app_pss_kib="+info.getTotalPss());
        }
    }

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

package com.hmoobgod.bfrevivedsync;

import android.content.Context;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import static com.hmoobgod.bfrevivedsync.AiStageJson.require;

/** Publishes a proven ledger snapshot. The caller holds the foreground storage lock. */
final class AiForegroundStage {
    private static final int INTENT_LIMIT = 1_000_000;
    private final Context context;
    private final GoogleSheetsTransport transport;
    private final ProvisionalCheckpointFile intentFile, sourceFile, receiptFile, indexFile;
    private final AiStageFileJournal journal;
    private final String tracker, scope;

    static String pendingScope(Context context, String tracker) throws IOException {
        byte[] saved = ProvisionalCheckpointFile.aiStageIntent(context, INTENT_LIMIT).read();
        String segmented=TrackerBinding.PRIVATE_ACCEPTANCE?AiSegmentedForeground.pendingScope(context,tracker):null;
        require(saved==null||segmented==null,"Conflicting pending AI publication formats");
        if (saved == null) return segmented;
        Intent intent = Intent.decode(saved);
        require(tracker.equals(intent.tracker) && R74BulkDelta.validScope(intent.scope), "AI publication is not approved");
        return intent.scope;
    }

    static void clearPrivateState(Context context) throws IOException {
        ProvisionalCheckpointFile.aiStageIntent(context, INTENT_LIMIT).delete();
        ProvisionalCheckpointFile.aiStageSource(context).delete();
        ProvisionalCheckpointFile.aiStageReceipt(context).delete();
        AiStageFileJournal.foregroundJournal(context).clear();
        if(TrackerBinding.PRIVATE_ACCEPTANCE)AiSegmentedForeground.clearPrivateState(context);
    }

    AiForegroundStage(Context context, GoogleSheetsTransport transport, String tracker, String scope) {
        this.context = context.getApplicationContext();
        this.transport = transport;
        this.tracker = tracker;
        this.scope = scope;
        intentFile = ProvisionalCheckpointFile.aiStageIntent(context, INTENT_LIMIT);
        sourceFile = ProvisionalCheckpointFile.aiStageSource(context);
        receiptFile = ProvisionalCheckpointFile.aiStageReceipt(context);
        indexFile = ProvisionalCheckpointFile.bulkIndex(context);
        journal = AiStageFileJournal.foregroundJournal(context);
        transport.indexCheckpoint(indexFile);
    }

    /** Synthetic acceptance path only: bind every logical digest to the actual
     * verified ledger snapshot, then use the real foreground transport. The
     * production entry points intentionally remain on V95's legacy format. */
    static void compactFixturePublish(GoogleSheetsTransport transport,String tracker,String scope,byte[] checkpoint,
            java.io.File recovery,java.io.File journalFile,AiCompactPublication.Plan plan)throws IOException{
        require(TrackerBinding.PRIVATE_ACCEPTANCE&&"BFRevivedAcceptanceFixture".equals(tracker)&&transport.targets(tracker),"compact fixture binding");
        AiStageFileJournal journal=new AiStageFileJournal(journalFile);
        AiStagedPublisher.Progress progress=journal.load();
        if(progress!=null)plan=AiCompactRecovery.load(recovery,progress,true);
        require(plan!=null&&checkpoint!=null&&AiStageJson.digest(checkpoint).equals(plan.base.source),"compact source binding");
        int pointer=plan.pointerChunk.sheet;
        try(AiStageSheetsBackend.CompactWriteSession session=transport.compactForegroundFixture(recovery.getAbsoluteFile().getParentFile(),pointer,checkpoint,scope,plan.candidate)){
            if(progress==null)AiCompactRecovery.startObserved(recovery,plan,session,journal);
            else AiCompactPublication.publishObserved(plan,session,journal);
        }
    }

    // Build logical source proof in a separate stack frame; the decoded index
    // is shared with the guarded fixture transport rather than rebuilt.
    static void verifyCompactLogicalSource(R80BulkIndex index,Map<?,?> candidate)throws IOException{
        require(index.version()==((Number)candidate.get("source_revision")).longValue(),"compact source revision");
        Map<String,List<List<String>>> tables=AiInventorySnapshot.compactSourceTables(index,candidate);
        Map<String,String> meta=new HashMap<>();for(List<String> row:tables.get("Metadata"))meta.put(row.get(0),row.get(1));
        require(meta.get("membership_sha256").equals(candidate.get("membership_sha256"))&&meta.get("roster_sha256").equals(candidate.get("roster_sha256")),"compact membership source");
        Set<String> seen=new HashSet<>();for(Object value:(List<?>)candidate.get("tables")){
            Map<?,?> ref=(Map<?,?>)value;String name=(String)ref.get("name");List<List<String>> rows=tables.get(name);
            require(rows!=null&&seen.add(name)&&((Number)ref.get("rows")).longValue()==rows.size()&&((Number)ref.get("cols")).longValue()==rows.get(0).size()&&AiStagePlan.tableDigest(rows).equals(ref.get("sha256")),"compact logical source mismatch");
        }
        require(seen.equals(tables.keySet()),"compact source table coverage");
    }

    boolean resume() throws IOException {
        try {
            if(transport.segmentedLifecycleFixture()){
                require(intentFile.read()==null,"Legacy AI publication pending");
                return new AiSegmentedForeground(context,transport,tracker,scope).resume();
            }
            require(!TrackerBinding.PRIVATE_ACCEPTANCE||AiSegmentedForeground.pendingScope(context,tracker)==null,"Segmented publication requires its authorized lifecycle");
            return resumeSaved();
        } catch (IOException e) {
            throw AiStagedPublisher.during("saved publication recovery", e);
        }
    }

    private boolean resumeSaved() throws IOException {
        byte[] bytes = intentFile.read();
        if (bytes == null) return false;
        Intent intent = Intent.decode(bytes);
        require(tracker.equals(intent.tracker) && scope.equals(intent.scope), "AI publication belongs to another account");
        byte[] snapshot = sourceFile.read();
        require(snapshot != null && AiStageJson.digest(snapshot).equals(intent.source), "Pending AI snapshot differs");
        R80BulkIndex index = R80BulkIndex.decodeLocalCheckpoint(snapshot, tracker, scope);
        require(index.version() == intent.revision, "AI source revision differs");
        publish(intent, intent.ledgerAnchor?AiInventorySnapshot.foregroundTables(index):AiInventorySnapshot.verifiedTables(index), index);
        return true;
    }

    String publishLatest() throws IOException {
        try {
            if(transport.segmentedLifecycleFixture()){
                require(intentFile.read()==null,"Legacy AI publication pending");
                return new AiSegmentedForeground(context,transport,tracker,scope).publishLatest();
            }
            require(!TrackerBinding.PRIVATE_ACCEPTANCE||AiSegmentedForeground.pendingScope(context,tracker)==null,"Segmented publication requires its authorized lifecycle");
            return publishVerifiedSnapshot();
        } catch (IOException e) {
            throw AiStagedPublisher.during("verified source and plan", e);
        }
    }

    /** A saved receipt can select the read-only path. Sheets still proves every managed cell. */
    boolean verifyCachedUnchanged(ProvisionalUnitSnapshot capture, R79BulkUpload.Progress progress) throws IOException {
        if(transport.segmentedLifecycleFixture()||(TrackerBinding.PRIVATE_ACCEPTANCE&&AiSegmentedForeground.pendingScope(context,tracker)!=null))return false; // pending work must reconcile first
        if (!transport.usesObservedRevisions() || !R74BulkDelta.eligible(capture)) return false;
        if (transport.hasPendingAppendReceipt() || intentFile.read() != null || transport.hasPendingProjection()) {
            transport.observedCacheStatus("pending work requires full reconciliation");
            return false;
        }
        String source;
        R80BulkIndex index;
        try {
            byte[] snapshot = indexFile.read();
            if (snapshot == null || receiptFile.read() == null) {
                transport.observedCacheStatus("no complete publication receipt");
                return false;
            }
            index = R80BulkIndex.decodeLocalCheckpoint(snapshot, tracker, scope);
            source = AiStageJson.digest(snapshot);
        } catch (IOException | RuntimeException rejected) {
            transport.observedCacheStatus("local checkpoint rejected");
            return false;
        }
        String audit;
        try {
            audit = index.unchangedAudit(capture);
        } catch (IOException rejected) {
            // A local cache alone cannot establish a current remote conflict.
            // The fresh literal ledger must independently confirm or reject it.
            transport.observedCacheStatus("local history cannot admit captured fields");
            return false;
        }
        if (audit == null) {
            transport.observedCacheStatus("captured delta requires full reconciliation");
            return false;
        }
        AiStageSheetsBackend backend = transport.cachedUnchangedBackend(source, index);
        try {
            Planning planning = stablePlanning(backend, 1);
            AiStagedPublisher.Inspection observed = planning.observed;
            int pointer = planning.pointer;
            String oldPointer = planning.oldPointer;
            if (!R94Reconcile.canVerifySavedReceipt(index.version(), observed.revision) || oldPointer.isEmpty()
                    || !matchesReceipt(oldPointer, index.version(), source)) {
                transport.observedCacheStatus("publication receipt missing, changed, or revision regressed");
                return false;
            }
            if (!verifyCachedAfterSource(index, source, backend, observed, pointer, oldPointer)) {
                transport.observedCacheStatus("table manifest changed");
                return false;
            }
            transport.unchangedChangeAudit();
            progress.unchanged();
            progress.audit(audit + "\nSpreadsheet roster: unchanged; exact readback verified.");
            transport.observedCacheStatus("hit disk after complete literal verification");
            return true;
        } catch (IOException e) {
            transport.observedCacheStatus("fresh exact proof failed");
            throw AiStagedPublisher.during("unchanged publication verification", e);
        }
    }

    private String publishVerifiedSnapshot() throws IOException {
        byte[] snapshot = indexFile.read();
        require(snapshot != null, "Verified ledger snapshot is unavailable");
        R80BulkIndex index = R80BulkIndex.decodeLocalCheckpoint(snapshot, tracker, scope);
        long revision = index.version();
        String source = AiStageJson.digest(snapshot);
        AiStageSheetsBackend backend = transport.foregroundStageBackend(source, index);
        boolean observedRevisions = transport.usesObservedRevisions();
        Planning planning = observedRevisions ? stablePlanning(backend, revision) : strictPlanning(backend);
        AiStagedPublisher.Inspection observed = planning.observed;
        require(observedRevisions ? observed.revision >= revision : observed.revision == revision,
            "Ledger revision changed before AI publication");
        int pointer = planning.pointer;
        String oldPointer = planning.oldPointer;
        if (!observedRevisions && matchesReceipt(oldPointer, revision, source)) return "AI tables unchanged and verified.";
        Map<String, List<List<String>>> tables = AiInventorySnapshot.foregroundTables(index);
        Map<String, AiStagePlan.ActiveTable> prior = AiStagePlan.active(oldPointer, observed.grids);
        if (verifyUnchanged(index, tables, prior, revision, source, backend, observed, pointer, oldPointer))
            return "AI tables unchanged and verified.";

        if (observedRevisions && oldPointer.isEmpty()) {
            for (AiStagePlan.Grid grid : observed.grids)
                require(!grid.owner.startsWith("stage:"), "Existing AI grids require their saved publication intent");
        }

        Map<String, Integer> targets = new HashMap<>();
        List<AiStagePlan.Grid> additions = new ArrayList<>();
        List<AiStagePlan.Grid> layout = new ArrayList<>(observed.grids);
        Set<Integer> occupied = new HashSet<>();
        for (AiStagePlan.Grid grid : layout) occupied.add(grid.id);
        String generation = "fg-" + revision + "-" + source.substring(0, 12);
        int sheet = 20_000;
        for (String name : changed(tables, prior)) {
            while (occupied.contains(sheet)) sheet++;
            List<List<String>> rows = tables.get(name);
            AiStagePlan.Grid grid = new AiStagePlan.Grid(sheet++, rows.size(), rows.get(0).size(), "stage:" + generation);
            targets.put(name, grid.id);
            additions.add(grid);
            layout.add(grid);
        }
        // Fail before creating a journal or allocating any grid. Include exact
        // current and proposed cell budgets without exposing account values.
        long allocated=0, added=0;
        for (AiStagePlan.Grid grid : observed.grids)
            allocated=AiWorkbookCapacity.addGrid(allocated,grid.rows,grid.cols);
        for (AiStagePlan.Grid grid : additions)
            added=AiWorkbookCapacity.addGrid(added,grid.rows,grid.cols);
        // The parsed prior pointer may retain grids across generations. Never
        // infer inactivity from the generation name or from numeric IDs alone.
        // This is a diagnostic only; no capacity discount or cleanup is applied.
        if (prior.size()==8) {
            Set<Integer> activeIds=new HashSet<>();
            for (AiStagePlan.ActiveTable table : prior.values()) activeIds.add(table.grid.id);
            long inactive=0;
            int inactiveGrids=0;
            for (AiStagePlan.Grid grid : observed.grids) {
                if (grid.owner.startsWith("stage:")&&!activeIds.contains(grid.id)) {
                    inactive=AiWorkbookCapacity.addGrid(inactive,grid.rows,grid.cols);
                    inactiveGrids++;
                }
            }
            AiWorkbookCapacity.requireWithInactive(allocated,added,inactive,inactiveGrids);
        } else AiWorkbookCapacity.require(allocated,added);
        Intent intent = new Intent(tracker, scope, source, revision, generation, pointer, oldPointer,
            AiStagePlan.sortedGrids(layout), targets, true);
        // Validate the full allocation and publication before sending any new sheet request.
        AiStagePlan plan = intent.plan(tables);
        journal.clear();
        sourceFile.write(snapshot);
        intentFile.write(intent.encode());
        if (transport.usesLiveForegroundAi()) {
            try {
                AiBackgroundPublication.schedule(context, tracker);
            } catch (RuntimeException unavailable) {
                // The foreground sync can continue if its optional WorkManager retry is unavailable.
            }
        }
        apply(intent, plan, backend, observed, additions, index);
        return "All eight AI tables verified.";
    }

    private boolean verifyCachedAfterSource(R80BulkIndex index, String source, AiStageSheetsBackend backend,
            AiStagedPublisher.Inspection observed, int pointer, String oldPointer) throws IOException {
        Map<String, AiStagePlan.ActiveTable> prior = AiStagePlan.active(oldPointer, observed.grids);
        if (prior.isEmpty()) return false;
        long previousRevision = sourceRevision(oldPointer);
        long verified = AiStagedPublisher.verifyUnchangedDeferred(observed, backend, () -> {
            Map<String, List<List<String>>> tables = AiInventorySnapshot.foregroundTables(index);
            Map<String, List<List<String>>> comparable = previousRevision == index.version()
                ? tables : metadataAt(tables, previousRevision);
            if (!changed(comparable, prior).isEmpty()) return null;
            return AiStagePlan.foregroundReadback(comparable, observed.grids, pointer, oldPointer,
                "check-" + index.version(), source, previousRevision, observed.revision);
        });
        if (verified == 0) return false;
        retainUnchanged(index, source, oldPointer, verified);
        return true;
    }

    private boolean verifyUnchanged(R80BulkIndex index, Map<String, List<List<String>>> tables, Map<String, AiStagePlan.ActiveTable> prior,
            long revision, String source, AiStageSheetsBackend backend, AiStagedPublisher.Inspection observed,
            int pointer, String oldPointer) throws IOException {
        if (prior.isEmpty()) return false;
        // The published metadata keeps the source revision verified by that generation.
        long previousRevision = sourceRevision(oldPointer);
        Map<String, List<List<String>>> comparable = previousRevision == revision ? tables : metadataAt(tables, previousRevision);
        if (!changed(comparable, prior).isEmpty()) return false;
        AiStagePlan same = AiStagePlan.foregroundReadback(comparable, observed.grids,
            pointer, oldPointer, "check-" + revision, source, previousRevision, observed.revision);
        long verified = observed.revision;
        if (transport.usesObservedRevisions()) verified = AiStagedPublisher.verifyUnchangedObserved(same, backend);
        else AiStagedPublisher.verifyUnchanged(same, backend);
        retainUnchanged(index, source, oldPointer, verified);
        return true;
    }

    private void retainUnchanged(R80BulkIndex index, String source, String oldPointer, long verified) throws IOException {
        // A successful exact proof may finish at a newer Drive revision. Bind
        // the receipt to the bytes actually persisted at that revision, not the
        // old checkpoint digest. Failure to refresh is only a cache miss.
        if (verified == index.version()) saveReceipt(oldPointer, verified, source);
        else {
            String retained = transport.retainAfterAi(index, verified);
            if (!retained.isEmpty()) saveReceipt(oldPointer, verified, retained);
        }
        transport.bindChanges(index,oldPointer,verified);
    }

    private void publish(Intent intent, Map<String, List<List<String>>> tables, R80BulkIndex index) throws IOException {
        AiStagePlan plan = intent.plan(tables);
        AiStageSheetsBackend backend = transport.foregroundStageBackend(intent.source, index);
        AiStagedPublisher.Inspection observed = backend.inspect();
        List<AiStagePlan.Grid> additions = new ArrayList<>();
        for (AiStagePlan.Grid grid : intent.layout) if (intent.targets.containsValue(grid.id)) additions.add(grid);
        apply(intent, plan, backend, observed, additions, index);
    }

    private void apply(Intent intent, AiStagePlan plan, AiStageSheetsBackend backend,
            AiStagedPublisher.Inspection observed, List<AiStagePlan.Grid> additions, R80BulkIndex index) throws IOException {
        boolean observedRevisions = transport.usesObservedRevisions();
        try {
            List<AiStagePlan.Grid> before = new ArrayList<>(intent.layout);
            before.removeAll(additions);
            boolean needsAllocation = observedRevisions ? !intent.layout.equals(observed.grids) : observed.revision == intent.revision;
            if (needsAllocation) {
                boolean allocate;
                if (observedRevisions) {
                    allocate = R112StableRead.prove(Math.max(intent.revision, observed.revision),
                        backend::observedRevision, at -> {
                            AiStagedPublisher.Inspection fresh = backend.inspectFresh();
                            R112StableRead.sameRevision(at, fresh.revision);
                            // A previous allocation may have committed despite its lost response.
                            // The publisher will independently prove this exact complete layout.
                            if (intent.layout.equals(fresh.grids)) return false;
                            require(journal.load() == null && before.equals(fresh.grids), "AI allocation base changed");
                            require(intent.oldPointer.equals(backend.pointer(intent.pointer)), "AI allocation base changed");
                            backend.verifySource(at);
                            return true;
                        });
                } else {
                    require(journal.load() == null && before.equals(observed.grids), "AI allocation base changed");
                    require(intent.oldPointer.equals(backend.pointer(intent.pointer))
                        && backend.inspect().revision == observed.revision, "AI allocation base changed");
                    allocate = true;
                }
                // One POST after a stable read-only preflight. Uncertain outcomes
                // are reconciled via the durable intent, never reposted here.
                if (allocate) transport.createAiStageGrids(additions);
            }
        } catch (IOException e) {
            throw AiStagedPublisher.during("grid allocation and ownership", e);
        }
        AiStagedPublisher.Receipt receipt = observedRevisions
            ? AiStagedPublisher.publishObserved(plan, backend, journal) : AiStagedPublisher.publish(plan, backend, journal);
        String checkpoint = transport.retainAfterAi(index, receipt.revision);
        if (!checkpoint.isEmpty()) saveReceipt(plan.pointer.rows.get(0).get(0), receipt.revision, checkpoint);
        transport.bindChanges(index,plan.pointer.rows.get(0).get(0),receipt.revision);
        intentFile.delete();
        try { sourceFile.delete(); } catch (IOException ignored) { /* pending intent is already retired */ }
    }

    static final class Planning {
        final AiStagedPublisher.Inspection observed;
        final int pointer;
        final String oldPointer;
        Planning(AiStagedPublisher.Inspection observed,int pointer,String oldPointer) {
            this.observed=observed;this.pointer=pointer;this.oldPointer=oldPointer;
        }
    }
    static Planning stablePlanning(AiStageSheetsBackend backend,long minimum)throws IOException {
        return R112StableRead.prove(minimum,backend::observedRevision,at -> {
            AiStagedPublisher.Inspection observed=backend.inspectFresh();
            R112StableRead.sameRevision(at,observed.revision);
            int pointer=pointerId(observed.grids);
            String old=backend.pointer(pointer);
            AiStagePlan.active(old,observed.grids);
            return new Planning(observed,pointer,old);
        });
    }
    private static Planning strictPlanning(AiStageSheetsBackend backend)throws IOException {
        AiStagedPublisher.Inspection observed=backend.inspect();
        int pointer=pointerId(observed.grids);
        String old=backend.pointer(pointer);
        require(backend.inspect().revision==observed.revision,"AI pointer changed during planning");
        return new Planning(observed,pointer,old);
    }

    private static List<String> changed(Map<String, List<List<String>>> tables, Map<String, AiStagePlan.ActiveTable> prior) {
        List<String> names = new ArrayList<>();
        for (String name : AiStagePlan.NAMES) {
            AiStagePlan.ActiveTable previous = prior.get(name);
            List<List<String>> rows = tables.get(name);
            if (previous == null || previous.grid.rows != rows.size() || previous.grid.cols != rows.get(0).size()
                || !previous.sha256.equals(AiStagePlan.tableDigest(rows))) names.add(name);
        }
        return names;
    }

    static int pointerId(List<AiStagePlan.Grid> grids) throws IOException {
        int id = -1;
        for (AiStagePlan.Grid grid : grids) {
            if (!"pointer".equals(grid.owner)) continue;
            require(id < 0 && grid.rows == 1 && grid.cols == 1, "Invalid AI publication pointer");
            id = grid.id;
        }
        require(id >= 0, "Managed AI pointer is missing");
        return id;
    }

    private static long sourceRevision(String pointer) throws IOException {
        try {
            long value = new JSONObject(pointer).getLong("source_revision");
            require(value > 0, "AI pointer source revision is missing");
            return value;
        } catch (JSONException e) {
            throw new IOException("AI pointer is malformed", e);
        }
    }

    static Map<String, List<List<String>>> metadataAt(Map<String, List<List<String>>> tables, long revision) {
        Map<String, List<List<String>>> copy = new HashMap<>(tables);
        List<List<String>> rows = new ArrayList<>();
        for (List<String> row : tables.get("Metadata")) {
            String key = row.get(0);
            if ("ledger_revision".equals(key) || "final_revision".equals(key)) AiTables.row(rows, key, Long.toString(revision));
            else rows.add(row);
        }
        copy.put("Metadata", Collections.unmodifiableList(rows));
        return copy;
    }

    private boolean matchesReceipt(String pointer, long revision, String checkpoint) throws IOException {
        byte[] saved = receiptFile.read();
        return saved != null && new String(saved, StandardCharsets.US_ASCII).equals(receipt(pointer, revision, checkpoint));
    }

    private void saveReceipt(String pointer, long revision, String checkpoint) throws IOException {
        receiptFile.write(receipt(pointer, revision, checkpoint).getBytes(StandardCharsets.US_ASCII));
    }

    private String receipt(String pointer, long revision, String checkpoint) {
        return AiStageJson.digest(AiStageJson.encode(java.util.Arrays.asList(tracker, scope, revision, pointer, checkpoint)));
    }

    private static final class Intent {
        final String tracker, scope, source, generation, oldPointer;
        final long revision;
        final int pointer;
        final List<AiStagePlan.Grid> layout;
        final Map<String, Integer> targets;
        final boolean ledgerAnchor;

        Intent(String tracker, String scope, String source, long revision, String generation, int pointer,
                String oldPointer, List<AiStagePlan.Grid> layout, Map<String, Integer> targets, boolean ledgerAnchor) {
            this.tracker = tracker;
            this.scope = scope;
            this.source = source;
            this.revision = revision;
            this.generation = generation;
            this.pointer = pointer;
            this.oldPointer = oldPointer;
            this.layout = layout;
            this.targets = targets;
            this.ledgerAnchor = ledgerAnchor;
        }

        AiStagePlan plan(Map<String, List<List<String>>> tables) throws IOException {
            return AiStagePlan.foreground(tables, layout, targets, pointer, oldPointer, generation,
                source, revision, revision + 1);
        }

        byte[] encode() throws IOException {
            try {
                JSONArray grids = new JSONArray();
                for (AiStagePlan.Grid grid : layout) {
                    grids.put(new JSONArray().put(grid.id).put(grid.rows).put(grid.cols).put(grid.owner));
                }
                JSONObject value = new JSONObject().put("tracker", tracker).put("scope", scope).put("source", source)
                    .put("revision", revision).put("generation", generation).put("pointer", pointer)
                    .put("old_pointer", oldPointer).put("ledger_anchor",ledgerAnchor).put("layout", grids).put("targets", new JSONObject(targets));
                String body = value.toString();
                return (AiStageJson.digest(body.getBytes(StandardCharsets.UTF_8)) + "\n" + body).getBytes(StandardCharsets.UTF_8);
            } catch (JSONException e) {
                throw new IOException("Unable to save AI publication intent", e);
            }
        }

        static Intent decode(byte[] bytes) throws IOException {
            try {
                String text = new String(bytes, StandardCharsets.UTF_8);
                require(text.length() > 65 && text.charAt(64) == '\n', "AI publication intent is malformed");
                String body = text.substring(65);
                require(text.substring(0, 64).equals(AiStageJson.digest(body.getBytes(StandardCharsets.UTF_8))),
                    "AI publication intent checksum differs");
                JSONObject value = new JSONObject(body);
                JSONArray grids = value.getJSONArray("layout");
                List<AiStagePlan.Grid> layout = new ArrayList<>();
                for (int i = 0; i < grids.length(); i++) {
                    JSONArray row = grids.getJSONArray(i);
                    layout.add(new AiStagePlan.Grid(row.getInt(0), row.getInt(1), row.getInt(2), row.getString(3)));
                }
                JSONObject target = value.getJSONObject("targets");
                Map<String, Integer> targets = new HashMap<>();
                for (java.util.Iterator<String> keys = target.keys(); keys.hasNext();) {
                    String name = keys.next();
                    targets.put(name, target.getInt(name));
                }
                return new Intent(value.getString("tracker"), value.getString("scope"), value.getString("source"),
                    value.getLong("revision"), value.getString("generation"), value.getInt("pointer"),
                    value.getString("old_pointer"), AiStagePlan.sortedGrids(layout), targets, value.optBoolean("ledger_anchor",false));
            } catch (JSONException e) {
                throw new IOException("Invalid AI publication intent", e);
            }
        }
    }
}

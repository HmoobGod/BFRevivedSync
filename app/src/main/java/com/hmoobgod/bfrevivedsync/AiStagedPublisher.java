package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.hmoobgod.bfrevivedsync.AiStageJson.literal;
import static com.hmoobgod.bfrevivedsync.AiStageJson.require;

/** Offline protocol for one exclusive writer. Revisions detect interference and are not locks. */
final class AiStagedPublisher {
    interface Backend {
        Inspection inspect() throws IOException;
        default Inspection inspectFresh() throws IOException { return inspect(); }
        default long observedRevision() throws IOException { return inspect().revision; }
        default void compare(List<AiStagePlan.Chunk> chunks, List<List<List<String>>> expected) throws IOException {
            for (int i = 0; i < chunks.size(); i++)
                require(expected.get(i).equals(read(chunks.get(i))), "literal readback mismatch");
        }
        default void comparePublished(List<AiStagePlan.Chunk> chunks) throws IOException {
            for (AiStagePlan.Chunk chunk : chunks) compare(Collections.singletonList(chunk), Collections.singletonList(chunk.rows));
        }
        default void writeBatch(List<AiStagePlan.Chunk> chunks) throws IOException {
            require(chunks.size() == 1, "Grouped AI writes unavailable");
            write(chunks.get(0));
        }
        default void verifySource(long revision) throws IOException { throw new IOException("AI source proof unavailable"); }

        /** Return a rectangular grid of literal string cells. Reject formulas, notes and other nonliteral data. */
        List<? extends List<?>> read(AiStagePlan.Chunk chunk) throws IOException;

        /** Attempt one RAW write. Only QuotaRejected conveys certainty that the server rejected it. */
        void write(AiStagePlan.Chunk chunk) throws IOException;
    }

    interface Journal {
        Progress load() throws IOException;
        void save(Progress progress) throws IOException;
    }

    static final class Inspection {
        final long revision;
        final String source;
        final List<AiStagePlan.Grid> grids;

        Inspection(long revision, String source, List<AiStagePlan.Grid> grids) {
            this.revision = revision;
            this.source = source;
            this.grids = grids;
        }
    }

    static final class QuotaRejected extends IOException {
        final long retryAfterMillis;

        QuotaRejected(long retryAfterMillis) {
            super("RAW write rejected by quota");
            this.retryAfterMillis = retryAfterMillis;
        }
    }

    static final class RevisionNotSettled extends IOException {
        RevisionNotSettled() { super("revision not settled; pending retained"); }
    }

    static final class WorkStopped extends IOException {
        WorkStopped() { super("Background publication stopped before the next request"); }
    }

    static final class ObservationMoved extends R110SourceProof.Moved {
        ObservationMoved(String message) { this(message,-1); }
        ObservationMoved(String message,long observed) { super(message,observed); }
    }

    static final class PublicationFailure extends IOException {
        final String phase;

        private PublicationFailure(String phase, IOException cause) {
            super("AI publication verification stopped", cause);
            this.phase = phase;
        }
    }

    static IOException during(String phase, IOException error) {
        if (error instanceof PublicationFailure || error instanceof QuotaRejected || error instanceof SheetsRateLimit
            || error instanceof RevisionNotSettled || SheetsTransientFailure.retryable(error)) return error;
        return new PublicationFailure(phase, error);
    }

    static boolean capacityBlocked(Throwable error) {
        return error instanceof AiWorkbookCapacity.Exceeded ||
            (error instanceof PublicationFailure && error.getCause() instanceof AiWorkbookCapacity.Exceeded);
    }

    static String failureDetail(Throwable error) {
        if (error instanceof AiWorkbookCapacity.Exceeded) return error.getMessage();
        if (error instanceof QuotaRejected) return "AI stage write rejected by the Sheets quota.";
        if (error instanceof RevisionNotSettled) return "AI readback revision changed repeatedly. Pending write retained.";
        if (!(error instanceof PublicationFailure)) return null;
        PublicationFailure failure = (PublicationFailure) error;
        if (failure.getCause() instanceof AiWorkbookCapacity.Exceeded)
            return "AI publication stopped at " + failure.phase + ". " + failure.getCause().getMessage();
        String detail = failure.getCause().getMessage();
        if (detail != null) {
            switch (detail) {
                case "workbook allocated cell cap":
                case "export cell cap":
                case "AI publication needs verified roster readback":
                case "Read-only revision proof did not settle":
                case "AI allocation base changed":
                case "AI grid visibility changed":
                case "source or grid changed":
                case "Literal source ledger mismatch":
                case "Literal source roster mismatch":
                case "Source revision changed before verification":
                case "Source revision changed during verification":
                case "Existing AI grids require their saved publication intent":
                case "AI revision regressed":
                case "revision changed":
                case "Pending AI batch differs from both complete outcomes":
                case "literal readback mismatch":
                case "staged generation mismatch":
                case "retained AI table mismatch":
                case "journal does not match plan":
                case "Source revision unavailable or regressed":
                case "Source revision did not settle after roster verification":
                case "Verified ledger checkpoint could not be saved":
                case "projection concurrent edit":
                case "projection receipt pending":
                case "projection readback mismatch":
                case "projection revision unavailable":
                case "Verified ledger snapshot is unavailable":
                case "AI Sheets changed during metadata read":
                    return "AI publication stopped at " + failure.phase + ". " + detail + ".";
                default: break;
            }
        }
        return "AI publication stopped at " + failure.phase + ". " + R79BulkUpload.failure(failure.getCause());
    }

    static final class Progress {
        final String plan;
        final int next;
        final long revision;
        final boolean pending;
        final int pendingCount;

        Progress(String plan, int next, long revision, boolean pending) {
            this(plan, next, revision, pending ? 1 : 0);
        }

        Progress(String plan, int next, long revision, int pendingCount) {
            this.plan = plan;
            this.next = next;
            this.revision = revision;
            this.pending = pendingCount > 0;
            this.pendingCount = pendingCount;
        }
    }

    static final class Receipt {
        final String generation;
        final long revision;
        final String status = "OFFLINE_SYNTHETIC_VERIFIED";

        private Receipt(String generation, long revision) {
            this.generation = generation;
            this.revision = revision;
        }
    }

    private final AiStagePlan plan;
    private final Backend backend;
    private final Journal journal;

    private AiStagedPublisher(AiStagePlan plan, Backend backend, Journal journal) {
        this.plan = plan;
        this.backend = backend;
        this.journal = journal;
    }

    static Receipt publish(AiStagePlan plan, Backend backend, Journal journal) throws IOException {
        return new AiStagedPublisher(plan, backend, journal).publish();
    }

    static Receipt publishObserved(AiStagePlan plan, Backend backend, Journal journal) throws IOException {
        require(plan.foreground, "Observed revisions require a foreground plan");
        return new AiStagedPublisher(plan, backend, journal).publishObserved();
    }

    static void verifyUnchanged(AiStagePlan plan, Backend backend) throws IOException {
        require(plan.chunks.isEmpty(), "AI unchanged verification has new tables");
        AiStagedPublisher publisher = new AiStagedPublisher(plan, backend, null);
        publisher.stable(plan.revision);
        publisher.match(plan.pointer, publisher.oldPointer());
        publisher.verifiedRows();
        publisher.stable(plan.revision);
    }

    private Receipt publish() throws IOException {
        int pointerIndex = plan.chunks.size();
        int total = pointerIndex + 1;
        Progress progress = journal.load();
        if (progress == null) {
            stable(plan.revision);
            if (plan.foreground) match(plan.pointer, oldPointer());
            else verifyOldPointer(plan.revision);
            for (AiStagePlan.Chunk chunk : plan.chunks) {
                require(read(chunk).equals(blank(chunk)), "inactive range not empty");
            }
            verifiedRetained();
            stable(plan.revision);
            progress = save(0, plan.revision, false);
        }
        require(plan.fingerprint.equals(progress.plan) && progress.next >= 0 && progress.next <= total
            && progress.revision == plan.revision + progress.next && !(progress.pending && progress.next == total),
            "journal does not match plan");
        int next = progress.next;
        long revision = progress.revision;
        boolean pointerConfirmedHere = false;
        if (progress.pending) {
            AiStagePlan.Chunk pending = part(next);
            verifyApplied(pending, revision + 1);
            save(++next, ++revision, false);
            pointerConfirmedHere = pending == plan.pointer;
        }
        while (next < total) {
            AiStagePlan.Chunk chunk = part(next);
            if (plan.foreground) {
                // Fence the pointer and the destination in the same revision interval.
                stable(revision);
                match(plan.pointer, oldPointer());
                if (chunk == plan.pointer) verifiedRows();
                else match(chunk, blank(chunk));
                stable(revision);
            } else {
                verifyOldPointer(revision);
                if (next == pointerIndex) verifiedData(revision);
                else exact(chunk, blank(chunk), revision);
            }
            save(next, revision, true);
            // An unresolved pending intent is never posted again.
            stable(revision);
            try {
                backend.write(chunk);
            } catch (QuotaRejected rejection) {
                save(next, revision, false);
                throw rejection;
            }
            verifyApplied(chunk, revision + 1);
            save(++next, ++revision, false);
            pointerConfirmedHere = chunk == plan.pointer;
        }
        if (!plan.foreground || !pointerConfirmedHere) {
            verifiedData(revision);
            exact(plan.pointer, plan.pointer.rows, revision);
        }
        return new Receipt(plan.generation, revision);
    }

    /** Read-only proofs may be repeated across a delayed version change. Writes are never repeated here. */
    private long observe(long minimum, Proof proof) throws IOException {
        return observe(minimum, backend, () -> inspect(true), proof);
    }

    private interface RevisionRead { long read() throws IOException; }
    private static long observe(long minimum, Backend backend, RevisionRead start, Proof proof) throws IOException {
        for (int attempt = 0; attempt < 3; attempt++) {
            long before = start.read();
            require(before >= minimum, "AI revision regressed");
            try {
                proof.check(before);
            } catch (R110SourceProof.Moved moved) {
                require(moved.observed < 0 || moved.observed > before, "AI revision regressed");
                minimum = Math.max(before, moved.observed);
                continue;
            }
            long after = backend.observedRevision();
            require(after >= before, "AI revision regressed");
            if (after == before) return after;
            minimum = after;
        }
        throw new RevisionNotSettled();
    }

    private interface Proof { void check(long revision) throws IOException; }

    static long verifyUnchangedObserved(AiStagePlan plan, Backend backend) throws IOException {
        require(plan.chunks.isEmpty(), "AI unchanged verification has new tables");
        AiStagedPublisher publisher = new AiStagedPublisher(plan, backend, null);
        List<List<AiStagePlan.Chunk>> groups = verifiedReadGroups(plan.retained);
        return publisher.observe(plan.revision, revision -> {
            backend.verifySource(revision);
            for (List<AiStagePlan.Chunk> group : groups) backend.comparePublished(group);
            publisher.match(plan.pointer, publisher.oldPointer());
        });
    }

    // The cached unchanged path needs no full expected table plan during the
    // literal ledger scan. Keep the same inspection, source, cell and pointer
    // proof within a single stable observation; reconstruct on each retry.
    interface ReadbackPlan { AiStagePlan build() throws IOException; }
    static long verifyUnchangedDeferred(Inspection expected, Backend backend, ReadbackPlan factory) throws IOException {
        final List<AiStagePlan.Grid> grids = AiStagePlan.sortedGrids(expected.grids);
        final boolean[] matched = {false};
        long revision = observe(expected.revision, backend, () -> {
            Inspection fresh = backend.inspectFresh();
            require(fresh != null && expected.source.equals(fresh.source)
                && grids.equals(AiStagePlan.sortedGrids(fresh.grids)), "source or grid changed");
            require(fresh.revision > 0, "revision unavailable");
            return fresh.revision;
        }, at -> {
            matched[0] = false;
            backend.verifySource(at);
            AiStagePlan plan = factory.build();
            // A different expected manifest is a cache miss, never a verified
            // unchanged result. The caller's existing full path reconciles it.
            if (plan == null) return;
            require(plan.foreground && plan.chunks.isEmpty() && plan.revision == expected.revision
                && plan.source.equals(expected.source) && plan.grids.equals(grids), "AI unchanged plan binding");
            AiStagedPublisher publisher = new AiStagedPublisher(plan, backend, null);
            for (List<AiStagePlan.Chunk> group : verifiedReadGroups(plan.retained)) backend.comparePublished(group);
            publisher.match(plan.pointer, publisher.oldPointer());
            matched[0] = true;
        });
        return matched[0] ? revision : 0;
    }

    private static List<List<AiStagePlan.Chunk>> verifiedReadGroups(List<AiStagePlan.Chunk> chunks) {
        return R89ReadBatch.packReadGroups(chunks,chunk -> chunk.rows.size()*chunk.width(),
            AiStagePlan.VERIFY_CHUNKS,AiStagePlan.VERIFY_CELLS);
    }

    private Receipt publishObserved() throws IOException {
        String phase = "recovery journal";
        try {
            int pointerIndex = plan.chunks.size();
            int total = pointerIndex + 1;
            Progress progress = journal.load();
            int next = progress == null ? 0 : progress.next;
            int pending = progress == null ? 0 : progress.pendingCount;
            require(progress == null || (plan.fingerprint.equals(progress.plan) && next >= 0 && next <= total
                && pending >= 0 && pending <= AiStagePlan.BATCH_CHUNKS && pending <= total - next
                && (pending == 0 || next + pending <= pointerIndex || (next == pointerIndex && pending == 1))
                && progress.revision >= plan.sourceRevision), "journal does not match plan");

            phase = progress == null ? "staged grid and source preflight" : "pending or completed ranges";
            final int completed = next;
            final int[] recovered = {completed};
            long revision = observe(progress == null ? plan.sourceRevision : progress.revision, observed -> {
                backend.verifySource(observed);
                recovered[0] = completed;
                if (completed == total) {
                    confirmedRows();
                    match(plan.pointer, plan.pointer.rows);
                } else if (completed == pointerIndex && pending == 1) {
                    // Both pointer outcomes require exact proof of every table.
                    confirmedRows();
                    AiPendingRecovery proof = new AiPendingRecovery();
                    proof.observe(read(plan.pointer), oldPointer(), plan.pointer.rows);
                    if (proof.state() == AiPendingRecovery.State.COMMITTED) recovered[0] = total;
                } else {
                    // A durable pending marker is not evidence that its write reached Sheets.
                    // Never relax the proof of the already-confirmed prefix.
                    compareConfirmed(plan.chunks.subList(0, completed));
                    match(plan.pointer, oldPointer());
                    if (pending > 0) {
                        AiPendingRecovery proof = new AiPendingRecovery();
                        for (AiStagePlan.Chunk chunk : plan.chunks.subList(completed, completed + pending))
                            proof.observe(read(chunk), blank(chunk), chunk.rows);
                        if (proof.state() == AiPendingRecovery.State.COMMITTED) recovered[0] += pending;
                        else compareConfirmed(plan.retained);
                    }
                }
            });
            next = recovered[0];
            final boolean retryUntouched = pending > 0 && next == completed;
            // Keep the original uncertain intent armed until the retry has been
            // proven. A crash or a delayed original commit must remain recoverable.
            if (!retryUntouched) save(next, revision, false);

            while (next < total) {
                boolean pointer = next == pointerIndex;
                boolean repairing = retryUntouched && next == completed;
                int end = pointer ? total : repairing ? completed + pending : AiStagePlan.batchEnd(plan.chunks, next);
                List<AiStagePlan.Chunk> batch = pointer ? Collections.singletonList(plan.pointer)
                    : plan.chunks.subList(next, end);
                String label = pointer ? "pointer" : "chunks " + (next + 1) + "–" + end + " of " + pointerIndex;
                phase = label + " preflight";
                Proof preflightProof = observed -> {
                    if (pointer) {
                        backend.verifySource(observed);
                        confirmedRows();
                        match(plan.pointer, oldPointer());
                    } else {
                        // Re-prove the source, prefix and retained tables in the
                        // same stable interval as the retry's blank-range check.
                        if (repairing) {
                            backend.verifySource(observed);
                            compareConfirmed(plan.chunks.subList(0, completed));
                            compareConfirmed(plan.retained);
                        }
                        compareWithPointer(batch, true);
                    }
                };
                long before = armStableBatch(next, revision, batch.size(), repairing, preflightProof);
                phase = label + " write and readback";
                try {
                    backend.writeBatch(batch);
                } catch (QuotaRejected | WorkStopped rejected) {
                    if (!repairing) save(next, before, false);
                    throw rejected;
                }
                revision = observe(before, observed -> {
                    if (pointer) {
                        backend.verifySource(observed);
                        confirmedRows();
                        match(plan.pointer, plan.pointer.rows);
                    } else compareWithPointer(batch, false);
                });
                next = end;
                save(next, revision, false);
            }
            return new Receipt(plan.generation, revision);
        } catch (IOException e) {
            throw during(phase, e);
        }
    }

    /** A revision move after arming is still before any POST. Re-prove rather
     * than retry a write. Preserve an older uncertain pending intent. */
    private long armStableBatch(int next,long minimum,int count,boolean repairing,Proof proof)throws IOException {
        for(int attempt=0;attempt<3;attempt++) {
            long before=observe(minimum,proof);
            journal.save(new Progress(plan.fingerprint,next,before,count));
            long after;
            try { after=backend.observedRevision(); }
            catch(IOException failed) {
                if(!repairing)save(next,before,false);
                throw failed;
            }
            if(after==before)return before;
            if(!repairing)save(next,before,false);
            require(after>before,"AI revision regressed");
            minimum=after;
        }
        throw new RevisionNotSettled();
    }

    private void confirmedRows() throws IOException {
        compareConfirmed(plan.chunks);
        compareConfirmed(plan.retained);
    }

    private void compareConfirmed(List<AiStagePlan.Chunk> chunks) throws IOException {
        // These are already-confirmed literal rows, not a write batch. Reuse
        // the existing bounded read-only verifier and its timeout/size split.
        // The caller still brackets all comparisons and the pointer by revision.
        for (List<AiStagePlan.Chunk> group : verifiedReadGroups(chunks))
            backend.comparePublished(group);
    }

    private void compareWithPointer(List<AiStagePlan.Chunk> batch, boolean empty) throws IOException {
        List<AiStagePlan.Chunk> ranges = new ArrayList<>(batch);
        List<List<List<String>>> expected = new ArrayList<>(batch.size() + 1);
        for (AiStagePlan.Chunk chunk : batch) expected.add(empty ? blank(chunk) : chunk.rows);
        ranges.add(plan.pointer);
        expected.add(oldPointer());
        backend.compare(ranges, expected);
    }

    private Progress save(int next, long revision, boolean pending) throws IOException {
        Progress progress = new Progress(plan.fingerprint, next, revision, pending);
        journal.save(progress);
        return progress;
    }

    private AiStagePlan.Chunk part(int index) {
        return index == plan.chunks.size() ? plan.pointer : plan.chunks.get(index);
    }

    private long inspect() throws IOException {
        return inspect(false);
    }

    private long inspect(boolean fresh) throws IOException {
        Inspection inspection = fresh ? backend.inspectFresh() : backend.inspect();
        require(inspection != null && plan.source.equals(inspection.source)
            && plan.grids.equals(AiStagePlan.sortedGrids(inspection.grids)), "source or grid changed");
        require(inspection.revision > 0, "revision unavailable");
        return inspection.revision;
    }

    private void stable(long revision) throws IOException {
        require(inspect() == revision, "revision changed");
    }

    private List<? extends List<?>> read(AiStagePlan.Chunk chunk) throws IOException {
        List<? extends List<?>> rows = backend.read(chunk);
        require(rows != null && rows.size() == chunk.rows.size(), "nonliteral or incomplete readback");
        for (List<?> row : rows) {
            require(row != null && row.size() == chunk.width(), "nonliteral or incomplete readback");
            for (Object value : row) require(literal(value), "nonliteral or incomplete readback");
        }
        return rows;
    }

    private void exact(AiStagePlan.Chunk chunk, List<List<String>> expected, long revision) throws IOException {
        stable(revision);
        match(chunk, expected);
        stable(revision);
    }

    private void match(AiStagePlan.Chunk chunk, List<List<String>> expected) throws IOException {
        require(read(chunk).equals(expected), "literal readback mismatch");
    }

    private static List<List<String>> blank(AiStagePlan.Chunk chunk) {
        return Collections.nCopies(chunk.rows.size(), Collections.nCopies(chunk.width(), ""));
    }

    private void verifyOldPointer(long revision) throws IOException {
        exact(plan.pointer, oldPointer(), revision);
    }

    private List<List<String>> oldPointer() { return Collections.singletonList(Collections.singletonList(plan.oldPointer)); }

    private void verifiedData(long revision) throws IOException {
        stable(revision);
        verifiedRows();
        stable(revision);
    }

    private void verifiedRows() throws IOException {
        for (AiStagePlan.Chunk chunk : plan.chunks) {
            require(read(chunk).equals(chunk.rows), "staged generation mismatch");
        }
        verifiedRetained();
    }

    private void verifiedRetained() throws IOException {
        for (AiStagePlan.Chunk chunk : plan.retained) {
            require(read(chunk).equals(chunk.rows), "retained AI table mismatch");
        }
    }

    private void verifyApplied(AiStagePlan.Chunk chunk, long revision) throws IOException {
        settle(revision);
        if (plan.foreground) {
            match(chunk, chunk.rows);
            if (chunk == plan.pointer) verifiedRows();
            stable(revision);
        } else {
            exact(chunk, chunk.rows, revision);
            if (chunk == plan.pointer) verifiedData(revision);
        }
    }

    private void settle(long expected) throws IOException {
        for (int attempt = 0; attempt < 4; attempt++) {
            long observed = inspect();
            require(observed >= expected - 1 && observed <= expected, "unexpected revision advance");
            if (observed == expected) return;
        }
        throw new RevisionNotSettled();
    }
}

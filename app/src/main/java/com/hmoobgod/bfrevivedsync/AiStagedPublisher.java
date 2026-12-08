package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import static com.hmoobgod.bfrevivedsync.AiStageJson.literal;
import static com.hmoobgod.bfrevivedsync.AiStageJson.require;

/** Offline protocol for one exclusive writer. Revisions detect interference and are not locks. */
final class AiStagedPublisher {
    interface Backend {
        Inspection inspect() throws IOException;
        default Inspection inspectFresh() throws IOException { return inspect(); }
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

    static final class PublicationFailure extends IOException {
        final String phase;

        private PublicationFailure(String phase, IOException cause) {
            super("AI publication verification stopped", cause);
            this.phase = phase;
        }
    }

    static IOException during(String phase, IOException error) {
        if (error instanceof PublicationFailure || error instanceof QuotaRejected || error instanceof SheetsRateLimit
            || error instanceof RevisionNotSettled || error instanceof java.net.SocketTimeoutException) return error;
        return new PublicationFailure(phase, error);
    }

    static String failureDetail(Throwable error) {
        if (error instanceof QuotaRejected) return "AI stage write rejected by the Sheets quota.";
        if (error instanceof RevisionNotSettled) return "AI readback revision changed repeatedly. Pending write retained.";
        if (!(error instanceof PublicationFailure)) return null;
        PublicationFailure failure = (PublicationFailure) error;
        String detail = failure.getCause().getMessage();
        if (detail != null) {
            switch (detail) {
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
                case "literal readback mismatch":
                case "staged generation mismatch":
                case "retained AI table mismatch":
                case "journal does not match plan":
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

        Progress(String plan, int next, long revision, boolean pending) {
            this.plan = plan;
            this.next = next;
            this.revision = revision;
            this.pending = pending;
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

    /** Drive versions are observation fences. Each write is confirmed by Sheets data and the pointer comes last. */
    private Receipt publishObserved() throws IOException {
        String phase = "recovery journal";
        try {
            int pointerIndex = plan.chunks.size();
            int total = pointerIndex + 1;
            Progress progress = journal.load();
            int next = progress == null ? 0 : progress.next;
            require(progress == null || (plan.fingerprint.equals(progress.plan) && next >= 0 && next <= total
                && progress.revision >= plan.sourceRevision && !(progress.pending && next == total)), "journal does not match plan");
            long minimum = progress == null ? plan.sourceRevision : progress.revision;
            phase = progress == null ? "staged grid and source preflight" : "pending or completed ranges";
            if (progress != null && progress.pending) next++;
            long revision = inspect(true);
            require(revision >= minimum, "AI revision regressed");
            verifyObservedCheckpoint(next, revision);
            if (progress == null) {
                for (AiStagePlan.Chunk chunk : plan.chunks) match(chunk, blank(chunk));
                verifiedRetained();
                stable(revision);
            }
            save(next, revision, false);

            while (next < total) {
                AiStagePlan.Chunk chunk = part(next);
                phase = next == pointerIndex ? "pointer preflight" : "preflight for chunk " + (next + 1) + " of " + pointerIndex;
                long before = inspect(true);
                require(before >= revision, "AI revision regressed");
                if (before != revision) verifyObservedCheckpoint(next, before);
                if (chunk == plan.pointer) {
                    backend.verifySource(before);
                    verifiedRows();
                } else match(chunk, blank(chunk));
                match(plan.pointer, oldPointer());
                stable(before);
                save(next, before, true);
                try {
                    stable(before);
                } catch (IOException preflight) {
                    // This call has not reached the transport, so the intent may be disarmed.
                    save(next, before, false);
                    throw preflight;
                }
                phase = next == pointerIndex ? "pointer write and readback" : "write and readback of chunk " + (next + 1) + " of " + pointerIndex;
                try {
                    backend.write(chunk);
                } catch (QuotaRejected rejection) {
                    save(next, before, false);
                    throw rejection;
                }
                revision = verifyObservedWrite(chunk, before);
                save(++next, revision, false);
            }
            return new Receipt(plan.generation, revision);
        } catch (IOException e) {
            throw during(phase, e);
        }
    }

    private void verifyObservedCheckpoint(int next, long revision) throws IOException {
        backend.verifySource(revision);
        if (next > plan.chunks.size()) {
            verifiedRows();
            match(plan.pointer, plan.pointer.rows);
        } else {
            for (int i = 0; i < next; i++) match(part(i), part(i).rows);
            match(plan.pointer, oldPointer());
        }
        stable(revision);
    }

    private long verifyObservedWrite(AiStagePlan.Chunk chunk, long minimum) throws IOException {
        for (int attempt = 0; attempt < 2; attempt++) {
            long revision = inspect(true);
            require(revision >= minimum, "AI revision regressed");
            match(chunk, chunk.rows);
            if (chunk == plan.pointer) {
                backend.verifySource(revision);
                verifiedRows();
            } else match(plan.pointer, oldPointer());
            long after = inspect();
            if (after == revision) return after;
            require(after > revision, "AI revision regressed");
            minimum = after;
        }
        throw new RevisionNotSettled();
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

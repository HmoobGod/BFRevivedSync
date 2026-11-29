package com.hmoobgod.bfrevivedsync;

import java.util.*;
import com.hmoobgod.bfrevivedsync.SnapshotMerge.*;

/** A conservative gate for a single observed inventory. No web/API assumptions. */
public final class PageBatch {
    private final String account, epoch;
    private final Category category;
    private final long time;
    private final int pages, total;
    private final boolean authoritative;
    private final Set<Integer> seen = new HashSet<>();
    private final Map<String,SnapshotMerge.Record> rows = new TreeMap<>();

    /** -1 means unknown. Authoritative requires independently verified stable identity,
     * snapshot consistency, and a trustworthy count from the source adapter. */
    public PageBatch(String account, Category category, String epoch, long time,
                     int pages, int total, boolean authoritative) {
        if (account == null || account.trim().isEmpty() || epoch == null || epoch.trim().isEmpty()
                || time < 0 || pages == 0 || pages < -1 || total < -1)
            throw new IllegalArgumentException("Invalid batch metadata");
        this.account = account; this.category = Objects.requireNonNull(category);
        this.epoch = epoch; this.time = time; this.pages = pages; this.total = total;
        this.authoritative = authoritative;
    }

    /** Reject whole page without changing the batch if metadata or identity conflicts. */
    public synchronized void add(String account, Category category, String epoch, int page,
                                 Collection<SnapshotMerge.Record> observed) {
        if (!this.account.equals(account) || this.category != category || !this.epoch.equals(epoch)
                || page < 1 || (pages > 0 && page > pages) || seen.contains(page))
            throw new IllegalArgumentException("Page scope or index mismatch");
        Map<String,SnapshotMerge.Record> candidate = new TreeMap<>();
        for (SnapshotMerge.Record record : Objects.requireNonNull(observed)) {
            Objects.requireNonNull(record);
            if (rows.containsKey(record.id) || candidate.putIfAbsent(record.id, record) != null)
                throw new IllegalArgumentException("Repeated stable identity across pages");
        }
        if (total >= 0 && (long)rows.size() + candidate.size() > total)
            throw new IllegalArgumentException("Observed count exceeds declared total");
        rows.putAll(candidate); seen.add(page);
    }

    public synchronized Snapshot snapshot() {
        boolean complete = authoritative && pages > 0 && total >= 0
                && seen.size() == pages && rows.size() == total;
        return new Snapshot(account, category, time, complete ? Coverage.AUTHORITATIVE_COMPLETE
                : Coverage.PARTIAL, rows.values());
    }
}

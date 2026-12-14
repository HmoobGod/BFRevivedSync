package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Read-only export of the latest saved literal evidence for the approved account. */
final class AiInventorySnapshot {
    private AiInventorySnapshot() {}

    static String write(byte[] cache, byte[] membership, String tracker, String marker, OutputStream output)
        throws IOException {
        R87RosterCache saved = R87RosterCache.decode(membership);
        if (!saved.approved(tracker, marker)) throw new IOException("Saved roster approval changed");
        R80BulkIndex index = R80BulkIndex.decodeLocalCheckpoint(cache, tracker, saved.scope);
        if (!index.completeMembershipAvailable()) throw new IOException("Complete membership unavailable");
        List<List<String>> roster = index.projection();
        if (!saved.hash.equals(roster.get(0).get(4))) throw new IOException("Saved memberships differ");

        String digest = R88Projection.digest(roster);
        AiTables.Stage finalStage = index.canReuseProjection(digest, index.version())
            ? AiTables.Stage.compare(index, roster, index.version(), index.version()) : null;
        Map<String,List<List<String>>> tables=AiBuildView.build(index, roster, new AiTables.Proof(null, finalStage), true);
        return AiExport.write(finalStage==null?tables:withLedgerAnchor(index,tables), output, AiExport.MAX_BYTES);
    }

    /** Only the foreground publisher calls this after exact source proof.
     * Metadata remains an ordinary two-column table in the eight-table contract. */
    static Map<String,List<List<String>>> foregroundTables(R80BulkIndex index)throws IOException {
        return withLedgerAnchor(index,verifiedTables(index));
    }
    private static Map<String,List<List<String>>> withLedgerAnchor(R80BulkIndex index,Map<String,List<List<String>>> tables)throws IOException {
        if(index.writes()!=0||index.version()<=0||!index.completeMembershipAvailable())throw new IOException("ledger anchor unavailable");
        Map<String,List<List<String>>> result=new LinkedHashMap<>(tables);
        List<List<String>> meta=new ArrayList<>(tables.get("Metadata"));
        AiTables.row(meta,"ledger_anchor_schema","bf-ordered-history-v1");
        AiTables.row(meta,"ledger_row_count",Integer.toString(index.lastRow()));
        AiTables.row(meta,"ledger_history_sha256",index.historyDigestHex());
        result.put("Metadata",Collections.unmodifiableList(meta));
        return Collections.unmodifiableMap(result);
    }

    static Map<String, List<List<String>>> verifiedTables(R80BulkIndex index) throws IOException {
        List<List<String>> roster = index.projection();
        if (!index.canReuseProjection(R88Projection.digest(roster), index.version())) {
            throw new IOException("AI publication needs verified roster readback");
        }
        AiTables.Stage verified = AiTables.Stage.compare(index, roster, index.version(), index.version());
        return AiBuildView.build(index, roster, new AiTables.Proof(null, verified), true);
    }
}

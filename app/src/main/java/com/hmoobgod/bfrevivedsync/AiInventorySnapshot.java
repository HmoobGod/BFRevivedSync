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

    /** A persisted segmented intent may predate the anchor. Select the exact
     * format by its immutable Metadata descriptor, never by digest fallback.
     * The caller must still compare every logical digest to the candidate. */
    static Map<String,List<List<String>>> compactSourceTables(R80BulkIndex index,Map<?,?> candidate)throws IOException {
        Map<String,List<List<String>>> legacy=verifiedTables(index);
        if(!AiSegmentedBundle.isSegmented(candidate.get("schema")))return legacy;
        int n=legacy.get("Metadata").size();
        Map<?,?> meta=null;
        for(Object value:AiCompactBundle.list(candidate.get("tables"))){
            Map<?,?> ref=AiCompactBundle.map(value);
            if("Metadata".equals(ref.get("name"))){AiStageJson.require(meta==null,"duplicate compact Metadata");meta=ref;}
        }
        AiStageJson.require(meta!=null&&AiCompactBundle.integer(meta.get("cols"))==2,"compact Metadata descriptor");
        int rows=AiCompactBundle.integer(meta.get("rows"));
        AiStageJson.require(rows==n||rows==n+3,"compact Metadata format");
        return rows==n?legacy:withLedgerAnchor(index,legacy);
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

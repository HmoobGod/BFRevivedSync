package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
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
        return AiExport.write(AiBuildView.build(index, roster, new AiTables.Proof(null, finalStage), true),
            output, AiExport.MAX_BYTES);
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

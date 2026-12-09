package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.List;

/** Classifies an entire uncertain RAW batch from exact literal readback.
 * A mix of committed and untouched ranges is not an atomic outcome and must
 * not be replayed. No writes or revision-only assumptions are made here. */
final class AiPendingRecovery {
    enum State { COMMITTED, UNTOUCHED }
    private boolean committed = true, untouched = true;
    private int ranges;

    void observe(List<? extends List<?>> actual, List<List<String>> before,
            List<List<String>> after) {
        committed &= after.equals(actual);
        untouched &= before.equals(actual);
        ranges++;
    }

    State state() throws IOException {
        if (ranges > 0 && committed) return State.COMMITTED;
        if (ranges > 0 && untouched) return State.UNTOUCHED;
        throw new IOException("Pending AI batch differs from both complete outcomes");
    }
}

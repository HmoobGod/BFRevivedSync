package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Compare only known current fields with observations in the same opaque account scope. */
final class R74BulkDelta {
    private static final String RECORD = "PROVISIONAL_RECORD";
    private static final String FIELD = "PROVISIONAL_FIELD";
    private final ProvisionalUnitSnapshot snapshot;
    private final String scope;
    private final long at;
    private final Map<String,Prior> observations = new HashMap<>();
    private List<String> record;

    private static final class Prior {
        long at;
        String value;
        boolean conflict;
    }

    static boolean validScope(String value) { return value.matches("bulk-[0-9a-f]{64}"); }

    static boolean eligible(ProvisionalUnitSnapshot snapshot) {
        List<String> header = snapshot.rows().get(0);
        return R73BulkData.SOURCE.equals(header.get(10)) && validScope(header.get(1));
    }

    R74BulkDelta(ProvisionalUnitSnapshot snapshot) throws IOException {
        if (!eligible(snapshot)) throw new IOException("bulk scope");
        this.snapshot = snapshot;
        scope = snapshot.rows().get(0).get(1);
        at = Long.parseLong(snapshot.rows().get(0).get(3));
        for (List<String> row : snapshot.rows()) {
            if (FIELD.equals(row.get(11))) observations.put(key(row),new Prior());
        }
    }

    private static String key(List<String> row) { return row.get(2) + ":" + row.get(5) + ":" + row.get(7); }

    void observe(List<String> row) throws IOException {
        if (!scope.equals(row.get(1)) || !R73BulkData.SOURCE.equals(row.get(10)) ||
            !ProvisionalUnitSnapshot.COVERAGE.equals(row.get(4))) {
            record = null;
            return;
        }
        if (RECORD.equals(row.get(11))) {
            record = row;
            return;
        }
        if (!FIELD.equals(row.get(11)) || record == null || !row.subList(0,7).equals(record.subList(0,7))) {
            record = null;
            return;
        }
        Prior prior = observations.get(key(row));
        if (prior == null) return;
        final long seen;
        try { seen = Long.parseLong(row.get(9)); }
        catch (NumberFormatException e) { throw new IOException("bulk history time",e); }
        if (seen <= 0 || !row.get(9).equals(row.get(3)) || !row.get(9).equals(row.get(6))) throw new IOException("bulk history time");
        if (seen > prior.at) {
            prior.value = row.get(8);
            prior.at = seen;
            prior.conflict = false;
        } else if (seen == prior.at && !row.get(8).equals(prior.value)) prior.conflict = true;
    }

    ProvisionalUnitSnapshot finish() throws IOException {
        List<List<String>> changed = new ArrayList<>();
        List<String> header = null;
        for (List<String> row : snapshot.rows()) {
            if (RECORD.equals(row.get(11))) {
                header = row;
                continue;
            }
            if (!FIELD.equals(row.get(11))) continue;
            Prior prior = observations.get(key(row));
            boolean same = !prior.conflict && row.get(8).equals(prior.value);
            if (prior.at > at || prior.at == at && !same) throw new IOException("newer or conflicting bulk history");
            if (same) continue;
            if (header != null) { changed.add(header); header = null; }
            changed.add(row);
        }
        return changed.isEmpty()?null:snapshot.bulkSubset(changed);
    }
}

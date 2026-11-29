package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.util.*;

/** Deterministic long-format export. Only machine-owned tab, never manual tracker tabs.
 * Transport must use RAW values, verify exact headers and read back all written cells.
 * Full snapshots are append-only; partial observations are explicitly identified. */
public final class SheetsSnapshot {
    public static final String TAB="BF Sync Observations v1";
    public static final List<String> HEADER=Collections.unmodifiableList(Arrays.asList("snapshot_id","account_scope","category","snapshot_at","coverage","record_id","last_seen_at","field","value","field_observed_at","source","status"));
    private SheetsSnapshot(){}
    public static List<List<String>> rows(EvidenceStore.State state)throws IOException {
        String digest=hex(EvidenceStore.hash(EvidenceStore.encode(state)));
        String account=hex(EvidenceStore.hash(state.snapshot.accountKey.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        List<List<String>> result=new ArrayList<>();
        result.add(row(digest,account,state,"","","","","","","SNAPSHOT"));
        for(SnapshotMerge.Record r:state.snapshot.records.values()){
            long seen=state.lastSeen.get(r.id);
            result.add(row(digest,account,state,r.id,Long.toString(seen),"","","","",seen==state.snapshot.observedAt?"OBSERVED_RECORD":"HISTORICAL_RECORD"));
            for(Map.Entry<String,String> f:r.fields.entrySet()){
                EvidenceStore.Field meta=state.evidence.get(r.id).get(f.getKey());
                result.add(row(digest,account,state,r.id,Long.toString(seen),f.getKey(),f.getValue(),Long.toString(meta.at),meta.source,meta.at==state.snapshot.observedAt?"OBSERVED_FIELD":"HISTORICAL_FIELD"));
            }
        }
        return Collections.unmodifiableList(result);
    }
    private static List<String> row(String id,String account,EvidenceStore.State s,String record,String seen,String field,String value,String at,String source,String status){
        return Collections.unmodifiableList(Arrays.asList(id,account,s.snapshot.category.name(),Long.toString(s.snapshot.observedAt),s.snapshot.coverage.name(),record,seen,field,value,at,source,status));
    }
    private static String hex(byte[] b){StringBuilder out=new StringBuilder();for(byte v:b)out.append(String.format(Locale.ROOT,"%02x",v&255));return out.toString();}
}

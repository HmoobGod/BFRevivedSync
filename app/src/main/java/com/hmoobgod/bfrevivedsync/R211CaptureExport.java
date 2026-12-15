package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.util.*;

/** Local profile observations only: never a verified spreadsheet publication. */
final class R211CaptureExport {
    static R210VerifiedExport stage(File dir,ProvisionalUnitSnapshot snapshot)throws IOException {
        if(snapshot==null||!snapshot.completeBulk()||snapshot.rows().isEmpty())throw new IOException("capture missing");
        List<String> first=snapshot.rows().get(0);
        AiStageJson.require(R73BulkData.SOURCE.equals(first.get(10))&&"PROVISIONAL_SNAPSHOT".equals(first.get(11))
            &&"bulk_count_evidence".equals(first.get(7))&&Integer.toString(snapshot.details).equals(first.get(8))
            &&!R84Dashboard.counts(snapshot).isEmpty(),"complete captured membership required");
        // A delta subset must never masquerade as complete capture evidence.
        List<List<String>> rows=new ArrayList<>(snapshot.rows().size()+1);
        rows.add(SheetsSnapshot.HEADER);rows.addAll(snapshot.rows());
        Map<String,List<List<String>>> tables=new HashMap<>();
        tables.put("Captured observations",rows);
        tables.put("Metadata",Arrays.asList(Arrays.asList("key","value"),
            Arrays.asList("schema","bf-capture-only-v1"),Arrays.asList("capture_status","PROFILE_MEMBERSHIP_MATCHED_PROVISIONAL_FIELDS"),
            Arrays.asList("spreadsheet_status","NOT_CONTACTED_OR_VERIFIED"),Arrays.asList("review_status","NOT_ACKNOWLEDGED"),
            Arrays.asList("observed_at",first.get(3)),Arrays.asList("owned_copy_count",first.get(8)),
            Arrays.asList("scope_status",R74BulkDelta.eligible(snapshot)?"INSTALLATION_LOCAL_OPAQUE_SCOPE":"UNVERIFIED")));
        return R210VerifiedExport.stage(dir,false,out->AiExport.write(tables,out,AiExport.MAX_BYTES));
    }
}

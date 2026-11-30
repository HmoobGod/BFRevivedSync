package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;

/** Single writer for one explicitly authorized tracker. Transport owns Google OAuth.
 * Never creates, clears, deletes or updates existing cells. RAW append only.
 * A dedicated tab with the exact header must already exist. */
public final class SheetsWriter {
    public interface Transport {
        List<List<String>> readOwnedTab() throws IOException;
        void appendRaw(List<List<String>> rows) throws IOException;
        default List<List<String>> readForSnapshots(Set<String> ids)throws IOException{return readOwnedTab();}
    }
    public enum Outcome { WRITTEN, ALREADY_PRESENT }
    private final Transport transport;
    public SheetsWriter(Transport transport){this.transport=Objects.requireNonNull(transport);}
    public synchronized Outcome publish(EvidenceStore.State state)throws IOException {
        return publishExact(SheetsSnapshot.rows(state));
    }
    /** Explicitly provisional export, same append/readback guarantees, no merge or deletion. */
    public synchronized Outcome publishProvisional(ProvisionalUnitSnapshot snapshot)throws IOException {
        return publishExact(Objects.requireNonNull(snapshot).rows());
    }
    public synchronized Outcome publishProvisionalCategory(ProvisionalCategorySnapshot snapshot)throws IOException {return publishExact(Objects.requireNonNull(snapshot).rows());}
    private Outcome publishExact(List<List<String>> expected)throws IOException {
        if(contains(transport.readForSnapshots(Collections.singleton(expected.get(0).get(0))),expected))return Outcome.ALREADY_PRESENT;
        try {transport.appendRaw(expected);} catch(IOException uncertain) {
            // No blind retry: the server may already have committed the append.
            try {if(contains(transport.readForSnapshots(Collections.singleton(expected.get(0).get(0))),expected))return Outcome.WRITTEN;}
            catch(IOException readFailure){uncertain.addSuppressed(readFailure);}
            throw uncertain;
        }
        if(!contains(transport.readForSnapshots(Collections.singleton(expected.get(0).get(0))),expected))throw new IOException("Sheets append not confirmed by readback");
        return Outcome.WRITTEN;
    }
    /** Batch saved history per category: one preflight, one RAW append, one readback.
     * Single writer only; reject conflicts before writing. Never blindly retry an ambiguous response. */
    public static final class BatchOutcome {
        public final int written, alreadyPresent;
        BatchOutcome(int written,int alreadyPresent){this.written=written;this.alreadyPresent=alreadyPresent;}
    }
    public synchronized BatchOutcome publishBatch(List<EvidenceStore.State> states)throws IOException {
        if(states.isEmpty())return new BatchOutcome(0,0);
        Map<String,List<List<String>>> expected=new LinkedHashMap<>();
        String account=states.get(0).snapshot.accountKey;
        SnapshotMerge.Category category=states.get(0).snapshot.category;
        for(EvidenceStore.State state:states){
            if(!account.equals(state.snapshot.accountKey)||category!=state.snapshot.category)throw new IOException("Batch scope mismatch");
            List<List<String>> rows=SheetsSnapshot.rows(state);
            if(expected.put(rows.get(0).get(0),rows)!=null)throw new IOException("Duplicate snapshot in batch");
        }
        Map<String,List<List<String>>> prior=index(transport.readForSnapshots(expected.keySet()));
        List<List<String>> missing=new ArrayList<>();int already=0;
        for(Map.Entry<String,List<List<String>>> entry:expected.entrySet()){
            List<List<String>> match=prior.get(entry.getKey());
            if(match==null)missing.addAll(entry.getValue());
            else if(match.equals(entry.getValue()))already++;
            else throw new IOException("Snapshot conflict or incomplete prior append; no write");
        }
        if(missing.isEmpty())return new BatchOutcome(0,already);
        try{transport.appendRaw(missing);}catch(IOException uncertain){
            try{if(allConfirmed(index(transport.readForSnapshots(expected.keySet())),expected))return new BatchOutcome(expected.size()-already,already);}
            catch(IOException readFailure){uncertain.addSuppressed(readFailure);}
            throw uncertain;
        }
        if(!allConfirmed(index(transport.readForSnapshots(expected.keySet())),expected))throw new IOException("Batch append not confirmed by readback");
        return new BatchOutcome(expected.size()-already,already);
    }
    private static boolean allConfirmed(Map<String,List<List<String>>> actual,Map<String,List<List<String>>> expected){
        for(Map.Entry<String,List<List<String>>> entry:expected.entrySet())if(!entry.getValue().equals(actual.get(entry.getKey())))return false;
        return true;
    }
    private static Map<String,List<List<String>>> index(List<List<String>> actual)throws IOException{
        if(actual==null||actual.isEmpty()||!SheetsSnapshot.HEADER.equals(actual.get(0)))throw new IOException("Owned tab missing or header mismatch");
        Map<String,List<List<String>>> result=new HashMap<>();
        for(int i=1;i<actual.size();i++){
            List<String> row=actual.get(i);
            if(row==null||row.size()!=SheetsSnapshot.HEADER.size()||row.get(0)==null||row.get(0).isEmpty())throw new IOException("Unexpected row shape; no write");
            result.computeIfAbsent(row.get(0),k->new ArrayList<>()).add(row);
        }
        return result;
    }
    private static boolean contains(List<List<String>> actual,List<List<String>> expected)throws IOException {
        if(actual==null||actual.isEmpty()||!SheetsSnapshot.HEADER.equals(actual.get(0)))throw new IOException("Owned tab missing or header mismatch");
        String id=expected.get(0).get(0); List<List<String>> matching=new ArrayList<>();
        for(int i=1;i<actual.size();i++){
            List<String> row=actual.get(i); if(row==null||row.size()!=SheetsSnapshot.HEADER.size())throw new IOException("Unexpected row shape; no write");
            if(id.equals(row.get(0)))matching.add(row);
        }
        if(matching.isEmpty())return false;
        if(!matching.equals(expected))throw new IOException("Snapshot conflict or incomplete prior append; no write");
        return true;
    }
}

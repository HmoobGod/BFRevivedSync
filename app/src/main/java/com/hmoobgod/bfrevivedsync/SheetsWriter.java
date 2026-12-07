package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Single writer for one explicitly authorized tracker. Transport owns Google OAuth.
 * Never creates, clears, deletes or updates existing cells. RAW append only.
 * A dedicated tab with the exact header must already exist. */
public final class SheetsWriter {
    public interface Transport {
        List<List<String>> readOwnedTab() throws IOException;
        void appendRaw(List<List<String>> rows) throws IOException;
        /** Return true only after an independent read of the confirmed append range. */
        default boolean appendRawAndVerifyRange(List<List<String>> rows)throws IOException {
            appendRaw(rows);
            return false;
        }
        default List<List<String>> readForSnapshots(Set<String> ids)throws IOException{return readOwnedTab();}
        default void visitOwnedRows(PagedSheetRead.Visitor visitor)throws IOException{
            List<List<String>> rows=readOwnedTab();
            PagedSheetRead.visit(rows==null||rows.isEmpty()?1:rows.size(),(a,b)->rows==null?null:rows.subList(Math.min(a-1,rows.size()),Math.min(b,rows.size())),visitor);
        }
    }
    public enum Outcome { WRITTEN, ALREADY_PRESENT }
    private final Transport transport;
    public SheetsWriter(Transport transport){this.transport=Objects.requireNonNull(transport);}
    public synchronized Outcome publish(EvidenceStore.State state)throws IOException {
        return publishExact(SheetsSnapshot.rows(state));
    }
    /** Explicitly provisional export, same append/readback guarantees, no merge or deletion. */
    public synchronized Outcome publishProvisional(ProvisionalUnitSnapshot snapshot)throws IOException {
        return publishProvisional(snapshot,null);
    }
    private Outcome publishProvisional(ProvisionalUnitSnapshot snapshot,R79BulkUpload.Progress progress)throws IOException {
        Objects.requireNonNull(snapshot);
        List<List<List<String>>> parts=progress==null?ProvisionalUnitChunks.partition(snapshot):
            ProvisionalUnitChunks.partition(snapshot,R79BulkUpload.MAX_BYTES,R79BulkUpload.MAX_ROWS);
        if(progress!=null)progress.plan(parts);
        if(parts.size()==1){
            Outcome outcome=publishExact(parts.get(0));
            if(progress!=null)progress.confirm(parts.get(0).size());
            return outcome;
        }
        Set<String> ids=new LinkedHashSet<>();ids.add(snapshot.id());
        for(List<List<String>> part:parts)if(!ids.add(part.get(0).get(0)))throw new IOException("duplicate part id");
        Map<String,List<List<String>>> prior=index(transport.readForSnapshots(ids));
        List<List<String>> original=prior.get(snapshot.id());
        if(original!=null){
            if(!original.equals(snapshot.rows()))throw new IOException("legacy snapshot conflict");
            for(List<List<String>> part:parts)if(prior.containsKey(part.get(0).get(0)))throw new IOException("legacy snapshot and part conflict");
            if(progress!=null)for(List<List<String>> part:parts)progress.confirm(part.size());
            return Outcome.ALREADY_PRESENT;
        }
        // Preflight all deterministic parts before any write. Never append a
        // conflicted or partly committed part; already-confirmed parts are retained.
        List<List<List<String>>> missing=new ArrayList<>();
        for(List<List<String>> part:parts){
            List<List<String>> found=prior.get(part.get(0).get(0));
            if(found==null)missing.add(part);else if(!found.equals(part))throw new IOException("unit part conflict");
            else if(progress!=null)progress.confirm(part.size());
        }
        for(List<List<String>> part:missing){
            appendConfirmed(part);
            if(progress!=null)progress.confirm(part.size());
        }
        return missing.isEmpty()?Outcome.ALREADY_PRESENT:Outcome.WRITTEN;
    }
    /** Explicitly authorized rendered-list sync: preserve full private scan, append only
     * changed/new list records when older exact same-label evidence is present. */
    public synchronized Outcome publishCapturedUnits(ProvisionalUnitSnapshot snapshot)throws IOException {
        if(!R62DomDelta.eligible(snapshot))return publishProvisional(snapshot);
        R62DomDelta plan=new R62DomDelta(snapshot);
        transport.visitOwnedRows(plan::accept);
        if(plan.originalPresent()){
            if(plan.deltaPresent())throw new IOException("Full and delta snapshot conflict");
            return publishProvisional(snapshot);
        }
        List<List<String>> delta=plan.finish();
        if(plan.deltaPresent()){
            if(!plan.matchesExisting(delta))throw new IOException("Delta history conflict; no write");
            return Outcome.ALREADY_PRESENT;
        }
        if(!plan.hasSavings()||ProvisionalUnitChunks.bytes(delta)>ProvisionalUnitChunks.LIMIT)return publishProvisional(snapshot);
        return appendConfirmed(delta);
    }
    /** Append only new or changed fields in the same bulk account scope. */
    synchronized Outcome publishBulk(ProvisionalUnitSnapshot snapshot)throws IOException {
        return publishBulk(snapshot,new R79BulkUpload.Progress(message -> {}));
    }
    synchronized Outcome publishBulk(ProvisionalUnitSnapshot snapshot,R79BulkUpload.Progress progress)throws IOException {
        if (!R73BulkData.SOURCE.equals(snapshot.rows().get(0).get(10))) throw new IOException("bulk source");
        // No cross-snapshot reconciliation for an unverified account scope.
        if (!R74BulkDelta.eligible(snapshot)) return publishProvisional(snapshot,progress);
        progress.reconcile();
        if(transport instanceof R80BulkIndex.Backend)
            return R80BulkIndex.publish(snapshot,progress,(R80BulkIndex.Backend)transport);
        R74BulkDelta delta = new R74BulkDelta(snapshot);
        transport.visitOwnedRows(delta::observe);
        ProvisionalUnitSnapshot changed = delta.finish();
        if(changed==null){progress.unchanged();return Outcome.ALREADY_PRESENT;}
        return publishProvisional(changed,progress);
    }

    public synchronized Outcome publishProvisionalCategory(ProvisionalCategorySnapshot snapshot)throws IOException {return publishExact(Objects.requireNonNull(snapshot).rows());}
    /** Bounded grouped publication of independently identified provisional snapshots.
     * No snapshot is split, no blind retry, no verified-store access. A transport
     * failure pauses later groups; explicit retry preflights every snapshot again. */
    static final int MAX_GROUP_DRAFTS=128;
    static final long MAX_GROUP_BYTES=1_800_000;
    static long estimatedJsonBytes(List<List<String>> rows){
        // Conservative UTF-16 to JSON UTF-8 upper bound, including escaped cells.
        long total=128;
        for(List<String> row:rows){total+=4;for(String cell:row)total+=3+6L*cell.length();}
        return total;
    }
    public synchronized Map<String,String> publishProvisionalGrouped(List<ProvisionalCategorySnapshot> snapshots){
        Objects.requireNonNull(snapshots);
        if(snapshots.size()>CategoryDraftArchive.MAX_DRAFTS)throw new IllegalArgumentException("draft count");
        Map<String,String> outcomes=new LinkedHashMap<>();Set<String> ids=new HashSet<>();
        for(ProvisionalCategorySnapshot s:snapshots){
            if(s==null||outcomes.put(s.draftKey(),"NOT_ATTEMPTED")!=null||!ids.add(s.rows().get(0).get(0)))throw new IllegalArgumentException("duplicate or null draft");
        }
        List<ProvisionalCategorySnapshot> ordered=new ArrayList<>(snapshots);
        ordered.sort(Comparator.comparingLong(ProvisionalCategorySnapshot::observedAt).thenComparing(s->s.rows().get(0).get(0)));
        List<ProvisionalCategorySnapshot> group=new ArrayList<>();long bytes=0;
        for(ProvisionalCategorySnapshot s:ordered){
            long size=estimatedJsonBytes(s.rows());
            if(size>MAX_GROUP_BYTES){outcomes.put(s.draftKey(),"PAYLOAD_LIMIT");continue;}
            if(group.size()>=MAX_GROUP_DRAFTS||bytes+size>MAX_GROUP_BYTES){
                if(!publishProvisionalGroup(group,outcomes))return Collections.unmodifiableMap(outcomes);
                group.clear();bytes=0;
            }
            group.add(s);bytes+=size;
        }
        if(!group.isEmpty())publishProvisionalGroup(group,outcomes);
        return Collections.unmodifiableMap(outcomes);
    }
    private boolean publishProvisionalGroup(List<ProvisionalCategorySnapshot> group,Map<String,String> outcomes){
        Set<String> ids=new LinkedHashSet<>();for(ProvisionalCategorySnapshot s:group)ids.add(s.rows().get(0).get(0));
        final Map<String,List<List<String>>> prior;
        try{prior=index(transport.readForSnapshots(ids));}
        catch(SheetsRateLimit limited){for(ProvisionalCategorySnapshot s:group)outcomes.put(s.draftKey(),"RATE_LIMITED");return false;}
        catch(IOException|RuntimeException e){for(ProvisionalCategorySnapshot s:group)outcomes.put(s.draftKey(),"READ_FAILED");return false;}
        List<ProvisionalCategorySnapshot> missing=new ArrayList<>();List<List<String>> append=new ArrayList<>();
        for(ProvisionalCategorySnapshot s:group){
            List<List<String>> found=prior.get(s.rows().get(0).get(0));
            if(found==null){missing.add(s);append.addAll(s.rows());}
            else outcomes.put(s.draftKey(),s.rows().equals(found)?"ALREADY_PRESENT":"CONFLICT");
        }
        if(missing.isEmpty())return true;
        // On uncertain append, perform the same readback once, never repeat the append.
        try{transport.appendRaw(append);}
        catch(SheetsRateLimit limited){for(ProvisionalCategorySnapshot s:missing)outcomes.put(s.draftKey(),"RATE_LIMITED");return false;}
        catch(IOException|RuntimeException uncertain){/* verify below */}
        final Map<String,List<List<String>>> after;
        try{after=index(transport.readForSnapshots(ids));}
        catch(SheetsRateLimit limited){for(ProvisionalCategorySnapshot s:missing)outcomes.put(s.draftKey(),"RATE_LIMITED");return false;}
        catch(IOException|RuntimeException e){for(ProvisionalCategorySnapshot s:missing)outcomes.put(s.draftKey(),"UNCONFIRMED");return false;}
        boolean complete=true;
        for(ProvisionalCategorySnapshot s:missing){
            List<List<String>> found=after.get(s.rows().get(0).get(0));
            String status=s.rows().equals(found)?"WRITTEN":found==null?"UNCONFIRMED":"CONFLICT";
            outcomes.put(s.draftKey(),status);if(!"WRITTEN".equals(status))complete=false;
        }
        return complete;
    }
    private Outcome publishExact(List<List<String>> expected)throws IOException {
        if(contains(transport.readForSnapshots(Collections.singleton(expected.get(0).get(0))),expected))return Outcome.ALREADY_PRESENT;
        return appendConfirmed(expected);
    }
    static String readbackCells(String updatedRange,int count) {
        String quoted="'"+SheetsSnapshot.TAB+"'!";
        String bare=SheetsSnapshot.TAB+"!";
        final String cells;
        if(updatedRange.startsWith(quoted))cells=updatedRange.substring(quoted.length());
        else if(updatedRange.startsWith(bare))cells=updatedRange.substring(bare.length());
        else return null;
        Matcher match=Pattern.compile("A([1-9][0-9]{0,6}):L([1-9][0-9]{0,6})").matcher(cells);
        if(!match.matches()||count<=0)return null;
        int start=Integer.parseInt(match.group(1)),end=Integer.parseInt(match.group(2));
        return start>=2&&end<=PagedSheetRead.MAX_ROWS&&end-start+1==count?cells:null;
    }

    private Outcome appendConfirmed(List<List<String>> expected)throws IOException {
        try {if(transport.appendRawAndVerifyRange(expected))return Outcome.WRITTEN;}
        catch(SheetsRateLimit limited){throw limited;}
        catch(IOException uncertain) {
            // A lost reply may follow a committed append. Check once if Sheets permits it.
            try {if(contains(transport.readForSnapshots(Collections.singleton(expected.get(0).get(0))),expected))return Outcome.WRITTEN;}
            catch(SheetsRateLimit limited){limited.addSuppressed(uncertain);throw limited;}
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
        try{transport.appendRaw(missing);}
        catch(SheetsRateLimit limited){throw limited;}
        catch(IOException uncertain){
            try{if(allConfirmed(index(transport.readForSnapshots(expected.keySet())),expected))return new BatchOutcome(expected.size()-already,already);}
            catch(SheetsRateLimit limited){limited.addSuppressed(uncertain);throw limited;}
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

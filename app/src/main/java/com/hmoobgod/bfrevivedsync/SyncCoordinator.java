package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;
import com.hmoobgod.bfrevivedsync.SnapshotMerge.*;

/** Single-writer orchestration. Source must establish authenticated ownership, permitted
 * display/export access, stable identities and truthful PageBatch coverage before use.
 * No live source is registered until these requirements are verified. */
public final class SyncCoordinator {
    public interface Stores { HistoryBackend open(String account, Category category) throws IOException; }
    public interface Source { Observation read(Category category) throws IOException; }
    public static final class Observation {
        final PageBatch pages; final String source;
        public Observation(PageBatch pages, String source) {
            this.pages=Objects.requireNonNull(pages);
            if(source==null||source.trim().isEmpty()||source.length()>128)throw new IllegalArgumentException("source");
            this.source=source;
        }
    }
    public enum Local { SAVED, NO_SAVED_DATA, SAVED_HISTORY, CAPTURE_FAILED, STORAGE_FAILED }
    public enum Remote { NOT_ATTEMPTED, CONFIRMED, FAILED }
    public static final class CategoryResult {
        public final Local local; public final Remote remote;
        public final int records, uploaded, alreadyPresent;
        CategoryResult(Local local,Remote remote,int records,int uploaded,int alreadyPresent){
            this.local=local;this.remote=remote;this.records=records;this.uploaded=uploaded;this.alreadyPresent=alreadyPresent;
        }
    }
    public static final class Report {
        public final Map<Category,CategoryResult> categories;
        Report(Map<Category,CategoryResult> values){categories=Collections.unmodifiableMap(new EnumMap<>(values));}
        public int confirmedSnapshots(){int n=0;for(CategoryResult r:categories.values())n+=r.uploaded+r.alreadyPresent;return n;}
        public int failures(){int n=0;for(CategoryResult r:categories.values())if(r.local==Local.CAPTURE_FAILED||r.local==Local.STORAGE_FAILED||r.remote==Remote.FAILED)n++;return n;}
    }
    private final Stores stores;
    private final SheetsWriter writer;
    public SyncCoordinator(Stores stores,SheetsWriter writer){this.stores=Objects.requireNonNull(stores);this.writer=writer;}
    private static void requireAccount(String account){if(account==null||account.trim().isEmpty())throw new IllegalArgumentException("account");}
    /** Used by the Android retry control. Never contacts the game or invents an observation. */
    public synchronized Report uploadSaved(String account){
        requireAccount(account);if(writer==null)throw new IllegalStateException("Authorized writer required");
        Map<Category,CategoryResult> results=new EnumMap<>(Category.class);
        for(Category category:Category.values()){
            try{
                HistoryBackend history=stores.open(account,category);
                List<EvidenceStore.State> states=checkedHistory(history,account,category);
                if(states.isEmpty()){results.put(category,new CategoryResult(Local.NO_SAVED_DATA,Remote.NOT_ATTEMPTED,0,0,0));continue;}
                results.put(category,publish(states,Local.SAVED_HISTORY));
            }catch(IOException|RuntimeException e){results.put(category,new CategoryResult(Local.STORAGE_FAILED,Remote.NOT_ATTEMPTED,0,0,0));}
        }
        return new Report(results);
    }
    /** Owner-authorized provisional observations only. Never opens verified stores,
     * promotes a route to an account/copy identity, or executes a game request. */
    public synchronized SheetsWriter.Outcome publishProvisionalUnits(ProvisionalUnitSnapshot snapshot)throws IOException {
        if(writer==null)throw new IllegalStateException("Authorized writer required");
        return writer.publishProvisional(Objects.requireNonNull(snapshot));
    }
    /** Independently publish each immutable provisional category, no verified journal use. */
    public synchronized Map<String,String> publishProvisionalCategories(List<ProvisionalCategorySnapshot> snapshots){
        if(writer==null)throw new IllegalStateException("Authorized writer required");
        Map<String,String> result=new LinkedHashMap<>();
        for(ProvisionalCategorySnapshot s:snapshots){if(s==null||result.containsKey(s.draftKey()))throw new IllegalArgumentException("duplicate draft");result.put(s.draftKey(),"NOT_ATTEMPTED");}
        for(ProvisionalCategorySnapshot s:snapshots){try{result.put(s.draftKey(),writer.publishProvisionalCategory(s).name());}catch(IOException|RuntimeException e){result.put(s.draftKey(),"FAILED");}}
        return Collections.unmodifiableMap(result);
    }
    /** All captured categories, not a live fetch. Missing categories stay NOT_CAPTURED. */
    public synchronized Map<String,String> publishCaptured(ProvisionalUnitSnapshot units,List<ProvisionalCategorySnapshot> categories){
        if(writer==null)throw new IllegalStateException("Authorized writer required");
        Objects.requireNonNull(categories);Set<String> seen=new HashSet<>();
        for(ProvisionalCategorySnapshot s:categories)if(s==null||!seen.add(s.draftKey()))throw new IllegalArgumentException("duplicate or null category");
        Map<String,String> result=new LinkedHashMap<>();for(Category c:Category.values())result.put(c.name(),"NOT_CAPTURED");
        if(units!=null){try{result.put("UNITS",writer.publishProvisional(units).name());}catch(IOException|RuntimeException e){result.put("UNITS","FAILED");}}
        Map<String,String> outcomes=publishProvisionalCategories(categories);
        for(ProvisionalCategorySnapshot s:categories){String outcome=outcomes.get(s.draftKey()),prior=result.get(s.category);
            if(prior==null||"NOT_CAPTURED".equals(prior))result.put(s.category,outcome);
            else if(!prior.equals(outcome))result.put(s.category,"MIXED_RESULTS");
            if(s.tab!=null)result.put(s.draftKey(),outcome);
        }return Collections.unmodifiableMap(result);
    }
    /** Production captured-data route: groups many independent detail drafts; unit
     * snapshot retains its existing single-snapshot readback. No game requests. */
    public synchronized Map<String,String> publishCapturedGrouped(ProvisionalUnitSnapshot units,List<ProvisionalCategorySnapshot> categories){
        if(writer==null)throw new IllegalStateException("Authorized writer required");
        Objects.requireNonNull(categories);Set<String> seen=new HashSet<>();
        if(categories.size()>CategoryDraftArchive.MAX_DRAFTS)throw new IllegalArgumentException("draft count");
        for(ProvisionalCategorySnapshot s:categories)if(s==null||!seen.add(s.draftKey()))throw new IllegalArgumentException("duplicate or null draft");
        Map<String,String> result=new LinkedHashMap<>();
        result.put("UNITS","NOT_CAPTURED");
        if(units!=null){try{result.put("UNITS",writer.publishCapturedUnits(units).name());}catch(IOException|RuntimeException e){result.put("UNITS","FAILED");}}
        result.putAll(writer.publishProvisionalGrouped(categories));
        return Collections.unmodifiableMap(result);
    }
    /** Bounded, local-only UI summary; counts drafts, not owned items. */
    public static String capturedSummary(Map<String,String> outcomes){
        Map<String,Integer> counts=new TreeMap<>();StringBuilder issues=new StringBuilder();int n=0;
        for(Map.Entry<String,String> e:outcomes.entrySet()){
            if(e.getKey().equals("UNITS"))continue;
            counts.merge(e.getValue(),1,Integer::sum);
            if(!Arrays.asList("WRITTEN","ALREADY_PRESENT").contains(e.getValue())&&n++<12)issues.append("\n").append(e.getKey()).append(": ").append(e.getValue());
        }
        return "Units: "+outcomes.get("UNITS")+"\nNon-unit draft outcomes: "+counts+(n>0?"\nUnconfirmed or failed drafts (first 12):"+issues:"");
    }
    /** Future verified source entry point. A failed capture never publishes old data as fresh.
     * Save each category atomically before any remote operation; retry via uploadSaved. */
    public synchronized Report syncAll(String account,Source source){
        requireAccount(account);Objects.requireNonNull(source);
        Map<Category,CategoryResult> results=new EnumMap<>(Category.class);
        for(Category category:Category.values()){
            final Observation observation;final Snapshot incoming;
            try{
                observation=Objects.requireNonNull(source.read(category));incoming=observation.pages.snapshot();
                if(!account.equals(incoming.accountKey)||category!=incoming.category)throw new IllegalArgumentException("wrong scope");
                // No evidence of membership in an empty partial response. Do not create a fresh observation.
                if(incoming.coverage==Coverage.PARTIAL&&incoming.records.isEmpty())throw new IllegalArgumentException("empty partial");
            }catch(IOException|RuntimeException e){results.put(category,new CategoryResult(Local.CAPTURE_FAILED,Remote.NOT_ATTEMPTED,0,0,0));continue;}
            try{
                HistoryBackend history=stores.open(account,category);
                checkedHistory(history,account,category);
                new EvidenceStore(history,account,category).accept(incoming,observation.source);
                List<EvidenceStore.State> states=checkedHistory(history,account,category);
                results.put(category,publish(states,Local.SAVED));
            }catch(IOException|RuntimeException e){results.put(category,new CategoryResult(Local.STORAGE_FAILED,Remote.NOT_ATTEMPTED,0,0,0));}
        }
        return new Report(results);
    }
    private CategoryResult publish(List<EvidenceStore.State> states,Local local){
        int records=states.get(states.size()-1).snapshot.records.size();
        if(writer==null)return new CategoryResult(local,Remote.NOT_ATTEMPTED,records,0,0);
        try {
            SheetsWriter.BatchOutcome outcome=writer.publishBatch(states);
            return new CategoryResult(local,Remote.CONFIRMED,records,outcome.written,outcome.alreadyPresent);
        }catch(IOException|RuntimeException e){return new CategoryResult(local,Remote.FAILED,records,0,0);}
    }
    static List<EvidenceStore.State> checkedHistory(HistoryBackend history,String account,Category category)throws IOException{
        List<EvidenceStore.State> states=history.history();
        for(EvidenceStore.State state:states){if(!account.equals(state.snapshot.accountKey)||category!=state.snapshot.category)throw new IOException("stored scope mismatch");}
        return states;
    }
}

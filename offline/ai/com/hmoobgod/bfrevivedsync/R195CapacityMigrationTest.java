package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundleTest.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;

/** Fictional values at the R194 observed dimensions, never the owner's rows. */
public final class R195CapacityMigrationTest {
    static final long OCCUPIED=8868779L;
    static void budget(AiPackedBatchTest.Remote r,long occupied)throws IOException{
        Grid g=r.grids.get(1);r.grids.put(1,new Grid(1,Math.toIntExact(g.rows+occupied-r.inspect().cells),1,"manual"));
        check(r.inspect().cells==occupied);
    }
    static void capacityRefusal()throws Exception{
        Map<String,List<List<String>>> old=AiPackedPublicationTest.tables(20,30,294,false);
        AiPackedBatchTest.Remote r=new AiPackedBatchTest.Remote(old);budget(r,9999999);
        AiPackedBundle.Proof prior=AiPackedBundle.verify(r.old,r);r.source=hex('e');r.revision=334;
        Map<String,List<List<String>>> target=AiSegmentedPublicationTest.update(old,334,0);
        int reads=r.rangeReads;
        try{AiSegmentedPlanner.plan(prior,r.inspect(),r,target,"blocked",334);throw new AssertionError("capacity accepted");}
        catch(AiWorkbookCapacity.Exceeded expected){check(expected.allocated==9999999&&expected.additional>1);}
        check(r.rangeReads==reads&&r.writes==0&&r.alloc==0&&r.pointer.equals(prior.observed.pointer));
        System.out.println("R195 capacity refusal: 0 additional retained-row reads, 0 writes PASS");
    }
    static Map<String,List<List<String>>> fixture(){
        Map<String,List<List<String>>> t=AiPackedPublicationTest.tables(2624,6853,402,true);
        List<List<String>> detail=t.get("Unit details"),full=new ArrayList<>();
        for(int i=0;i<detail.size();i++){
            List<String> row=detail.get(i);full.add(row);
            if(i>0&&row.get(1).equals("dual_bb")&&Integer.parseInt(row.get(0))<=316)
                full.add(Arrays.asList(row.get(0),"extra_field","","UNKNOWN","",""));
        }
        t.put("Unit details",full);
        for(int i=0;i<17;i++)t.get("Equipment").add(Arrays.asList("1","2","UNKNOWN","","","","",""));
        for(int i=74;i<79;i++){List<String> row=new ArrayList<>(Collections.nCopies(15,""));row.set(0,Integer.toString(i));row.set(2,"UNKNOWN");t.get("Sphere availability").add(row);}
        for(int i=351;i<=385;i++)t.get("Sphere catalog").add(Arrays.asList(Integer.toString(i),"name","Synthetic","LAST_RECORDED","10"));
        return t;
    }
    static void scale()throws Exception{
        Map<String,List<List<String>>> old=fixture();
        int[] rows={2625,2678,20,79,386,401,2625,194825};int i=0;
        long legacy=0;for(String name:NAMES){List<List<String>> t=old.get(name);check(t.size()==rows[i++]);legacy+=(long)t.size()*t.get(0).size();}
        AiPackedBatchTest.Remote r=new AiPackedBatchTest.Remote(old);budget(r,OCCUPIED);r.revision=402;r.old.put("source_revision",402);r.old.put("proof_scope","FOREGROUND_CONFIRMED_LEDGER");r.foregroundSchema=true;r.pointer=text(r.old);
        AiPackedBundle.Proof prior=AiPackedBundle.verify(r.old,r);r.source=hex('e');r.revision=403;
        Map<String,List<List<String>>> target=AiSegmentedPublicationTest.update(old,403,1);r.decoder=AiPackedPublicationTest.decoder(target.get("Unit details"));
        long start=System.nanoTime();AiCompactPublication.Plan p=AiSegmentedPlanner.plan(prior,r.inspect(),r,target,"r195-migration",403);
        long added=AiSegmentedPublicationTest.added(p);int segments=0;long physical=0,packed=0;
        for(Map.Entry<?,?> e:map(p.candidate.get("segments")).entrySet())for(Object part:list(e.getValue())){Map<?,?> ref=map(part);long n=num(ref.get("rows"))*num(ref.get("cols"));physical+=n;segments++;if(e.getKey().equals(AiSegmentedBundle.PACKED))packed+=n;}
        check(added<=10000000-OCCUPIED&&legacy>10000000-OCCUPIED);check(p.all.containsAll(prior.observed.grids.values()));check(r.writes==0&&r.alloc==0);check(packed<194825L*6);check(segments<=96);
        System.out.printf(Locale.ROOT,"R195 migration preview: legacy_cells=%d packed_detail_cells=%d active_physical_cells=%d added=%d remaining=%d segments=%d host_plan_ms=%d PASS%n",legacy,packed,physical,added,10000000-OCCUPIED-added,segments,(System.nanoTime()-start)/1000000);
        // Materialize only the synthetic backend, then verify the complete logical bundle.
        AiSegmentedPublicationTest.materialize(p,r);AiPackedBundle.Proof proven=AiPackedBundle.verify(p.candidate,r);check(proven.foreground&&proven.segments.size()==8);
        r.revision=404;r.source=hex('f');Map<String,List<List<String>>> next=AiSegmentedPublicationTest.update(target,404,1);
        AiPackedBundle.Proof historical=AiPackedBundle.verifyPrior(p.candidate,r);r.decoder=AiPackedPublicationTest.decoder(next.get("Unit details"));int reads=r.rangeReads;int writes=r.writes;AiCompactPublication.Plan q=AiSegmentedPlanner.plan(historical,r.inspect(),r,next,"r195-delta",404);
        int retainedReads=r.rangeReads-reads;long delta=AiSegmentedPublicationTest.added(q);check(delta<added&&r.rangeReads>reads&&r.writes==writes);
        // A digest match is not sufficient if a retained row changes after prior proof.
        Map<?,?> ref=historical.segments.get("Current roster").get(0);int sid=integer(ref.get("sheetId"));List<String> saved=r.data.get(sid).get(1);List<String> bad=new ArrayList<>(saved);bad.set(2,"corrupt");r.data.get(sid).set(1,bad);
        refuse(()->AiSegmentedPlanner.plan(historical,r.inspect(),r,next,"r195-delta",404));check(r.writes==writes);r.data.get(sid).set(1,saved);
        System.out.printf(Locale.ROOT,"R195 small delta preview: added=%d remaining=%d retained_literal_range_reads=%d; corruption refused PASS%n",delta,10000000-r.inspect().cells-delta,retainedReads);
    }
    public static void main(String[] args)throws Exception{capacityRefusal();scale();System.out.println("R195 assertions="+assertions+" PASS");}
}

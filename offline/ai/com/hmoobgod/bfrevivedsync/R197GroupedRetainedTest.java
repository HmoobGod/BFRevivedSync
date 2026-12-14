package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundleTest.*;

/** Compare identical planned literal ranges using sequential and grouped fixtures. */
public final class R197GroupedRetainedTest {
    static final class Reader implements Backend {
        final AiPackedBatchTest.Remote r;final boolean grouped;int requests,ranges;boolean move,truncate;
        Reader(AiPackedBatchTest.Remote r,boolean grouped){this.r=r;this.grouped=grouped;}
        public Observation inspect()throws IOException{return r.inspect();}
        public boolean foregroundSchema(){return r.foregroundSchema();}
        public AiCompactDetails.Rows rows(int id)throws IOException{return (a,n,sink)->{r.rows(id).read(a,truncate?n-1:n,sink);};}
        public void compareRetained(List<AiStagePlan.Chunk> chunks)throws IOException{
            require(chunks.size()<=2&&!chunks.isEmpty(),"group limit");requests+=grouped?1:chunks.size();ranges+=chunks.size();
            for(AiStagePlan.Chunk c:chunks){require(c.rows.size()*c.width()<=AiStagePlan.MAX_CELLS,"cell cap");try{c.rawBytes();throw new AssertionError("retained write payload");}catch(NullPointerException expected){}}
            Backend.super.compareRetained(chunks);if(move)r.revision++;
        }
    }
    public static void main(String[] args)throws Exception{
        Map<String,List<List<String>>> old=R195CapacityMigrationTest.fixture();AiPackedBatchTest.Remote r=new AiPackedBatchTest.Remote(old);R195CapacityMigrationTest.budget(r,R195CapacityMigrationTest.OCCUPIED);
        r.revision=402;r.old.put("source_revision",402);r.old.put("proof_scope","FOREGROUND_CONFIRMED_LEDGER");r.foregroundSchema=true;r.pointer=text(r.old);
        AiPackedBundle.Proof prior=AiPackedBundle.verify(r.old,r);r.source=hex('e');r.revision=403;
        Map<String,List<List<String>>> target=AiSegmentedPublicationTest.update(old,403,1);r.decoder=AiPackedPublicationTest.decoder(target.get("Unit details"));
        AiCompactPublication.Plan p=AiSegmentedPlanner.plan(prior,r.inspect(),r,target,"r197-migration",403);AiSegmentedPublicationTest.materialize(p,r);
        r.revision=404;r.source=hex('f');AiPackedBundle.Proof historical=AiPackedBundle.verifyPrior(p.candidate,r);
        Map<String,List<List<String>>> next=AiSegmentedPublicationTest.update(target,404,1);r.decoder=AiPackedPublicationTest.decoder(next.get("Unit details"));
        Reader a=new Reader(r,false),b=new Reader(r,true);int writes=r.writes;long start=System.nanoTime();
        AiCompactPublication.Plan q=AiSegmentedPlanner.plan(historical,r.inspect(),a,next,"r197-delta",404);long baseline=(System.nanoTime()-start)/1000000;start=System.nanoTime();
        AiCompactPublication.Plan z=AiSegmentedPlanner.plan(historical,r.inspect(),b,next,"r197-delta",404);long grouped=(System.nanoTime()-start)/1000000;
        check(q.pointer.equals(z.pointer)&&q.fingerprint.equals(z.fingerprint)&&q.additions.equals(z.additions));check(a.ranges==b.ranges&&a.requests==a.ranges&&b.requests==(a.ranges+1)/2&&b.requests<a.requests);check(r.writes==writes);
        System.out.printf(Locale.ROOT,"R197 retained range comparison: ranges=%d sequential_requests=%d grouped_simulated_requests=%d baseline_host_ms=%d grouped_host_ms=%d allocation_cells=%d identical_plan PASS%n",a.ranges,a.requests,b.requests,baseline,grouped,AiSegmentedPublicationTest.added(z));
        int id=integer(historical.segments.get("Current roster").get(0).get("sheetId"));List<String> saved=r.data.get(id).get(1),bad=new ArrayList<>(saved);bad.set(2,"corrupt");r.data.get(id).set(1,bad);
        refuse(()->AiSegmentedPlanner.plan(historical,r.inspect(),new Reader(r,true),next,"r197-delta",404));r.data.get(id).set(1,saved);
        Reader truncated=new Reader(r,true);truncated.truncate=true;refuse(()->AiSegmentedPlanner.plan(historical,r.inspect(),truncated,next,"r197-delta",404));
        Reader moving=new Reader(r,true);moving.move=true;refuse(()->AiSegmentedPlanner.plan(historical,r.inspect(),moving,next,"r197-delta",404));check(r.writes==writes);
        System.out.println("R197 corruption, short response, changed revision refused; assertions="+assertions+" PASS");
    }
}

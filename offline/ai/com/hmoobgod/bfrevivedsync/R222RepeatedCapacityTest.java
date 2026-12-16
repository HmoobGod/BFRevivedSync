package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundleTest.*;

/** Fictional large workbook; no network, real account rows or deletion. */
public final class R222RepeatedCapacityTest {
    static final long BASE=7_500_000L;
    static Map<String,List<List<String>>> next(Map<String,List<List<String>>> prior,int revision,int copy)throws IOException{
        Map<String,List<List<String>>> t=new TreeMap<>(prior);
        List<List<String>> meta=new ArrayList<>();
        for(List<String> row:prior.get("Metadata"))meta.add(row.get(0).equals("ledger_revision")||row.get(0).equals("final_revision")?Arrays.asList(row.get(0),Integer.toString(revision)):row);
        t.put("Metadata",meta);
        if(copy>0){
            List<List<String>> builds=new ArrayList<>(prior.get("Unit builds"));List<String> build=new ArrayList<>(builds.get(copy));build.set(build.size()-1,Integer.toString(revision));builds.set(copy,build);t.put("Unit builds",builds);
            List<List<String>> details=new ArrayList<>(prior.get("Unit details"));boolean changed=false;
            for(int i=1;i<details.size();i++){List<String> row=details.get(i);if(row.get(0).equals(Integer.toString(copy))&&row.get(1).equals("field0")){List<String> edit=new ArrayList<>(row);edit.set(2,Integer.toString(revision));details.set(i,edit);changed=true;break;}}
            check(changed);t.put("Unit details",details);
        }
        return t;
    }
    public static void main(String[] args)throws Exception{
        Map<String,List<List<String>>> target=AiPackedPublicationTest.tables(4000,9500,294,true);
        AiPackedBatchTest.Remote r=new AiPackedBatchTest.Remote(target);R195CapacityMigrationTest.budget(r,BASE);
        AiPackedBundle.Proof prior=AiPackedBundle.verify(r.old,r);Map<?,?> pointer=r.old;
        long logical=0;for(List<List<String>> table:target.values())logical+=(long)table.size()*table.get(0).size();
        long initial=0,peak=BASE;int[] copies={1,0,1700,3900};
        for(int i=0;i<copies.length;i++){
            int rev=300+i;r.revision=rev;r.source=hex((char)('a'+i));
            if(i>0)prior=AiPackedBundle.verifyPrior(pointer,r);
            target=next(target,rev,copies[i]);r.decoder=AiPackedPublicationTest.decoder(target.get("Unit details"));
            long before=r.inspect().cells;int posts=r.posts;
            AiCompactPublication.Plan plan=AiSegmentedPlanner.plan(prior,r.inspect(),r,target,"repeat-"+i,rev);
            check(r.posts==posts);
            for(Object raw:list(plan.candidate.get("tables"))){Map<?,?> m=map(raw);List<List<String>> rows=target.get(str(m.get("name")));check(num(m.get("rows"))==rows.size()&&num(m.get("cols"))==rows.get(0).size()&&m.get("sha256").equals(AiStagePlan.tableDigest(rows)));}
            long added=AiSegmentedPublicationTest.added(plan);
            if(i==2){
                File dir=Files.createTempDirectory("repeat-capacity").toFile();try{
                    File file=new File(dir,"plan");AiCompactPublicationTest.Journal journal=new AiCompactPublicationTest.Journal(new File(dir,"journal"));
                    r.fault=r.batches+1;refuse(()->AiCompactRecovery.startObserved(file,plan,r,journal));
                    check(journal.load().pending&&r.pointer.equals(plan.base.pointer));check(r.inspect().cells==before+added);
                    AiCompactRecovery.resumeObserved(file,r,journal);int completed=r.posts;AiCompactRecovery.resumeObserved(file,r,journal);check(r.posts==completed&&!journal.load().pending);
                }finally{for(File f:dir.listFiles())require(f.delete(),"test cleanup");require(dir.delete(),"test cleanup directory");}
                r.retained.addAll(r.grids.keySet());r.retained.remove(99);
            }else AiSegmentedPublicationTest.materialize(plan,r);
            check(added>0&&r.inspect().cells==before+added&&r.inspect().cells<=AiWorkbookCapacity.LIMIT);check(r.grids.values().containsAll(plan.base.grids.values()));check(plan.pointer.equals(r.pointer));pointer=plan.candidate;
            if(i==0){initial=added;check(initial<logical/2);}else {check(added<initial);if(copies[i]==0)check(added==target.get("Metadata").size()*2L);}
            peak=Math.max(peak,r.inspect().cells);System.out.printf(Locale.ROOT,"R222 generation=%d logical_cells=%d added=%d allocated=%d free=%d%n",i+1,logical,added,peak,AiWorkbookCapacity.LIMIT-peak);
        }
        R195CapacityMigrationTest.budget(r,AiWorkbookCapacity.LIMIT-1);r.revision=310;r.source=hex('e');
        AiPackedBundle.Proof historical=AiPackedBundle.verifyPrior(pointer,r);Map<String,List<List<String>>> changed=next(target,310,2);int posts=r.posts,reads=r.rangeReads;
        try{AiSegmentedPlanner.plan(historical,r.inspect(),r,changed,"repeat-blocked",310);throw new AssertionError("capacity bypass");}catch(AiWorkbookCapacity.Exceeded e){check(e.allocated==AiWorkbookCapacity.LIMIT-1&&e.additional>1);}
        check(r.posts==posts&&r.rangeReads==reads&&r.pointer.equals(historical.observed.pointer));
        System.out.printf(Locale.ROOT,"R222 assertions=%d peak=%d retained legacy and superseded grids; recovery and capacity refusal PASS%n",assertions,peak);
    }
}

package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactDetails.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundleTest.*;

/** Host synthetic migration and durable recovery using the shared Android writer. */
public final class AiPackedPublicationTest {
    static Map<String,List<List<String>>> tables(int current,int total,int rev,boolean flag){
        Map<String,List<List<String>>> t=direct();
        for(String name:Arrays.asList("Current roster","Unit builds")){
            List<List<String>> rows=t.get(name);List<String> header=rows.get(0);int w=name.equals("Current roster")?10:68;while(header.size()<w)header.add("col"+header.size());rows.remove(1);
            for(int i=1;i<=current;i++){List<String> r=new ArrayList<>(Collections.nCopies(w,""));r.set(0,Integer.toString(i));r.set(1,"123");r.set(2,"Synthetic");if(w==10)r.set(3,"Current");rows.add(r);}
        }
        List<List<String>> equipment=rows(new String[]{"copy_id","slot","state","assignment_recorded_at","e","f","g","h"});for(int i=1;i<=current;i++)equipment.add(Arrays.asList(Integer.toString(i),"1","UNKNOWN","","","","",""));for(int i=0;i<36;i++)equipment.add(Arrays.asList("1","2","UNKNOWN","","","","",""));t.put("Equipment",equipment);
        List<List<String>> spheres=rows(new String[]{"sphere_id","available_now","availability_state"});while(spheres.get(0).size()<15)spheres.get(0).add("col"+spheres.get(0).size());for(int i=1;i<(flag?74:72);i++){List<String> r=new ArrayList<>(Collections.nCopies(15,""));r.set(0,Integer.toString(i));r.set(2,"UNKNOWN");spheres.add(r);}t.put("Sphere availability",spheres);
        List<List<String>> catalog=rows(new String[]{"sphere_id","field","value","state","recorded_at"});for(int i=1;i<=350;i++)catalog.add(Arrays.asList(Integer.toString(i),"name","Synthetic","LAST_RECORDED","10"));t.put("Sphere catalog",catalog);
        List<List<String>> squads=rows(new String[]{"copy_id","position","slot_state","leader_state"});while(squads.get(0).size()<11)squads.get(0).add("col"+squads.get(0).size());for(int i=1;i<=400;i++){List<String> r=new ArrayList<>(Collections.nCopies(11,""));r.set(0,"1");r.set(1,Integer.toString(i));r.set(2,"UNKNOWN");r.set(3,"UNKNOWN");squads.add(r);}t.put("Squads",squads);
        List<List<String>> detail=new ArrayList<>();detail.add(HEADER);
        for(int i=1;i<=total;i++){String id=Integer.toString(i);for(int f=0;f<28+(flag&&i<=current?1:0);f++)detail.add(Arrays.asList(id,f==28?"dual_bb":"field"+f,f==0?"150":"",(i<=current?"":"HISTORICAL_")+(f==0?"LAST_RECORDED":"UNKNOWN"),f==0?"10":"",f==0?"fixture":""));}t.put("Unit details",detail);
        for(List<String> r:t.get("Metadata")){if(r.get(0).equals("ledger_revision")||r.get(0).equals("final_revision"))r.set(1,Integer.toString(rev));if(r.get(0).equals("membership_count"))r.set(1,Integer.toString(current));}t.get("Metadata").add(Arrays.asList("historical_copy_count",Integer.toString(total-current)));for(int i=0;i<12;i++)t.get("Metadata").add(Arrays.asList("padding"+i,""));return t;
    }
    static AiPackedDetails.Decoder decoder(List<List<String>> detail){Map<String,List<List<String>>> groups=new HashMap<>();for(int i=0;i<detail.size();){int end=i+1;while(i>0&&end<detail.size()&&detail.get(i).get(0).equals(detail.get(end).get(0)))end++;List<List<String>> group=detail.subList(i,end);groups.put(text(group),group);i=end;}return payload->{List<List<String>> group=groups.get(payload);require(group!=null,"unknown fixture payload");return group;};}
    static class Remote implements AiCompactPublication.Backend {
        final Map<Integer,Grid> grids=new TreeMap<>();final Map<Integer,List<List<String>>> data=new HashMap<>();final Set<Integer> retained=new HashSet<>();Map<String,Object> old;String pointer,source=hex('d');long revision=294;int mutations,alloc,writes,fail=-1,sourceChecks;boolean moved,foregroundSchema,allowForeground;AiPackedDetails.Decoder decoder;
        Remote(Map<String,List<List<String>>> tables,long occupied)throws IOException{
            grids.put(99,new Grid(99,1,1,"pointer"));List<Object> refs=new ArrayList<>();int id=100;long cells=1;
            for(Map.Entry<String,List<List<String>>> e:tables.entrySet()){List<List<String>> r=e.getValue();Grid g=new Grid(id++,r.size(),r.get(0).size(),"stage:old");grids.put(g.id,g);data.put(g.id,r);retained.add(g.id);cells+=(long)g.rows*g.cols;Map<String,Object> ref=entry(g,h(r));ref.put("name",e.getKey());refs.add(ref);}
            require(occupied>cells,"fixture shape");grids.put(1,new Grid(1,(int)(occupied-cells),1,"manual"));old=obj("schema",AiPackedBundle.LEGACY,"generation","old","proof_scope","OFFLINE_SYNTHETIC_ONLY","source_revision",294,"source_sha256",source,"membership_sha256",hex('b'),"roster_sha256",hex('c'),"tables",refs);pointer=text(old);
        }
        public Observation inspect()throws IOException{return new Observation(pointer,source,revision,new ArrayList<>(grids.values()));}
        public Rows rows(int id)throws IOException{return (start,n,sink)->{if(id==99){require(start==0&&n==1,"pointer range");sink.row(Collections.singletonList(pointer));return;}List<List<String>> rows=data.get(id);require(rows!=null&&start>=0&&n>0&&(long)start+n<=rows.size(),"fixture range");for(int i=start;i<start+n;i++)sink.row(rows.get(i));};}
        public boolean foregroundSchema(){return foregroundSchema;}
        public boolean allowsForegroundPublication(){return allowForeground;}
        public AiPackedDetails.Decoder packedDecoder(){return decoder;}
        public void verifySource(long rev,String sha)throws IOException{sourceChecks++;require(!moved&&revision==rev&&source.equals(sha),"fixture source changed");}
        void after()throws IOException{if(mutations++==fail){fail=-1;throw new IOException("lost acknowledgement");}}
        public void allocate(List<Grid> additions)throws IOException{for(Grid g:additions){require(!grids.containsKey(g.id),"duplicate allocation");grids.put(g.id,g);data.put(g.id,new ArrayList<>(Collections.nCopies(g.rows,Collections.nCopies(g.cols,""))));}alloc++;after();}
        public void write(AiStagePlan.Chunk c)throws IOException{require(!retained.contains(c.sheet),"retained grid write");if(c.sheet==99)pointer=c.rows.get(0).get(0);else for(int i=0;i<c.rows.size();i++){require(data.get(c.sheet).get(c.start+i).stream().allMatch(String::isEmpty),"duplicate write");data.get(c.sheet).set(c.start+i,new ArrayList<>(c.rows.get(i)));}writes++;after();}
    }
    static void run(boolean scale)throws Exception{
        long start=System.nanoTime();int before=scale?3345:2,oldTotal=scale?5867:3,now=scale?2267:1,total=scale?6180:4;
        Map<String,List<List<String>>> old=tables(before,oldTotal,294,false),target=tables(now,total,334,true);Remote r=new Remote(old,9_388_334L);AiPackedBundle.Proof prior=AiPackedBundle.verify(r.old,r);
        r.source=hex('e');r.revision=334;r.decoder=decoder(target.get("Unit details"));Observation base=r.inspect();
        // Restart after the ledger advanced: old pointer is still the published
        // historical generation, not proof of the new source.
        refuse(()->AiPackedBundle.verify(r.old,r));
        AiPackedBundle.Proof restored=AiPackedBundle.verifyPrior(r.old,r);
        check(restored.revision==294&&restored.observed.same(base));
        r.revision=294;refuse(()->AiPackedBundle.verifyPrior(r.old,r));r.revision=334;
        Map<?,?> oldDetail=map(list(r.old.get("tables")).stream().filter(v->"Unit details".equals(((Map<?,?>)v).get("name"))).findFirst().get());
        List<List<String>> oldDetailRows=r.data.get(integer(oldDetail.get("sheetId")));List<String> oldValue=oldDetailRows.get(1);
        List<String> corrupt=new ArrayList<>(oldValue);corrupt.set(2,"tampered");oldDetailRows.set(1,corrupt);
        refuse(()->AiPackedBundle.verifyPrior(r.old,r));oldDetailRows.set(1,oldValue);
        AiCompactPublication.Plan p=AiPackedPlanner.plan(restored,base,target,"packed",334);
        long cells=0;for(Grid g:p.additions)cells+=(long)g.rows*g.cols;check(cells<611666&&p.all.containsAll(base.grids.values()));Map<?,?> physical=map(p.candidate.get("packed_details"));check(integer(physical.get("rows"))==total+2);check(r.pointer.equals(base.pointer)&&r.writes==0);
        // The full physical budget is checked even when the filler grid is inactive.
        Grid filler=r.grids.get(1);r.grids.put(1,new Grid(1,filler.rows+(int)(611666-cells)+1,1,"manual"));
        // Existing prior receipt cannot authorize a changed physical layout.
        refuse(()->AiPackedPlanner.plan(prior,r.inspect(),target,"refuse",334));
        r.source=hex('d');r.revision=294;AiPackedBundle.Proof constrained=AiPackedBundle.verify(r.old,r);r.source=hex('e');r.revision=334;
        try{AiPackedPlanner.plan(constrained,r.inspect(),target,"too-large",334);throw new AssertionError("capacity accepted");}catch(AiWorkbookCapacity.Exceeded expected){check(expected.additional>0);}
        r.grids.put(1,filler);

        File dir=Files.createTempDirectory("packed-publication").toFile();try{
            File plan=new File(dir,"plan.bin");AiCompactPublicationTest.Journal journal=new AiCompactPublicationTest.Journal(new File(dir,"journal"));r.fail=scale?Math.min(18,p.total()-2):p.total()-1;
            refuse(()->AiCompactRecovery.startObserved(plan,p,r,journal));check(journal.load().pending);if(scale)check(r.pointer.equals(base.pointer));
            AiCompactRecovery.resumeObserved(plan,r,journal);check(r.alloc==1&&r.writes==p.total()-1&&r.pointer.equals(p.pointer));int writes=r.writes;AiCompactRecovery.resumeObserved(plan,r,journal);check(r.writes==writes&&!journal.load().pending);
            AiPackedBundle.Proof proof=AiPackedBundle.verify(p.candidate,r);check(proof.revision==334);for(Object ref:list(p.candidate.get("tables"))){Map<?,?> t=map(ref);String name=str(t.get("name"));if(!name.equals("Unit details"))check(r.data.get(integer(t.get("sheetId"))).equals(target.get(name)));}
            for(Object ref:list(r.old.get("tables"))){Map<?,?> t=map(ref);check(r.data.get(integer(t.get("sheetId"))).equals(old.get(str(t.get("name")))));}
            int sid=integer(physical.get("sheetId"));List<List<String>> data=r.data.get(sid);List<String> save=data.get(2);data.set(2,Arrays.asList(save.get(0),"99",save.get(2)));refuse(()->AiPackedBundle.verify(p.candidate,r));data.set(2,save);
            r.moved=true;refuse(()->AiCompactRecovery.resumeObserved(plan,r,journal));check(r.writes==writes);r.moved=false;
            // Exact current manifest cannot be accepted after an external retained-table edit.
            Map<?,?> reused=map(list(p.candidate.get("tables")).stream().filter(v->"Sphere catalog".equals(((Map<?,?>)v).get("name"))).findFirst().get());List<List<String>> retained=r.data.get(integer(reused.get("sheetId")));List<String> oldRow=retained.get(1);List<String> altered=new ArrayList<>(oldRow);altered.set(2,"external edit");retained.set(1,altered);refuse(()->AiCompactRecovery.resumeObserved(plan,r,journal));check(r.writes==writes);retained.set(1,oldRow);

            r.revision=335;r.source=hex('f');for(List<String> row:target.get("Metadata"))if(row.get(0).equals("ledger_revision")||row.get(0).equals("final_revision"))row.set(1,"335");AiCompactPublication.Plan next=AiPackedPlanner.plan(proof,r.inspect(),target,"next",335);check(next.additions.size()==1&&next.candidate.get("packed_details").equals(physical));
            System.out.printf(Locale.ROOT,"R150 %s logical=%d packed=%s added=%d remaining=%d data_chunks=%d durable_bytes=%d elapsed_ms=%d PASS%n",scale?"production-shape":"small",target.get("Unit details").size(),physical.get("rows"),cells,611666-cells,p.parts.size(),plan.length(),(System.nanoTime()-start)/1000000);
        }finally{for(File f:dir.listFiles())require(f.delete(),"cleanup");require(dir.delete(),"cleanup dir");}
    }
    public static void main(String[] args)throws Exception{run(args.length>0);System.out.println("R150 assertions="+assertions+" PASS");}
}

package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundleTest.*;

/** Exact synthetic v5 integration, including the reused durable writer. */
public final class AiSegmentedPublicationTest {
    static long added(AiCompactPublication.Plan p){long n=0;for(Grid g:p.additions)n+=(long)g.rows*g.cols;return n;}
    static Map<String,List<List<String>>> update(Map<String,List<List<String>>> original,int rev,int copy)throws IOException{
        Map<String,List<List<String>>> target=new TreeMap<>();for(Map.Entry<String,List<List<String>>> e:original.entrySet()){List<List<String>> rows=new ArrayList<>();for(List<String> row:e.getValue())rows.add(new ArrayList<>(row));target.put(e.getKey(),rows);}
        for(List<String> r:target.get("Metadata"))if(r.get(0).equals("ledger_revision")||r.get(0).equals("final_revision"))r.set(1,Integer.toString(rev));
        if(copy>0){List<String> row=target.get("Unit builds").get(copy);row.set(row.size()-1,Integer.toString(rev));for(List<String> r:target.get("Unit details"))if(r.get(0).equals(Integer.toString(copy))&&r.get(1).equals("field0")){r.set(2,Integer.toString(rev));break;}}
        return target;
    }
    static void materialize(AiCompactPublication.Plan p,AiPackedBatchTest.Remote r)throws IOException{
        r.allocate(p.additions);for(int i=1;i<p.total()-1;i++)r.write(p.chunk(i));r.write(p.pointerChunk);
        AiPackedBundle.verify(p.candidate,r);r.retained.addAll(r.grids.keySet());r.retained.remove(99);
    }
    /** Every referenced physical row must be consumed exactly once per proof. */
    static AiPackedBundle.Proof singlePass(Map<?,?> pointer,AiPackedBatchTest.Remote r)throws IOException{
        Map<Integer,BitSet> seen=new HashMap<>();int[] calls={0},rows={0};
        Backend b=new Backend(){public Observation inspect()throws IOException{return r.inspect();}
            public AiPackedDetails.Decoder packedDecoder(){return r.decoder;}
            public AiCompactDetails.Rows rows(int id)throws IOException{
                AiCompactDetails.Rows source=r.rows(id);return (start,n,sink)->{
                    calls[0]++;BitSet bits=seen.computeIfAbsent(id,x->new BitSet());
                    for(int i=start;i<start+n;i++){require(!bits.get(i),"duplicate segment row read");bits.set(i);rows[0]++;}
                    source.read(start,n,sink);
                };}};
        AiPackedBundle.Proof result=AiPackedBundle.verify(pointer,b);int expected=0;
        for(List<Map<?,?>> refs:result.segments.values())for(Map<?,?> ref:refs){int id=integer(ref.get("sheetId")),n=integer(ref.get("rows"));check(seen.containsKey(id)&&seen.get(id).cardinality()==n&&seen.get(id).nextClearBit(0)==n);expected+=n;}
        check(seen.size()==result.segments.values().stream().mapToInt(List::size).sum()&&rows[0]==expected);
        System.out.printf(Locale.ROOT,"R157 single pass physical_rows=%d range_calls=%d active_segments=%d PASS%n",rows[0],calls[0],seen.size());return result;
    }
    static void rejectWrongDigest(AiPackedPublicationTest.Remote r,Map<?,?> pointer,String table,boolean physical)throws IOException{
        Map<String,Object> changed=new TreeMap<>();for(Map.Entry<?,?> e:pointer.entrySet())changed.put((String)e.getKey(),e.getValue());
        if(physical){Map<String,Object> segments=new TreeMap<>();for(Map.Entry<?,?> e:map(pointer.get("segments")).entrySet())segments.put((String)e.getKey(),e.getValue());List<Object> parts=new ArrayList<>(list(segments.get(table)));Map<String,Object> first=new TreeMap<>();for(Map.Entry<?,?> e:map(parts.get(0)).entrySet())first.put((String)e.getKey(),e.getValue());first.put("sha256",hex('0'));parts.set(0,first);segments.put(table,parts);changed.put("segments",segments);}
        else{List<Object> tables=new ArrayList<>();for(Object value:list(pointer.get("tables"))){Map<String,Object> t=new TreeMap<>();for(Map.Entry<?,?> e:map(value).entrySet())t.put((String)e.getKey(),e.getValue());if(table.equals(t.get("name")))t.put("sha256",hex('0'));tables.add(t);}changed.put("tables",tables);}
        String old=r.pointer;r.pointer=text(changed);try{refuse(()->AiPackedBundle.verify(changed,r));}finally{r.pointer=old;}
    }
    static void run(boolean scale)throws Exception{
        Map<String,List<List<String>>> old=AiPackedPublicationTest.tables(scale?3345:20,scale?5867:30,294,false),target=AiPackedPublicationTest.tables(scale?2267:19,scale?6180:31,334,true);
        AiPackedBatchTest.Remote r=new AiPackedBatchTest.Remote(old);AiPackedBundle.Proof prior=AiPackedBundle.verify(r.old,r);r.revision=334;r.source=hex('e');r.decoder=AiPackedPublicationTest.decoder(target.get("Unit details"));
        AiCompactPublication.Plan p=AiSegmentedPlanner.plan(prior,r.inspect(),r,target,"seg1",334);check(added(p)<=611666&&p.all.containsAll(prior.observed.grids.values()));check(p.pointer.length()<=20000);
        if(!scale&&System.getenv("R156_PARITY")!=null){
            List<Object> layout=new ArrayList<>();Map<String,Object> physical=new TreeMap<>();for(Grid g:r.grids.values()){layout.add(Arrays.asList(g.id,g.rows,g.cols,g.owner));if(r.data.containsKey(g.id))physical.put(Integer.toString(g.id),r.data.get(g.id));}
            Files.write(new File(System.getenv("R156_PARITY")).toPath(),encode(obj("old",r.old,"grids",layout,"physical",physical,"target",target,"candidate",p.candidate)));
        }
        if(scale){materialize(p,r);}else{
            File dir=Files.createTempDirectory("segmented").toFile();try{File plan=new File(dir,"plan.bin");AiCompactPublicationTest.Journal j=new AiCompactPublicationTest.Journal(new File(dir,"journal"));r.fault=1;refuse(()->AiCompactRecovery.startObserved(plan,p,r,j));check(j.load().pending&&r.pointer.equals(p.base.pointer));AiCompactRecovery.resumeObserved(plan,r,j);check(j.load().next==p.total()&&!j.load().pending&&r.alloc==1&&r.writes==p.total()-1);int posts=r.posts;AiCompactRecovery.resumeObserved(plan,r,j);check(posts==r.posts);r.retained.addAll(r.grids.keySet());r.retained.remove(99);
            }finally{for(File f:dir.listFiles())require(f.delete(),"cleanup");require(dir.delete(),"cleanup dir");}}
        AiPackedBundle.Proof proof=singlePass(p.candidate,r);rejectWrongDigest(r,p.candidate,AiSegmentedBundle.PACKED,true);rejectWrongDigest(r,p.candidate,"Unit details",false);rejectWrongDigest(r,p.candidate,"Current roster",true);rejectWrongDigest(r,p.candidate,"Current roster",false);check(proof.segments.size()==8&&proof.revision==334);int initial=0;for(List<Map<?,?>> a:proof.segments.values())initial+=a.size();check(initial<=96);
        // Corruption, duplicate segment reference and scope mismatch are rejected.
        Map<?,?> ref=proof.segments.get(AiSegmentedBundle.PACKED).get(0);int sid=integer(ref.get("sheetId"));List<List<String>> rows=r.data.get(sid);List<String> save=rows.get(rows.size()-1);List<String> bad=new ArrayList<>(save);bad.set(2,bad.get(2)+"x");rows.set(rows.size()-1,bad);refuse(()->AiPackedBundle.verify(p.candidate,r));rows.set(rows.size()-1,save);
        Map<String,Object> altered=new TreeMap<>();for(Map.Entry<?,?> e:p.candidate.entrySet())altered.put((String)e.getKey(),e.getValue());altered.put("proof_scope","FOREGROUND_CONFIRMED_LEDGER");r.pointer=text(altered);refuse(()->AiPackedBundle.verify(altered,r));r.pointer=p.pointer;
        // Reuse is proven from current literal content, not the historical digest alone.
        r.revision=340;r.source=hex('f');Map<String,List<List<String>>> next=update(target,340,scale?700:7);r.decoder=AiPackedPublicationTest.decoder(target.get("Unit details"));AiPackedBundle.Proof historical=AiPackedBundle.verifyPrior(p.candidate,r);r.decoder=AiPackedPublicationTest.decoder(next.get("Unit details"));
        AiCompactPublication.Plan q=AiSegmentedPlanner.plan(historical,r.inspect(),r,next,"seg2",340);check(q.all.containsAll(p.all)&&added(q)<(long)next.get("Unit builds").size()*68+(long)target.get("Unit details").size()*6);
        if(scale)check(added(q)<40000);int reused=0;for(Object v:map(q.candidate.get("segments")).values())for(Object t:list(v))if(r.grids.containsKey(integer(map(t).get("sheetId"))))reused++;check(reused>0);
        if(scale)materialize(q,r);else{File dir=Files.createTempDirectory("segmented-next").toFile();try{AiCompactPublicationTest.Journal j=new AiCompactPublicationTest.Journal(new File(dir,"journal"));AiCompactRecovery.startObserved(new File(dir,"plan.bin"),q,r,j);check(r.pointer.equals(q.pointer)&&j.load().next==q.total());}finally{for(File f:dir.listFiles())require(f.delete(),"cleanup");require(dir.delete(),"cleanup dir");}}
        check(r.inspect().cells<=AiCompactDetails.BOOK_CELLS);
        if(!scale){
            // Add/remove current membership and broaden field changes across several copies.
            AiPackedBundle.Proof nextProof=AiPackedBundle.verify(q.candidate,r);r.retained.addAll(r.grids.keySet());r.retained.remove(99);r.revision=350;r.source=hex('a');
            Map<String,List<List<String>>> wide=AiPackedPublicationTest.tables(22,35,350,true);for(List<String> row:wide.get("Unit builds").subList(1,wide.get("Unit builds").size()))row.set(row.size()-1,"350");
            for(List<String> row:wide.get("Unit details").subList(1,wide.get("Unit details").size()))if(row.get(1).equals("field0"))row.set(2,"350");
            r.decoder=AiPackedPublicationTest.decoder(wide.get("Unit details"));AiCompactPublication.Plan w=AiSegmentedPlanner.plan(nextProof,r.inspect(),r,wide,"seg3",350);materialize(w,r);check(w.all.containsAll(q.all));
            AiPackedBundle.Proof wideProof=AiPackedBundle.verify(w.candidate,r);r.revision=360;r.source=hex('9');Map<String,List<List<String>>> removed=AiPackedPublicationTest.tables(17,35,360,true);r.decoder=AiPackedPublicationTest.decoder(removed.get("Unit details"));
            AiCompactPublication.Plan z=AiSegmentedPlanner.plan(wideProof,r.inspect(),r,removed,"seg4",360);materialize(z,r);check(z.all.containsAll(w.all));
        }
        System.out.printf(Locale.ROOT,"R156 %s logical=%d initial_cells=%d initial_segments=%d initial_fresh=%d pointer_chars=%d update_cells=%d reused_segments=%d remaining=%d PASS%n",scale?"production-shape":"small",target.get("Unit details").size(),added(p),initial,p.additions.size(),p.pointer.length(),added(q),reused,AiCompactDetails.BOOK_CELLS-r.inspect().cells);
    }
    static final class RestartFixture {
        final AiPackedBatchTest.Remote r;final AiCompactPublication.Plan p;
        RestartFixture()throws Exception{
            Map<String,List<List<String>>> old=AiPackedPublicationTest.tables(20,30,294,false),target=AiPackedPublicationTest.tables(19,31,334,true);
            r=new AiPackedBatchTest.Remote(old);AiPackedBundle.Proof prior=AiPackedBundle.verify(r.old,r);r.revision=334;r.source=hex('e');r.decoder=AiPackedPublicationTest.decoder(target.get("Unit details"));p=AiSegmentedPlanner.plan(prior,r.inspect(),r,target,"seg-restart",334);
        }
    }
    static void restart(File root,boolean seed)throws Exception{restart(root,seed,AiCompactPublicationTest.Journal::new);}
    static void restart(File root,boolean seed,java.util.function.Function<File,AiStagedPublisher.Journal> factory)throws Exception{
        for(String fault:Arrays.asList("allocation","batch","pointer")){
            RestartFixture f=new RestartFixture();File dir=new File(root,fault),file=new File(dir,"plan.bin");AiStagedPublisher.Journal j=factory.apply(new File(dir,"journal"));
            if(seed){require(dir.mkdir(),"v5 restart directory");if(fault.equals("batch"))f.r.fault=1;else f.r.fail=fault.equals("allocation")?0:1;
                refuse(()->AiCompactRecovery.startObserved(file,f.p,f.r,j));check(j.load().pending);AiPackedBatchTest.saveRemote(f.r,f.p,new File(dir,"mock.bin"));
            }else{AiPackedBatchTest.restoreRemote(f.r,f.p,new File(dir,"mock.bin"));check(j.load().pending);AiCompactRecovery.resumeObserved(file,f.r,j);check(f.r.pointer.equals(f.p.pointer)&&j.load().next==f.p.total()&&!j.load().pending&&f.r.alloc==1&&f.r.writes==f.p.total()-1);int posts=f.r.posts;AiCompactRecovery.resumeObserved(file,f.r,j);check(f.r.posts==posts);System.out.println("R156 fresh JVM v5 "+fault+" recovery PASS");}
        }
    }
    static void foregroundDomain()throws Exception{
        Map<String,List<List<String>>> old=AiPackedPublicationTest.tables(20,30,294,false),target=AiPackedPublicationTest.tables(19,31,334,true);
        AiPackedBatchTest.Remote r=new AiPackedBatchTest.Remote(old);String offline=r.pointer;
        r.foregroundSchema=true;refuse(()->AiPackedBundle.verify(r.old,r));
        r.old.put("proof_scope","FOREGROUND_CONFIRMED_LEDGER");r.pointer=text(r.old);
        r.foregroundSchema=false;refuse(()->AiPackedBundle.verify(r.old,r));
        r.foregroundSchema=true;r.revision=334;byte[] checkpoint="fictional source checkpoint".getBytes(java.nio.charset.StandardCharsets.US_ASCII);r.source=digest(checkpoint);
        refuse(()->AiPackedBundle.verify(r.old,r));AiPackedBundle.Proof prior=AiPackedBundle.verifyPrior(r.old,r);
        check(prior.foreground&&prior.revision==294&&!offline.equals(r.pointer));
        r.decoder=AiPackedPublicationTest.decoder(target.get("Unit details"));
        AiCompactPublication.Plan p=AiSegmentedPlanner.plan(prior,r.inspect(),r,target,"foreground-seg",334);
        check(AiSegmentedBundle.LIVE_VERSION.equals(p.candidate.get("schema"))&&"FOREGROUND_CONFIRMED_LEDGER".equals(p.candidate.get("proof_scope")));
        File dir=Files.createTempDirectory("foreground-seg").toFile();try{
            // A restart before the initial journal must recover the exact saved plan.
            String tracker="BFRevivedAcceptanceFixture",scope="bulk-"+hex('a');
            AiSegmentedIntent binding=new AiSegmentedIntent(tracker,scope,r.source,p.fingerprint,334,p.base.revision);
            AiSegmentedIntent restored=AiSegmentedIntent.decode(binding.encode());restored.bind(tracker,scope,checkpoint);restored.bindPlan(p);
            check(Arrays.equals(binding.encode(),restored.encode()));
            refuse(()->restored.bind("different-fake-tracker",scope,checkpoint));
            refuse(()->restored.bind(tracker,"bulk-"+hex('b'),checkpoint));
            refuse(()->restored.bind(tracker,scope,new byte[]{1}));
            byte[] corrupt=binding.encode();corrupt[corrupt.length-1]^=1;refuse(()->AiSegmentedIntent.decode(corrupt));
            refuse(()->AiSegmentedIntent.decode(new byte[513]));
            refuse(()->new AiSegmentedIntent(tracker,scope,r.source,hex('f'),334,p.base.revision).bindPlan(p));
            File orphan=new File(dir,"intent-plan.bin");AiCompactRecovery.save(orphan,p);
            AiCompactPublication.Plan reloaded=AiCompactRecovery.load(orphan,restored.initial(),true);restored.bindPlan(reloaded);
            check(reloaded.fingerprint.equals(p.fingerprint)&&reloaded.pointer.equals(p.pointer));
            check(orphan.delete());
            System.out.println("R159 segmented durable account/source binding and pre-journal plan recovery PASS");
            File file=new File(dir,"plan.bin");AiCompactPublicationTest.Journal j=new AiCompactPublicationTest.Journal(new File(dir,"journal"));
            refuse(()->AiCompactRecovery.startObserved(file,p,r,j));check(!file.exists()&&j.load()==null&&r.alloc==0&&r.writes==0);
            r.allowForeground=true;r.foregroundSchema=false;refuse(()->AiCompactRecovery.startObserved(file,p,r,j));check(!file.exists()&&j.load()==null&&r.alloc==0&&r.writes==0);
            r.foregroundSchema=true;r.fail=0;refuse(()->AiCompactRecovery.startObserved(file,p,r,j));check(j.load().pending&&r.alloc==1&&r.pointer.equals(p.base.pointer));
            r.allowForeground=false;int writes=r.writes;refuse(()->AiCompactRecovery.resumeObserved(file,r,j));check(r.writes==writes&&r.alloc==1&&j.load().pending);
            r.allowForeground=true;AiCompactRecovery.resumeObserved(file,r,j);check(r.pointer.equals(p.pointer)&&r.alloc==1&&j.load().next==p.total());
            check(AiPackedBundle.verify(p.candidate,r).foreground);writes=r.writes;AiCompactRecovery.resumeObserved(file,r,j);check(r.writes==writes);
            r.foregroundSchema=false;refuse(()->AiPackedBundle.verify(p.candidate,r));
        }finally{for(File f:dir.listFiles())require(f.delete(),"cleanup");require(dir.delete(),"cleanup dir");}
        System.out.println("R158 foreground manifest domain, write guard and lost allocation recovery PASS");
    }
    public static void main(String[] args)throws Exception{if(args.length==2){restart(new File(args[1]),args[0].equals("seed-restart"));return;}run(args.length>0);if(args.length==0)foregroundDomain();System.out.println("R157 assertions="+assertions+" PASS");}
}

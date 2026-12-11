package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundleTest.*;

/** Models atomic inactive RAW batches, independent literal reads, ambiguous
 * acknowledgements and unversioned source changes. No real account or I/O. */
public final class AiPackedBatchTest {
    static final class Remote extends AiPackedPublicationTest.Remote {
        int batches,posts,maxBatch,maxBytes;int fault;boolean sourceEdit;boolean uncommitted,partial;boolean batchEnabled=true;
        Remote(Map<String,List<List<String>>> old)throws IOException{super(old,9388334L);}
        public boolean packedBatchSupported(){return batchEnabled;}
        public void verifySource(long rev,String sha)throws IOException{require(!sourceEdit,"literal source edit");super.verifySource(rev,sha);}
        public void allocate(List<Grid> additions)throws IOException{posts++;super.allocate(additions);}
        public void write(AiStagePlan.Chunk c)throws IOException{posts++;super.write(c);}
        public void writeBatch(List<AiStagePlan.Chunk> chunks)throws IOException{
            require(chunks.size()<=AiStagePlan.BATCH_CHUNKS&&chunks.size()>0,"atomic batch shape");int bytes=AiStagePlan.rawBatch(chunks).length;maxBytes=Math.max(maxBytes,bytes);maxBatch=Math.max(maxBatch,chunks.size());
            int cells=0;for(AiStagePlan.Chunk c:chunks){require(c.sheet!=99&&!retained.contains(c.sheet),"inactive-only batch");cells+=c.rows.size()*c.width();for(int i=0;i<c.rows.size();i++)require(data.get(c.sheet).get(c.start+i).stream().allMatch(String::isEmpty),"duplicate batch write");}require(cells<=AiStagePlan.BATCH_CELLS,"batch cells");
            posts++;batches++;boolean hit=fault==batches;
            if(hit&&uncommitted){fault=0;throw new IOException("lost before batch commit");}
            int apply=hit&&partial?1:chunks.size();for(int j=0;j<apply;j++){AiStagePlan.Chunk c=chunks.get(j);for(int i=0;i<c.rows.size();i++)data.get(c.sheet).set(c.start+i,new ArrayList<>(c.rows.get(i)));writes++;}
            if(hit){fault=0;throw new IOException("lost batch acknowledgement");}
        }
    }
    static final class Fixture implements AutoCloseable {
        final Remote r;final AiCompactPublication.Plan p;final File dir,file;final AiCompactPublicationTest.Journal j;
        Fixture(boolean scale)throws Exception{
            Map<String,List<List<String>>> old=AiPackedPublicationTest.tables(scale?3345:20,scale?5867:30,294,false),target=AiPackedPublicationTest.tables(scale?2267:19,scale?6180:31,334,true);
            r=new Remote(old);AiPackedBundle.Proof prior=AiPackedBundle.verify(r.old,r);r.source=hex('e');r.revision=334;r.decoder=AiPackedPublicationTest.decoder(target.get("Unit details"));p=AiPackedPlanner.plan(prior,r.inspect(),target,"batch",334);dir=Files.createTempDirectory("packed-batch").toFile();file=new File(dir,"plan.bin");j=new AiCompactPublicationTest.Journal(new File(dir,"journal"));
        }
        void start()throws IOException{AiCompactRecovery.startObserved(file,p,r,j);}
        void resume()throws IOException{AiCompactRecovery.resumeObserved(file,r,j);}
        void complete()throws IOException{check(r.pointer.equals(p.pointer)&&r.alloc==1&&r.writes==p.total()-1&&j.load().next==p.total()&&!j.load().pending);int posts=r.posts,source=r.sourceChecks;resume();check(posts==r.posts&&r.sourceChecks-source==(r.batchEnabled?2:4));}
        public void close()throws IOException{for(File f:dir.listFiles())require(f.delete(),"cleanup");require(dir.delete(),"cleanup");}
    }
    static void faults()throws Exception{
        for(boolean uncommitted:new boolean[]{true,false})try(Fixture f=new Fixture(false)){f.r.fault=1;f.r.uncommitted=uncommitted;refuse(f::start);check(f.j.load().pendingCount>1&&f.r.pointer.equals(f.p.base.pointer));f.resume();f.complete();}
        try(Fixture f=new Fixture(false)){f.r.fault=1;f.r.partial=true;refuse(f::start);int posts=f.r.posts;refuse(f::resume);check(posts==f.r.posts&&f.r.pointer.equals(f.p.base.pointer));}
        try(Fixture f=new Fixture(false)){f.r.fault=1;refuse(f::start);f.r.sourceEdit=true;int posts=f.r.posts;refuse(f::resume);check(posts==f.r.posts&&f.r.pointer.equals(f.p.base.pointer));}
        // An edit after the initial source proof, during inactive staging, must
        // prevent pointer publication even with an unchanged Drive revision.
        try(Fixture f=new Fixture(false)){AiCompactPublication.Backend drift=new AiCompactPublication.Backend(){public Observation inspect()throws IOException{return f.r.inspect();}public AiCompactDetails.Rows rows(int id)throws IOException{return f.r.rows(id);}public AiPackedDetails.Decoder packedDecoder(){return f.r.decoder;}public boolean packedBatchSupported(){return true;}public void verifySource(long rev,String sha)throws IOException{f.r.verifySource(rev,sha);}public void allocate(List<Grid> g)throws IOException{f.r.allocate(g);}public void write(AiStagePlan.Chunk c)throws IOException{f.r.write(c);}public void writeBatch(List<AiStagePlan.Chunk> cs)throws IOException{f.r.writeBatch(cs);f.r.sourceEdit=true;}};refuse(()->AiCompactRecovery.startObserved(f.file,f.p,drift,f.j));check(f.r.pointer.equals(f.p.base.pointer)&&f.r.batches>0);}
    }
    public static void main(String[] args)throws Exception{
        faults();int baselinePosts,baselineChecks;String baselinePointer;
        try(Fixture baseline=new Fixture(args.length>0)){baseline.r.batchEnabled=false;baseline.r.fail=1;refuse(baseline::start);baseline.resume();baseline.complete();baselinePosts=baseline.r.posts;baselineChecks=baseline.r.sourceChecks;baselinePointer=baseline.p.pointer;}
        try(Fixture f=new Fixture(args.length>0)){f.r.fault=1;refuse(f::start);check(f.j.load().pendingCount>1);f.resume();f.complete();check(f.r.maxBatch<=4&&f.r.maxBytes<=AiStagePlan.BATCH_RAW_BYTES&&f.r.batches<f.p.parts.size());check(f.r.posts<baselinePosts&&f.r.sourceChecks<baselineChecks&&f.p.pointer.equals(baselinePointer));System.out.printf(Locale.ROOT,"R151 %s data_chunks=%d data_batches=%d total_posts=%d source_checks_including_recovery_and_replay=%d baseline_posts=%d baseline_source_checks=%d max_batch=%d max_raw_bytes=%d assertions=%d PASS%n",args.length>0?"production-shape":"small",f.p.parts.size(),f.r.batches,f.r.posts,f.r.sourceChecks,baselinePosts,baselineChecks,f.r.maxBatch,f.r.maxBytes,assertions);}
    }
}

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
        int batches,posts,maxBatch,maxBytes,rangeReads,groupReads;int fault;boolean sourceEdit;boolean uncommitted,partial;boolean batchEnabled=true;
        Remote(Map<String,List<List<String>>> old)throws IOException{super(old,9388334L);}
        public boolean packedBatchSupported(){return batchEnabled;}
        public AiCompactDetails.Rows rows(int sheet)throws IOException{
            AiCompactDetails.Rows original=super.rows(sheet);
            return (start,count,sink)->{rangeReads++;original.read(start,count,sink);};
        }
        public void compareBatch(List<AiStagePlan.Chunk> chunks,boolean blank)throws IOException{
            for(int i=0;i<chunks.size();i+=2){groupReads++;for(AiStagePlan.Chunk c:chunks.subList(i,Math.min(i+2,chunks.size()))){
                List<List<String>> grid=data.get(c.sheet);require(grid!=null,"fixture grouped grid");
                for(int row=0;row<c.rows.size();row++){
                    List<String> actual=grid.get(c.start+row);
                    require(actual.size()==c.width()&&(blank?actual.stream().allMatch(String::isEmpty):actual.equals(c.rows.get(row))),"fixture grouped mismatch");
                }
            }}
        }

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
    static void groupedReadback()throws Exception{
        try(Fixture f=new Fixture(false)){
            f.r.fault=1;refuse(f::start);int reads=f.r.rangeReads;
            f.resume();f.complete();check(f.r.groupReads>0&&f.r.rangeReads>reads);
        }
        try(Fixture f=new Fixture(false)){
            List<AiStagePlan.Chunk> chunks=AiPackedObservedPublication.batch(f.p,1,0);
            f.r.allocate(f.p.additions);f.r.compareBatch(chunks,true);f.r.writeBatch(chunks);f.r.compareBatch(chunks,false);
            AiStagePlan.Chunk c=chunks.get(0);List<String> corrupt=new ArrayList<>(f.r.data.get(c.sheet).get(c.start));corrupt.set(0,"corrupt");f.r.data.get(c.sheet).set(c.start,corrupt);
            refuse(()->f.r.compareBatch(chunks,false));refuse(()->f.r.compareBatch(chunks,true));
        }
    }
    static void groupedPrefix(boolean scale)throws Exception{
        try(Fixture f=new Fixture(scale)){
            f.r.allocate(f.p.additions);
            int startReads=f.r.rangeReads;AiCompactPublication.prefix(f.p,f.r,1);int baseline=f.r.rangeReads-startReads;
            int startGroups=f.r.groupReads;AiPackedObservedPublication.packedPrefix(f.p,f.r,1,0,0);int grouped=f.r.groupReads-startGroups;
            check(baseline==f.p.parts.size()&&grouped<baseline);
            List<AiStagePlan.Chunk> chunks=AiPackedObservedPublication.batch(f.p,1,0);f.r.writeBatch(chunks);
            int next=1+chunks.size();AiPackedObservedPublication.packedPrefix(f.p,f.r,next,0,0);
            AiStagePlan.Chunk first=chunks.get(0);List<String> old=f.r.data.get(first.sheet).get(first.start);List<String> bad=new ArrayList<>(old);bad.set(0,"unexpected");
            f.r.data.get(first.sheet).set(first.start,bad);refuse(()->AiPackedObservedPublication.packedPrefix(f.p,f.r,next,0,0));f.r.data.get(first.sheet).set(first.start,old);
            if(next<f.p.total()-1){AiStagePlan.Chunk tail=f.p.chunk(next);List<String> blank=f.r.data.get(tail.sheet).get(tail.start);List<String> dirty=new ArrayList<>(blank);dirty.set(0,"unexpected");f.r.data.get(tail.sheet).set(tail.start,dirty);refuse(()->AiPackedObservedPublication.packedPrefix(f.p,f.r,next,0,0));f.r.data.get(tail.sheet).set(tail.start,blank);}
            System.out.printf("R154 exact blank-prefix read requests %d -> %d; confirmed and unwritten range edits rejected PASS%n",baseline,grouped);
        }
    }
    /** Test-only snapshot of the fictional remote workbook, independent of the
     * client journal. No credentials, real rows, or Java deserialization. */
    static void saveRemote(Remote r,AiCompactPublication.Plan p,File file)throws IOException{
        try(FileOutputStream raw=new FileOutputStream(file);DataOutputStream out=new DataOutputStream(new BufferedOutputStream(raw))){
            out.writeUTF(r.pointer);out.writeUTF(r.source);out.writeLong(r.revision);out.writeInt(r.alloc);out.writeInt(r.writes);out.writeInt(r.posts);out.writeInt(r.batches);out.writeInt(r.mutations);
            for(Grid g:p.additions){List<List<String>> rows=r.data.get(g.id);out.writeBoolean(rows!=null);if(rows!=null){require(rows.size()==g.rows,"mock grid rows");for(List<String> row:rows){require(row.size()==g.cols,"mock grid cols");for(String cell:row)out.writeUTF(cell);}}}
            out.flush();raw.getFD().sync();
        }
    }
    static void restoreRemote(Remote r,AiCompactPublication.Plan p,File file)throws IOException{
        require(file.isFile()&&file.length()<=16*1024*1024,"mock snapshot size");
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
            r.pointer=in.readUTF();require(r.pointer.equals(p.base.pointer)||r.pointer.equals(p.pointer),"mock pointer");
            r.source=in.readUTF();r.revision=in.readLong();require(r.source.equals(p.base.source)&&r.revision==p.base.revision,"mock source");
            r.alloc=in.readInt();r.writes=in.readInt();r.posts=in.readInt();r.batches=in.readInt();r.mutations=in.readInt();require(r.alloc>=0&&r.alloc<=1&&r.writes>=0&&r.writes<p.total()&&r.posts>=0&&r.batches>=0,"mock counters");
            for(Grid g:p.additions)if(in.readBoolean()){require(r.alloc==1&&!r.grids.containsKey(g.id),"mock allocation");List<List<String>> rows=new ArrayList<>(g.rows);for(int a=0;a<g.rows;a++){List<String> row=new ArrayList<>(g.cols);for(int c=0;c<g.cols;c++)row.add(in.readUTF());rows.add(row);}r.grids.put(g.id,g);r.data.put(g.id,rows);}else require(r.alloc==0,"mock allocation coverage");
            require(in.read()==-1,"mock snapshot trailing data");
        }
    }
    static void seedRestart(File root,java.util.function.Function<File,AiStagedPublisher.Journal> factory)throws Exception{
        require(root.isDirectory(),"restart directory");
        for(String fault:Arrays.asList("allocation","batch","pointer"))try(Fixture f=new Fixture(false)){
            File dir=new File(root,fault);require(dir.mkdir(),"restart case directory");File plan=new File(dir,"plan.bin");AiStagedPublisher.Journal j=factory.apply(new File(dir,"journal"));
            if(fault.equals("batch"))f.r.fault=1;else f.r.fail=fault.equals("allocation")?0:1;
            refuse(()->AiCompactRecovery.startObserved(plan,f.p,f.r,j));check(j.load().pending);
            if(fault.equals("batch"))check(j.load().pendingCount>1);
            check(fault.equals("pointer")?f.r.pointer.equals(f.p.pointer):f.r.pointer.equals(f.p.base.pointer));
            saveRemote(f.r,f.p,new File(dir,"mock.bin"));
        }
    }
    static void recoverRestart(File root,java.util.function.Function<File,AiStagedPublisher.Journal> factory)throws Exception{
        for(String fault:Arrays.asList("allocation","batch","pointer"))try(Fixture f=new Fixture(false)){
            File dir=new File(root,fault);File plan=new File(dir,"plan.bin");AiStagedPublisher.Journal j=factory.apply(new File(dir,"journal"));
            restoreRemote(f.r,f.p,new File(dir,"mock.bin"));check(j.load().pending);
            AiCompactRecovery.resumeObserved(plan,f.r,j);check(f.r.pointer.equals(f.p.pointer)&&f.r.alloc==1&&f.r.writes==f.p.total()-1&&j.load().next==f.p.total()&&!j.load().pending);
            int posts=f.r.posts;AiCompactRecovery.resumeObserved(plan,f.r,j);check(posts==f.r.posts);
            System.out.println("R153 fresh process packed "+fault+" recovery PASS; no duplicate writes");
        }
    }
    // R226: compare the exact wire body with the pre-optimization assembly,
    // including escaped text and UTF-8, and verify defensive byte ownership.
    private static byte[] originalBatch(List<AiStagePlan.Chunk> chunks)throws IOException{
        byte[] prefix="{\"data\":[".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] suffix="]}],\"includeValuesInResponse\":false,\"valueInputOption\":\"RAW\"}".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        ByteArrayOutputStream out=new ByteArrayOutputStream();out.write(prefix);
        for(int i=0;i<chunks.size();i++){
            byte[] b=chunks.get(i).rawBytes();if(i>0)out.write(',');
            out.write(b,prefix.length,b.length-prefix.length-suffix.length+2);
        }
        out.write(suffix,2,suffix.length-2);return out.toByteArray();
    }
    private static void wireParity()throws Exception{
        List<AiStagePlan.Chunk> chunks=new ArrayList<>();
        String large=String.join("",Collections.nCopies(19990,"x"))+"🦋\"\\\n";
        List<List<String>> rows=new ArrayList<>();
        for(int i=0;i<7;i++)rows.add(Arrays.asList(large,large,large));
        int before=assertions;
        for(int i=0;i<AiStagePlan.BATCH_CHUNKS;i++){
            AiStagePlan.Chunk c=AiStagePlan.compactChunk(100+i,i*100,3,rows);chunks.add(c);
            byte[] original=c.rawBytes();check(c.rawLength()==original.length&&c.rawDigest().equals(digest(original)));
            byte[] changed=c.rawBytes();changed[0]^=1;check(Arrays.equals(original,c.rawBytes()));
            byte[] expected=originalBatch(chunks);check(AiStagePlan.rawBatchLength(chunks)==expected.length);
            check(Arrays.equals(AiStagePlan.rawBatch(chunks),expected));
        }
        int size=AiStagePlan.rawBatchLength(chunks);check(size>1_600_000&&size<=AiStagePlan.BATCH_RAW_BYTES);
        refuse(()->AiStagePlan.rawBatchLength(Collections.emptyList()));
        refuse(()->AiStagePlan.rawBatch(Collections.emptyList()));
        List<AiStagePlan.Chunk> tooMany=new ArrayList<>(chunks);tooMany.add(chunks.get(0));
        refuse(()->AiStagePlan.rawBatchLength(tooMany));refuse(()->AiStagePlan.rawBatch(tooMany));
        List<AiStagePlan.Chunk> readOnly=Collections.singletonList(AiStagePlan.retainedReadChunk(100,0,3,rows));
        refuse(()->AiStagePlan.rawBatchLength(readOnly));refuse(()->AiStagePlan.rawBatch(readOnly));
        System.out.printf(Locale.ROOT,"R226 exact RAW batch wire parity: %d bytes, %d assertions PASS%n",size,assertions-before);
    }
    public static void main(String[] args)throws Exception{
        if(args.length==2&&args[0].equals("seed-restart")){seedRestart(new File(args[1]),AiCompactPublicationTest.Journal::new);return;}
        if(args.length==2&&args[0].equals("recover-restart")){recoverRestart(new File(args[1]),AiCompactPublicationTest.Journal::new);return;}
        wireParity();groupedReadback();groupedPrefix(args.length>0);
        faults();int baselinePosts,baselineChecks;String baselinePointer;
        try(Fixture baseline=new Fixture(args.length>0)){baseline.r.batchEnabled=false;baseline.r.fail=1;refuse(baseline::start);baseline.resume();baseline.complete();baselinePosts=baseline.r.posts;baselineChecks=baseline.r.sourceChecks;baselinePointer=baseline.p.pointer;}
        try(Fixture f=new Fixture(args.length>0)){f.r.fault=1;refuse(f::start);check(f.j.load().pendingCount>1);f.resume();f.complete();check(f.r.maxBatch<=4&&f.r.maxBytes<=AiStagePlan.BATCH_RAW_BYTES&&f.r.batches<f.p.parts.size());check(f.r.posts<baselinePosts&&f.r.sourceChecks<baselineChecks&&f.p.pointer.equals(baselinePointer));System.out.printf(Locale.ROOT,"R151 %s data_chunks=%d data_batches=%d total_posts=%d source_checks_including_recovery_and_replay=%d baseline_posts=%d baseline_source_checks=%d max_batch=%d max_raw_bytes=%d assertions=%d PASS%n",args.length>0?"production-shape":"small",f.p.parts.size(),f.r.batches,f.r.posts,f.r.sourceChecks,baselinePosts,baselineChecks,f.r.maxBatch,f.r.maxBytes,assertions);}
    }
}

package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactDetails.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundleTest.*;

/** Exclusive synthetic transport; retained grids are generated or immutable; new
 * grids are sparse until allocation. No network or account credentials. */
public final class AiCompactPublicationTest {
    static final class Journal implements AiStagedPublisher.Journal {
        final File file;Journal(File f){file=f;}
        public AiStagedPublisher.Progress load()throws IOException{
            if(!file.exists())return null;try(DataInputStream in=new DataInputStream(new FileInputStream(file))){String plan=in.readUTF();int n=in.readInt();long rev=in.readLong();boolean pending=in.readBoolean();require(in.read()==-1,"test journal trailing");return new AiStagedPublisher.Progress(plan,n,rev,pending);}
        }
        public void save(AiStagedPublisher.Progress p)throws IOException{
            File tmp=new File(file.getPath()+".tmp");try(FileOutputStream f=new FileOutputStream(tmp);DataOutputStream o=new DataOutputStream(f)){o.writeUTF(p.plan);o.writeInt(p.next);o.writeLong(p.revision);o.writeBoolean(p.pending);o.flush();f.getFD().sync();}Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }
    }
    static final class Remote implements AiCompactPublication.Backend {
        final File dir;final List<AiCompactSpool> spools=new ArrayList<>();
        final Map<Integer,Grid> grids=new TreeMap<>();final Map<Integer,Rows> retained=new HashMap<>();final Map<Integer,List<List<String>>> newData=new HashMap<>();String pointer,source;long revision=500;int alloc,writes,reads,inspections,sourceChecks,mutations,maxRaw,maxRows;int failAt=-1;boolean committed,corrupt;long revisionStep=1;int delaySource;
        Remote(Book b,File dir){this.dir=dir;for(Grid g:b.grids)grids.put(g.id,g);retained.putAll(b.data);pointer=text(b.pointer);source=b.source;}
        public Observation inspect()throws IOException{inspections++;return new Observation(pointer,source,revision,new ArrayList<>(grids.values()));}
        public void verifySource(long rev,String sha)throws IOException{sourceChecks++;if(delaySource>0){delaySource--;revision++;throw new R110SourceProof.Moved("delayed source version",revision);}require(rev==revision&&sha.equals(source),"fixture source changed");}
        public Rows rows(int id)throws IOException{return (start,n,sink)->{reads++;Grid g=grids.get(id);require(g!=null&&start>=0&&n>=0&&(long)start+n<=g.rows,"fixture range");if(g.owner.equals("pointer")){sink.row(Collections.singletonList(pointer));return;}if(newData.containsKey(id)){List<List<String>> rows=newData.get(id);for(int i=start;i<start+n;i++)sink.row(rows.get(i));}else{Rows r=retained.get(id);require(r!=null,"fixture grid");r.read(start,n,sink);}};}
        public Rows physical(Grid g,String sha)throws IOException{AiCompactSpool spool=AiCompactSpool.captureRows(dir,new Source(g.rows,sha),rows(g.id));spools.add(spool);return spool;}
        public void releaseProof()throws IOException{for(AiCompactSpool s:spools)s.close();spools.clear();}
        void before()throws IOException{if(mutations==failAt&&!committed){failAt=-1;throw new IOException("lost request before commit");}}
        void after()throws IOException{revision+=revisionStep;if(mutations++==failAt&&committed){failAt=-1;throw new IOException("lost acknowledgment after commit");}}
        public void allocate(List<Grid> add)throws IOException{before();for(Grid g:add){require(!grids.containsKey(g.id),"duplicate allocation");grids.put(g.id,g);newData.put(g.id,new ArrayList<>(Collections.nCopies(g.rows,Collections.nCopies(g.cols,""))));}alloc++;after();}
        public void write(AiStagePlan.Chunk c)throws IOException{before();maxRaw=Math.max(maxRaw,c.rawBytes().length);maxRows=Math.max(maxRows,c.rows.size());require(c.rawBytes().length<=AiStagePlan.MAX_BYTES,"RAW budget");Grid g=grids.get(c.sheet);require(g!=null&&g.cols==c.width(),"fixture write grid");if(g.owner.equals("pointer")){pointer=c.rows.get(0).get(0);}else{List<List<String>> rows=newData.get(g.id);require(rows!=null,"retained grid write");for(int i=0;i<c.rows.size();i++)rows.set(c.start+i,new ArrayList<>(c.rows.get(i)));if(corrupt){rows.get(c.start).set(0,"corrupted");corrupt=false;}}writes++;after();}
    }
    static final class Fixture implements Closeable {
        final File dir;final Remote remote;final AiCompactPublication.Plan plan;final AiCompactSpool patch;final Result priorResult;final Map<Grid,Rows> stageInputs;
        Fixture(int count)throws Exception{this(count,null);}
        Fixture(int count,File parentDir)throws Exception{this(count,parentDir,1);}
        Fixture(int count,File parentDir,int changes)throws Exception{
            dir=(parentDir==null?Files.createTempDirectory("compact-publication"):Files.createTempDirectory(parentDir.toPath(),"compact-publication")).toFile();
            // Each copy is an indivisible detail group. Large fixture matches archived row count.
            int n=count==3?3:164277;int groupSize=count==3?1:28;
            Rows base=(start,number,sink)->{for(int i=start;i<start+number;i++)sink.row(i==0?HEADER:Arrays.asList(Integer.toString((i-1)/groupSize+1),"field"+((i-1)%groupSize),"150","LAST_RECORDED","123","fixture"));};
            Rows target=(start,number,sink)->base.read(start,number,r->{if(!r.equals(HEADER)&&Integer.parseInt(r.get(0))<=changes){List<String> copy=new ArrayList<>(r);copy.set(2,"151");sink.row(copy);}else sink.row(r);});
            HashRows baseHash=new HashRows(),targetHash=new HashRows();base.read(0,n,r->baseHash.add(encode(r)));target.read(0,n,r->targetHash.add(encode(r)));String baseSha=baseHash.finish(),targetSha=targetHash.finish();
            List<Group> groups=new ArrayList<>();for(int at=0;at<n;){int size=at==0?1:Math.min(groupSize,n-at);HashRows h=new HashRows();base.read(at,size,r->h.add(encode(r)));groups.add(new Group(at==0?"HEADER":Integer.toString((at-1)/groupSize+1),"base",at,size,h.finish()));at+=size;}
            List<Span> spans=new ArrayList<>();for(Object v:compact(groups)){List<?> a=(List<?>)v;spans.add(new Span((String)a.get(0),(Integer)a.get(1),(Integer)a.get(2),(String)a.get(3)));}
            State s=new State(hex('a'),hex('d'),221,count==3?1000:9242230,baseSha,n,Collections.singletonMap("base",new Source(n,baseSha)),spans);
            Map<String,Rows> inputs=Collections.singletonMap("base",base);Map<String,Rows> dr=new TreeMap<>();Map<String,Source> sizes=new TreeMap<>();Map<String,Integer> widths=new TreeMap<>();Map<String,List<List<String>>> tables=direct();for(Map.Entry<String,List<List<String>>> e:tables.entrySet()){dr.put(e.getKey(),AiCompactDetailsTest.memory(e.getValue()));sizes.put(e.getKey(),new Source(e.getValue().size(),h(e.getValue())));widths.put(e.getKey(),e.getValue().get(0).size());}
            Book book=new Book(s,inputs,dr,sizes,widths,hex('b'),hex('c'));remote=new Remote(book,dir);Result prior=AiCompactBundle.verify(book.pointer,remote);
            remote.source=hex('e');remote.revision++;Observation observed=remote.inspect();String parent=digest(observed.pointer.getBytes(StandardCharsets.UTF_8));
            List<List<String>> metadata=direct().get("Metadata");for(List<String> row:metadata)if(row.get(0).equals("ledger_revision")||row.get(0).equals("final_revision"))row.set(1,"222");
            Planned p=prior.plan(target,n,targetSha,"p1",parent,remote.source,222,metadata.size()*2L);patch=AiCompactPatch.emit(dir,p,target,prior.details.sources,"p1");remote.releaseProof();
            Map<Grid,Rows> staged=new HashMap<>();Grid pg=new Grid(300,p.patchRows,6,"stage:next");staged.put(pg,patch);List<List<String>> ix=new ArrayList<>(),ds=new ArrayList<>();ix.add(INDEX);ds.add(DESCRIPTORS);
            for(Span sp:p.state.spans)ix.add(Arrays.asList(sp.source,Integer.toString(sp.start),Integer.toString(sp.count),sp.sha));
            Map<?,?> oldOverlay=(Map<?,?>)book.pointer.get("overlay");int oldDesc=(Integer)((Map<?,?>)oldOverlay.get("descriptors")).get("sheetId");book.data.get(oldDesc).read(1,1,ds::add);ds.add(Arrays.asList("p1","300",pg.owner,p.state.sources.get("p1").sha));
            Grid ig=new Grid(301,ix.size(),4,"stage:next"),dg=new Grid(302,ds.size(),4,"stage:next"),mg=new Grid(303,metadata.size(),2,"stage:next");staged.put(ig,AiCompactDetailsTest.memory(ix));staged.put(dg,AiCompactDetailsTest.memory(ds));staged.put(mg,AiCompactDetailsTest.memory(metadata));
            List<Object> manifest=new ArrayList<>();for(Object o:(List<?>)book.pointer.get("tables")){Map<?,?> t=(Map<?,?>)o;String name=(String)t.get("name");if(name.equals("Metadata")){Map<String,Object> entry=entry(mg,h(metadata));entry.put("name",name);manifest.add(entry);}else if(name.equals("Unit details"))manifest.add(obj("name",name,"rows",n,"cols",6,"sha256",targetSha,"storage","compact"));else manifest.add(t);}
            Map<String,Object> candidate=obj("schema",VERSION,"generation","next","proof_scope","OFFLINE_SYNTHETIC_ONLY","source_revision",222,"source_sha256",remote.source,"membership_sha256",hex('b'),"roster_sha256",hex('c'),"tables",manifest,"overlay",obj("parent_pointer_sha256",parent,"state_sha256",p.state.receipt(),"allocated",p.state.allocated,"index",entry(ig,h(ix)),"descriptors",entry(dg,h(ds))));
            priorResult=prior;stageInputs=staged;plan=new AiCompactPublication.Plan(prior,observed,candidate,staged);
        }
        AiCompactPublication.Plan reopen()throws IOException{return new AiCompactPublication.Plan(priorResult,plan.base,plan.candidate,stageInputs);}
        Journal journal(){return new Journal(new File(dir,"journal"));}
        public void close()throws IOException{remote.releaseProof();patch.close();for(File f:Objects.requireNonNull(dir.listFiles()))require(f.delete(),"fixture cleanup");require(dir.delete(),"fixture cleanup");}
    }
    static void fault(int at,boolean committed)throws Exception{try(Fixture f=new Fixture(3)){Remote r=f.remote;int i=at<0?f.plan.total()-1:at;r.failAt=i;r.committed=committed;refuse(()->AiCompactPublication.publish(f.plan,r,f.journal()));check(f.journal().load().pending);if(i<f.plan.total()-1||!committed)check(r.pointer.equals(f.plan.base.pointer));AiCompactPublication.publish(f.reopen(),r,f.journal());check(r.pointer.equals(f.plan.pointer)&&r.alloc==1&&r.writes==f.plan.total()-1);check(f.journal().load().next==f.plan.total()&&!f.journal().load().pending);int writes=r.writes;AiCompactPublication.publish(f.plan,r,f.journal());check(r.writes==writes);}}
    static void conflicts()throws Exception{
        try(Fixture f=new Fixture(3)){f.remote.failAt=0;f.remote.committed=true;refuse(()->AiCompactPublication.publish(f.plan,f.remote,f.journal()));f.remote.source=hex('f');refuse(()->AiCompactPublication.publish(f.plan,f.remote,f.journal()));check(f.remote.writes==0&&f.remote.pointer.equals(f.plan.base.pointer));}
        try(Fixture f=new Fixture(3)){f.remote.failAt=0;f.remote.committed=true;refuse(()->AiCompactPublication.publish(f.plan,f.remote,f.journal()));Grid g=f.remote.grids.get(300);f.remote.grids.put(300,new Grid(g.id,g.rows,g.cols,"manual"));refuse(()->AiCompactPublication.publish(f.plan,f.remote,f.journal()));check(f.remote.writes==0);}
        try(Fixture f=new Fixture(3)){f.remote.corrupt=true;refuse(()->AiCompactPublication.publish(f.plan,f.remote,f.journal()));refuse(()->AiCompactPublication.publish(f.plan,f.remote,f.journal()));check(f.remote.pointer.equals(f.plan.base.pointer));}
        try(Fixture f=new Fixture(3)){f.remote.failAt=f.plan.total()-1;refuse(()->AiCompactPublication.publish(f.plan,f.remote,f.journal()));f.remote.newData.get(300).get(0).set(2,"tampered");int writes=f.remote.writes;refuse(()->AiCompactPublication.publish(f.plan,f.remote,f.journal()));check(f.remote.pointer.equals(f.plan.base.pointer)&&f.remote.writes==writes);}
        try(Fixture f=new Fixture(3)){f.remote.failAt=0;refuse(()->AiCompactPublication.publish(f.plan,f.remote,f.journal()));f.remote.pointer="unrelated";refuse(()->AiCompactPublication.publish(f.plan,f.remote,f.journal()));check(f.remote.alloc==0);}
    }
    static void durable(int at,boolean committed,boolean child)throws Exception{
        try(Fixture f=new Fixture(3)){
            File file=new File(f.dir,"recovery.bin");Remote r=f.remote;int i=at<0?f.plan.total()-1:at;r.failAt=i;r.committed=committed;
            refuse(()->AiCompactRecovery.start(file,f.plan,r,f.journal()));check(file.isFile()&&f.journal().load().pending);
            f.patch.close(); // The original stage spool is gone; recovery cannot consult it.
            if(child){File remoteFile=new File(f.dir,"remote-fixture.bin");saveRemote(r,remoteFile);
                // Copy the journal so the independent JVM can complete the same remote snapshot.
                File childJournal=new File(f.dir,"child-journal");Files.copy(f.journal().file.toPath(),childJournal.toPath());
                Process proc=new ProcessBuilder(new File(System.getProperty("java.home"),"bin/java").getPath(),"-Xmx64m","-cp",System.getProperty("java.class.path"),AiCompactPublicationTest.class.getName(),"restore-and-publish",file.getPath(),childJournal.getPath(),remoteFile.getPath()).inheritIO().start();check(proc.waitFor()==0);check(new Journal(childJournal).load().next==f.plan.total());}
            AiCompactPublication.Plan recovered=AiCompactRecovery.load(file,f.journal().load());check(recovered.fingerprint.equals(f.plan.fingerprint)&&recovered.pointer.equals(f.plan.pointer));
            AiCompactRecovery.resume(file,r,f.journal());check(r.alloc==1&&r.writes==f.plan.total()-1&&r.pointer.equals(f.plan.pointer));
            int writes=r.writes;AiCompactRecovery.resume(file,r,f.journal());check(r.writes==writes&&!f.journal().load().pending);
        }
    }
    // This snapshot belongs only to the deterministic mock server, not the client plan.
    static void saveRemote(Remote r,File file)throws IOException{
        try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file)))){
            out.writeLong(r.revision);out.writeUTF(r.pointer);out.writeUTF(r.source);out.writeInt(r.alloc);out.writeInt(r.writes);out.writeInt(r.mutations);out.writeInt(r.newData.size());
            for(Map.Entry<Integer,List<List<String>>> e:r.newData.entrySet()){Grid g=r.grids.get(e.getKey());out.writeInt(g.id);out.writeInt(g.rows);out.writeInt(g.cols);out.writeUTF(g.owner);for(List<String> row:e.getValue())for(String cell:row)out.writeUTF(cell);}
        }
    }
    static void restoreRemote(Remote r,File file)throws IOException{
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
            r.revision=in.readLong();r.pointer=in.readUTF();r.source=in.readUTF();r.alloc=in.readInt();r.writes=in.readInt();r.mutations=in.readInt();int n=in.readInt();require(n>=0&&n<=8,"mock snapshot grids");
            for(int i=0;i<n;i++){Grid g=new Grid(in.readInt(),in.readInt(),in.readInt(),in.readUTF());require(g.rows>0&&g.rows<=100&&g.cols>0&&g.cols<=128&&!r.grids.containsKey(g.id),"mock snapshot shape");r.grids.put(g.id,g);List<List<String>> rows=new ArrayList<>();for(int a=0;a<g.rows;a++){List<String> row=new ArrayList<>();for(int c=0;c<g.cols;c++)row.add(in.readUTF());rows.add(row);}r.newData.put(g.id,rows);}require(in.read()==-1,"mock snapshot trailing");
        }
    }
    static void corruptRecovery()throws Exception{
        try(Fixture f=new Fixture(3)){
            File file=new File(f.dir,"recovery.bin");AiCompactRecovery.save(file,f.plan);refuse(()->AiCompactRecovery.resume(file,f.remote,f.journal()));check(f.remote.alloc==0);
            refuse(()->AiCompactRecovery.save(file,f.plan));f.journal().save(new AiStagedPublisher.Progress(f.plan.fingerprint,0,f.plan.base.revision,false));
            refuse(()->AiCompactRecovery.load(file,new AiStagedPublisher.Progress(hex('f'),0,f.plan.base.revision,false)));
            try(RandomAccessFile out=new RandomAccessFile(file,"rw")){out.seek(out.length()-1);int b=out.read();out.seek(out.length()-1);out.write(b=='x'?'y':'x');}
            refuse(()->AiCompactRecovery.resume(file,f.remote,f.journal()));check(f.remote.alloc==0&&f.remote.writes==0);
        }
        try(Fixture f=new Fixture(3)){File file=new File(f.dir,"recovery.bin");AiCompactRecovery.save(file,f.plan);f.journal().save(new AiStagedPublisher.Progress(f.plan.fingerprint,0,f.plan.base.revision,false));try(RandomAccessFile out=new RandomAccessFile(file,"rw")){out.setLength(out.length()-1);}refuse(()->AiCompactRecovery.resume(file,f.remote,f.journal()));check(f.remote.alloc==0);}
    }
    static void observedRecovery()throws Exception{
        for(long step:new long[]{0,3})for(boolean committed:new boolean[]{false,true})for(int at:new int[]{0,1,-1})try(Fixture f=new Fixture(3)){
            Remote r=f.remote;r.revisionStep=step;r.failAt=at<0?f.plan.total()-1:at;r.committed=committed;
            File file=new File(f.dir,"observed.bin");refuse(()->AiCompactRecovery.startObserved(file,f.plan,r,f.journal()));check(f.journal().load().pending);
            f.patch.close();r.revision+=5;r.delaySource=1;
            AiCompactRecovery.resumeObserved(file,r,f.journal());check(r.alloc==1&&r.writes==f.plan.total()-1&&r.pointer.equals(f.plan.pointer));check(f.journal().load().revision==r.revision&&!f.journal().load().pending);
            int writes=r.writes;AiCompactRecovery.resumeObserved(file,r,f.journal());check(r.writes==writes);
        }
        // Coalesced revision does not hide an edited completed prefix or dirty future range.
        for(boolean prefix:new boolean[]{false,true})try(Fixture f=new Fixture(3)){
            Remote r=f.remote;r.revisionStep=0;r.failAt=2;r.committed=false;
            refuse(()->AiCompactPublication.publishObserved(f.plan,r,f.journal()));int writes=r.writes;
            List<List<String>> dirty=r.newData.get(prefix?300:302);List<String> altered=new ArrayList<>(dirty.get(0));altered.set(0,"external edit");dirty.set(0,altered);
            refuse(()->AiCompactPublication.publishObserved(f.plan,r,f.journal()));check(r.writes==writes&&r.pointer.equals(f.plan.base.pointer));
        }
        try(Fixture f=new Fixture(3)){Remote r=f.remote;r.revisionStep=0;r.failAt=0;r.committed=true;refuse(()->AiCompactPublication.publishObserved(f.plan,r,f.journal()));r.source=hex('f');refuse(()->AiCompactPublication.publishObserved(f.plan,r,f.journal()));check(r.writes==0);}
        try(Fixture f=new Fixture(3)){Remote r=f.remote;r.revisionStep=0;r.failAt=0;r.committed=true;refuse(()->AiCompactPublication.publishObserved(f.plan,r,f.journal()));r.revision--;refuse(()->AiCompactPublication.publishObserved(f.plan,r,f.journal()));check(r.writes==0);}
    }
    static void orphanRetry()throws Exception{
        try(Fixture f=new Fixture(3)){File file=new File(f.dir,"orphan.bin");AiCompactRecovery.save(file,f.plan);f.remote.revisionStep=0;AiCompactRecovery.startObserved(file,f.plan,f.remote,f.journal());check(f.remote.alloc==1&&f.remote.writes==f.plan.total()-1);}
        try(Fixture f=new Fixture(3)){File file=new File(f.dir,"orphan.bin");AiCompactRecovery.save(file,f.plan);f.remote.allocate(f.plan.additions);refuse(()->AiCompactRecovery.startObserved(file,f.plan,f.remote,f.journal()));check(f.remote.alloc==1&&f.remote.writes==0&&f.journal().load()==null);}
    }
    static void observedLarge()throws Exception{
        for(int changed:new int[]{1,100}){long start=System.nanoTime();try(Fixture f=new Fixture(164277,null,changed)){long planned=System.nanoTime();f.remote.revisionStep=0;f.remote.failAt=f.plan.total()-1;f.remote.committed=true;File file=new File(f.dir,"observed.bin");refuse(()->AiCompactRecovery.startObserved(file,f.plan,f.remote,f.journal()));f.patch.close();f.remote.revision+=3;AiCompactRecovery.resumeObserved(file,f.remote,f.journal());check(f.remote.alloc==1&&f.remote.writes==f.plan.total()-1&&f.remote.pointer.equals(f.plan.pointer));System.out.printf(Locale.ROOT,"observed rows=164277 changed_groups=%d plan_ms=%d publication_ms=%d alloc=%d writes=%d page_callbacks=%d inspections=%d source_checks=%d recovery_bytes=%d PASS%n",changed,(planned-start)/1000000,(System.nanoTime()-planned)/1000000,f.remote.alloc,f.remote.writes,f.remote.reads,f.remote.inspections,f.remote.sourceChecks,file.length());}}
    }
    public static void main(String[] args)throws Exception{
        if(args.length==4&&args[0].equals("restore-and-publish")){try(Fixture f=new Fixture(3)){f.patch.close();restoreRemote(f.remote,new File(args[3]));File file=new File(args[1]);Journal j=new Journal(new File(args[2]));AiCompactPublication.Plan p=AiCompactRecovery.load(file,j.load());AiCompactRecovery.resume(file,f.remote,j);check(f.remote.alloc==1&&f.remote.writes==p.total()-1&&f.remote.pointer.equals(p.pointer)&&j.load().next==p.total());System.out.println("fresh JVM exact recovery and mock-server publication PASS");}return;}
        for(boolean committed:new boolean[]{false,true})for(int at:new int[]{0,1,-1})fault(at,committed);conflicts();
        for(boolean committed:new boolean[]{false,true})for(int at:new int[]{0,1,-1})durable(at,committed,(at==-1||at==0)&&committed);corruptRecovery();observedRecovery();orphanRetry();
        if(args.length>0&&args[0].equals("observed-large"))observedLarge();else if(args.length>0){for(int changed:new int[]{1,100}){long start=System.nanoTime();try(Fixture f=new Fixture(164277,null,changed)){long planned=System.nanoTime();f.remote.failAt=f.plan.total()-1;f.remote.committed=true;File file=new File(f.dir,"recovery.bin");refuse(()->AiCompactRecovery.start(file,f.plan,f.remote,f.journal()));f.patch.close();AiCompactRecovery.resume(file,f.remote,f.journal());System.out.println("recovery_bytes="+file.length());check(f.remote.alloc==1&&f.remote.writes==f.plan.total()-1&&f.remote.pointer.equals(f.plan.pointer));System.out.printf(Locale.ROOT,"large rows=164277 changed_groups=%d plan_ms=%d publication_ms=%d alloc=%d writes=%d data_page_callbacks=%d inspections=%d source_checks=%d chunks=%d cells=%d max_raw_bytes=%d max_rows=%d PASS%n",changed,(planned-start)/1000000,(System.nanoTime()-planned)/1000000,f.remote.alloc,f.remote.writes,f.remote.reads,f.remote.inspections,f.remote.sourceChecks,f.plan.parts.size(),f.remote.inspect().cells,f.remote.maxRaw,f.remote.maxRows);}}}
        System.out.println("compact publication assertions="+assertions+" PASS");
    }
}

package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactBundle.*;
import static com.hmoobgod.bfrevivedsync.AiCompactDetails.Rows;

/** Experimental exclusive compact writer. Uses the existing RAW wire and durable
 * journal contract. Strict mode requires one revision per mutation; observed mode
 * proves contents across coalesced versions. No production transport binding or
 * atomic Sheets CAS. Restore the exact immutable plan on restart. */
final class AiCompactPublication {
    interface Backend extends AiCompactBundle.Backend {
        void verifySource(long revision, String digest) throws IOException;
        void allocate(List<Grid> additions) throws IOException;
        void write(AiStagePlan.Chunk chunk) throws IOException;
        // Only the injected private acceptance transport can opt into foreground-format writes.
        default boolean allowsForegroundPublication(){return false;}
        default void releaseProof() throws IOException {}
        default boolean packedBatchSupported(){return false;}
        default void writeBatch(List<AiStagePlan.Chunk> chunks)throws IOException{throw new IOException("Atomic packed batch unavailable");}
        /** Exact grouped readback; transports may coalesce bounded ranges. */
        default void compareBatch(List<AiStagePlan.Chunk> chunks,boolean blank)throws IOException{
            for(AiStagePlan.Chunk c:chunks)require(matches(this,c,blank),blank?"inactive packed range not blank":"packed readback mismatch");
        }

    }
    static final class Part {
        final Grid grid; final int start,count; final String sha;
        Part(Grid g,AiStagePlan.Chunk c){grid=g;start=c.start;count=c.rows.size();sha=digest(c.rawBytes());}
        List<Object> wire(){return Arrays.asList(grid.id,start,count,sha);}
    }
    static final class Plan {
        final Observation base; final long priorRevision; final String pointer, fingerprint;
        final Map<?,?> candidate; final List<Grid> additions,all;
        final Map<Integer,Rows> inputs; final List<Part> parts;
        final AiStagePlan.Chunk pointerChunk;
        Plan(Result prior,Observation base,Map<?,?> candidate,Map<Grid,Rows> staged)throws IOException{
            this(verifiedPrior(prior,base),base,candidate,staged);
        }
        Plan(AiPackedBundle.Proof prior,Observation base,Map<?,?> candidate,Map<Grid,Rows> staged)throws IOException{
            this(verifiedPackedPrior(prior,base,candidate),base,candidate,staged);
        }
        private static long verifiedPackedPrior(AiPackedBundle.Proof prior,Observation base,Map<?,?> candidate)throws IOException{
            require(prior!=null&&candidate!=null&&prior.foreground==foregroundCandidate(candidate)&&base!=null&&base.pointer.equals(prior.observed.pointer)&&base.grids.equals(prior.observed.grids)&&base.revision>=prior.observed.revision,"prior observation changed");return prior.revision;
        }
        private static long verifiedPrior(Result prior,Observation base)throws IOException{
            require(prior!=null&&base!=null&&base.pointer.equals(prior.observed.pointer)&&base.grids.equals(prior.observed.grids)&&base.revision>=prior.observed.revision,"prior observation changed");return prior.state.revision;
        }
        private Plan(long priorRevision,Observation base,Map<?,?> candidate,Map<Grid,Rows> staged)throws IOException{
            require(priorRevision>0&&base!=null&&candidate!=null&&staged!=null&&!staged.isEmpty(),"compact plan inputs");
            this.priorRevision=priorRevision;this.base=base;this.candidate=candidate;pointer=new String(encode(candidate),StandardCharsets.UTF_8);
            boolean packed=AiSegmentedBundle.isPacked(candidate.get("schema"));
            boolean foreground=foregroundCandidate(candidate);
            require(literal(pointer)&&!pointer.equals(base.pointer)&&(packed||VERSION.equals(candidate.get("schema")))&&(foreground?"FOREGROUND_CONFIRMED_LEDGER":"OFFLINE_SYNTHETIC_ONLY").equals(candidate.get("proof_scope")),"compact schema");
            Object gen=candidate.get("generation"),rev=candidate.get("source_revision"),overlay=candidate.get("overlay");
            require(gen instanceof String&&((String)gen).matches("[A-Za-z0-9_-]{1,64}")&&rev instanceof Number&&((Number)rev).longValue()>priorRevision&&((Number)rev).longValue()<=base.revision&&base.source.equals(candidate.get("source_sha256"))&&(packed||overlay instanceof Map),"candidate source");
            if(!packed)require(digest(base.pointer.getBytes(StandardCharsets.UTF_8)).equals(((Map<?,?>)overlay).get("parent_pointer_sha256")),"parent pointer proof");
            Map<Integer,Grid> combined=new TreeMap<>(base.grids);Map<Integer,Rows> sources=new TreeMap<>();List<Grid> add=new ArrayList<>();
            for(Map.Entry<Grid,Rows> e:staged.entrySet()){
                Grid g=e.getKey();require(g!=null&&g.id>=0&&g.rows>0&&g.cols>0&&g.cols<=128&&g.owner.equals("stage:"+gen)&&!combined.containsKey(g.id)&&e.getValue()!=null,"new grid identity");
                combined.put(g.id,g);sources.put(g.id,e.getValue());add.add(g);
            }
            add.sort(Comparator.comparingInt(g->g.id));additions=Collections.unmodifiableList(add);all=Collections.unmodifiableList(new ArrayList<>(combined.values()));inputs=Collections.unmodifiableMap(sources);
            long added=0;for(Grid g:additions)added=AiWorkbookCapacity.addGrid(added,g.rows,g.cols);AiWorkbookCapacity.require(base.cells,added);
            Observation projected=new Observation(pointer,base.source,base.revision,all);
            if(!packed)require(projected.cells<=AiCompactDetails.BOOK_CELLS&&((Map<?,?>)overlay).get("allocated") instanceof Number&&((Number)((Map<?,?>)overlay).get("allocated")).longValue()>=projected.cells,"candidate allocation");
            List<Part> descriptors=new ArrayList<>();
            for(Grid g:additions)describe(g,inputs.get(g.id),descriptors);
            parts=Collections.unmodifiableList(descriptors);
            require(base.revision<=Long.MAX_VALUE-parts.size()-2L,"revision overflow");
            int pointerId=-1;for(Grid g:base.grids.values())if(g.owner.equals("pointer"))pointerId=g.id;
            pointerChunk=AiStagePlan.compactChunk(pointerId,0,1,Collections.singletonList(Collections.singletonList(pointer)));
            List<Object> shape=new ArrayList<>(),hashes=new ArrayList<>();for(Grid g:all)shape.add(Arrays.asList(g.id,g.rows,g.cols,g.owner));for(Part p:parts)hashes.add(p.wire());
            fingerprint=digest(encode(Arrays.asList("compact-publication-v2",priorRevision,base.pointer,base.source,base.revision,shape,hashes,pointer)));
        }
        // Only a matching, previously persisted journal can authorize a restored plan.
        static Plan restore(long priorRevision,Observation base,Map<?,?> candidate,Map<Grid,Rows> staged,String fingerprint)throws IOException{
            require(validHash(fingerprint),"missing recovery fingerprint");Plan p=new Plan(priorRevision,base,candidate,staged);require(p.fingerprint.equals(fingerprint),"restored plan fingerprint");return p;
        }
        private static void describe(Grid g,Rows source,List<Part> out)throws IOException{
            final class Builder implements AiCompactDetails.Sink {
                int start,seen,bytes;final List<List<String>> rows=new ArrayList<>();
                void flush()throws IOException{if(rows.isEmpty())return;require(out.size()<20000,"compact chunk count");out.add(new Part(g,AiStagePlan.compactChunk(g.id,start,g.cols,rows)));start+=rows.size();rows.clear();bytes=0;}
                public void row(List<String> r)throws IOException{
                    require(seen++<g.rows&&r!=null&&r.size()==g.cols,"stage row shape");for(Object v:r)require(literal(v),"stage literal");
                    int n=encode(r).length;
                    if(!rows.isEmpty()&&(rows.size()>=Math.min(AiStagePlan.MAX_ROWS,AiStagePlan.MAX_CELLS/g.cols)|| (long)bytes+1+n>AiStagePlan.compactBodyBudget(g.id,start,g.cols)))flush();
                    require(n<=AiStagePlan.compactBodyBudget(g.id,start,g.cols),"stage row exceeds RAW cap");
                    bytes+=n+(rows.isEmpty()?0:1);rows.add(new ArrayList<>(r));
                }
            }
            Builder builder=new Builder();for(int start=0;start<g.rows;){int n=Math.min(g.rows-start,Math.min(AiStagePlan.MAX_ROWS,AiStagePlan.MAX_CELLS/g.cols));source.read(start,n,builder);require(builder.seen==start+n,"stage row count");start+=n;}builder.flush();require(builder.start==g.rows,"stage coverage");
        }
        AiStagePlan.Chunk chunk(int index)throws IOException{
            if(index==parts.size()+1)return pointerChunk;
            Part p=parts.get(index-1);List<List<String>> rows=new ArrayList<>();long[] bytes={0};inputs.get(p.grid.id).read(p.start,p.count,r->{require(rows.size()<p.count&&r!=null&&r.size()==p.grid.cols,"stage replay shape");for(Object v:r)require(literal(v),"stage replay literal");bytes[0]+=encode(r).length+(rows.isEmpty()?0:1);require(bytes[0]<=AiStagePlan.compactBodyBudget(p.grid.id,p.start,p.grid.cols),"stage replay bytes");rows.add(new ArrayList<>(r));});
            require(rows.size()==p.count,"stage replay count");AiStagePlan.Chunk c=AiStagePlan.compactChunk(p.grid.id,p.start,p.grid.cols,rows);require(digest(c.rawBytes()).equals(p.sha),"stage replay changed");return c;
        }
        int total(){return parts.size()+2;} // allocation, data, pointer
    }
    private static Observation stable(Plan p,Backend b,long rev,boolean allocated,boolean published)throws IOException{
        Observation a=b.inspect();Map<Integer,Grid> expected=new TreeMap<>();for(Grid g:allocated?p.all:p.base.grids.values())expected.put(g.id,g);
        require(a.revision==rev&&a.source.equals(p.base.source)&&a.pointer.equals(published?p.pointer:p.base.pointer)&&a.grids.equals(expected),"publication observation conflict");
        b.verifySource(rev,p.base.source);require(a.same(b.inspect()),"publication source observation moved");return a;
    }
    static void candidate(Plan p,Backend b,Observation actual,boolean planned)throws IOException{
        Set<Integer> used=new HashSet<>();Observation virtual=new Observation(p.pointer,actual.source,actual.revision,p.all);
        try { AiCompactBundle.Backend reader=new AiCompactBundle.Backend(){
            public Observation inspect()throws IOException{fence(actual,b.inspect());return virtual;}
            public Rows rows(int id)throws IOException{used.add(id);return planned&&p.inputs.containsKey(id)?p.inputs.get(id):b.rows(id);}
            public Rows physical(Grid g,String sha)throws IOException{used.add(g.id);return planned&&p.inputs.containsKey(g.id)?p.inputs.get(g.id):b.physical(g,sha);}
            public AiPackedDetails.Decoder packedDecoder()throws IOException{return b.packedDecoder();}
            public boolean foregroundSchema(){return b.foregroundSchema();}
        };
        if(AiSegmentedBundle.isPacked(p.candidate.get("schema")))AiPackedBundle.verify(p.candidate,reader);else AiCompactBundle.verify(p.candidate,reader);
        require(used.containsAll(p.inputs.keySet()),"unreferenced new grid");
        b.verifySource(actual.revision,p.base.source);fence(actual,b.inspect());
        } finally { b.releaseProof(); }
    }
    static boolean matches(Backend b,AiStagePlan.Chunk c,boolean blank)throws IOException{
        int[] n={0};boolean[] equal={true};b.rows(c.sheet).read(c.start,c.rows.size(),r->{require(n[0]<c.rows.size()&&r!=null&&r.size()==c.width(),"stage readback shape");for(Object v:r)require(literal(v),"stage readback literal");if(blank){for(String v:r)if(!v.isEmpty())equal[0]=false;}else if(!r.equals(c.rows.get(n[0])))equal[0]=false;n[0]++;});require(n[0]==c.rows.size(),"stage readback count");return equal[0];
    }
    static boolean foregroundCandidate(Map<?,?> candidate){return AiSegmentedBundle.LIVE_VERSION.equals(candidate.get("schema"));}
    static void requireDomain(Plan p,Backend b)throws IOException{
        boolean foreground=foregroundCandidate(p.candidate);
        require(p.pointer.equals(new String(encode(p.candidate),StandardCharsets.UTF_8))&&foreground==b.foregroundSchema()&&(!foreground||b.allowsForegroundPublication()),"compact publication domain not authorized");
    }
    static void publish(Plan p,Backend b,AiStagedPublisher.Journal journal)throws IOException{
        requireDomain(p,b);
        AiStagedPublisher.Progress j=journal.load();
        if(j==null){stable(p,b,p.base.revision,false,false);j=new AiStagedPublisher.Progress(p.fingerprint,0,p.base.revision,false);journal.save(j);}
        require(p.fingerprint.equals(j.plan)&&j.next>=0&&j.next<=p.total()&&j.revision==p.base.revision+j.next&&j.pendingCount<=1&&!(j.next==p.total()&&j.pending),"compact journal mismatch");
        for(int i=j.next;i<p.total();i++){
            long rev=p.base.revision+i;boolean pointer=i==p.total()-1,alloc=i==0;
            AiStagePlan.Chunk chunk=alloc?null:p.chunk(i);
            Observation seen=b.inspect();
            if(j.pending&&seen.revision==rev+1){Observation applied=stable(p,b,rev+1,true,pointer);if(!alloc&&!pointer)require(matches(b,chunk,false),"pending stage differs");if(pointer)candidate(p,b,applied,false);require(applied.same(b.inspect()),"pending observation moved");}
            else {
                Observation before=stable(p,b,rev,!alloc,false);
                if(pointer)candidate(p,b,before,false);else if(!alloc)require(matches(b,chunk,true),"inactive range not blank");else candidate(p,b,before,true);
                require(before.same(b.inspect()),"write fence moved");journal.save(new AiStagedPublisher.Progress(p.fingerprint,i,rev,true));
                require(before.same(b.inspect()),"post-journal fence moved");
                if(alloc)b.allocate(p.additions);else b.write(chunk);
                Observation after=stable(p,b,rev+1,true,pointer);if(!alloc&&!pointer)require(matches(b,chunk,false),"stage readback mismatch");if(pointer)candidate(p,b,after,false);require(after.same(b.inspect()),"write readback moved");
            }
            j=new AiStagedPublisher.Progress(p.fingerprint,i+1,rev+1,false);journal.save(j);
        }
        Observation done=stable(p,b,p.base.revision+p.total(),true,true);candidate(p,b,done,false);require(done.same(b.inspect()),"final observation moved");
    }
    /** Observed Drive versions are monotonic fences, not mutation counters. Only
     * read-only proofs retry. Pending operations are classified by exact contents
     * under a stable source/ownership/pointer observation, never by version alone.
     * Exclusive synthetic/disposable transport only; Sheets has no atomic CAS. */
    static void publishObserved(Plan p,Backend b,AiStagedPublisher.Journal journal)throws IOException{
        requireDomain(p,b);
        if(AiSegmentedBundle.isPacked(p.candidate.get("schema"))&&b.packedBatchSupported()){AiPackedObservedPublication.publish(p,b,journal);return;}
        AiStagedPublisher.Progress j=journal.load();
        if(j==null){
            Observation fresh=observe(p,b,p.base.revision,o->{layout(p,o,false,false);});
            j=new AiStagedPublisher.Progress(p.fingerprint,0,fresh.revision,false);journal.save(j);
        }
        validateObservedCursor(p,j);
        require(j.pendingCount<=1,"Grouped packed recovery requires atomic batch backend");
        final AiStagedPublisher.Progress saved=j;
        final int[] recovered={j.next};
        Observation resumed=observe(p,b,j.revision,o->{
            recovered[0]=saved.next;
            if(saved.next==p.total()){layout(p,o,true,true);candidate(p,b,o,false);return;}
            if(saved.next==0){
                if(saved.pending&&hasAllocation(p,o)){layout(p,o,true,false);prefix(p,b,1);recovered[0]=1;}
                else {layout(p,o,false,false);return;}
                candidate(p,b,o,true);return;
            }
            boolean pointer=saved.next==p.total()-1;
            boolean published=pointer&&saved.pending&&p.pointer.equals(o.pointer);
            layout(p,o,true,published);
            if(published){candidate(p,b,o,false);recovered[0]=p.total();return;}
            // Check every confirmed chunk and every still-unwritten range. A
            // pending chunk may be all exact or all blank; mixed content stops.
            if(saved.pending&&!pointer&&matches(b,p.chunk(saved.next),false))recovered[0]++;
            prefix(p,b,recovered[0]);
            candidate(p,b,o,pointer?false:true);
        });
        boolean retry=saved.pending&&recovered[0]==saved.next;
        int next=recovered[0];long revision=resumed.revision;
        if(!retry)journal.save(new AiStagedPublisher.Progress(p.fingerprint,next,revision,false));
        while(next<p.total()){
            final int i=next;final long minimum=revision;final boolean repairing=retry;
            final boolean alloc=i==0,pointer=i==p.total()-1;
            final AiStagePlan.Chunk c=alloc?null:p.chunk(i);
            Observation before=observe(p,b,minimum,o->{
                layout(p,o,!alloc,false);
                if(alloc)candidate(p,b,o,true);
                else if(pointer)candidate(p,b,o,false);
                else {
                    if(repairing||o.revision!=minimum){prefix(p,b,i);candidate(p,b,o,true);}
                    require(matches(b,c,true),"inactive range not blank");
                }
            });
            journal.save(new AiStagedPublisher.Progress(p.fingerprint,i,before.revision,true));
            fence(before,b.inspect()); // no automatic POST retry after arming
            if(alloc)b.allocate(p.additions);else b.write(c);
            Observation after=observe(p,b,before.revision,o->{
                layout(p,o,true,pointer);
                if(alloc)prefix(p,b,1);
                else if(pointer)candidate(p,b,o,false);
                else require(matches(b,c,false),"stage readback mismatch");
                // A moved revision can include unrelated changes. Re-prove the
                // confirmed prefix, blank tail and retained source in that case.
                if(!pointer&&o.revision!=before.revision){prefix(p,b,i+1);candidate(p,b,o,true);}
            });
            next++;revision=after.revision;retry=false;
            journal.save(new AiStagedPublisher.Progress(p.fingerprint,next,revision,false));
        }
        observe(p,b,revision,o->{layout(p,o,true,true);candidate(p,b,o,false);});
    }
    static void validateObservedCursor(Plan p,AiStagedPublisher.Progress j)throws IOException{
        require(j!=null&&p.fingerprint.equals(j.plan)&&j.next>=0&&j.next<=p.total()&&j.revision>=p.base.revision&&j.pendingCount>=0&&j.pendingCount<=AiStagePlan.BATCH_CHUNKS&&j.pendingCount<=p.total()-j.next&&!(j.next==p.total()&&j.pending),"observed compact journal mismatch");
        require(j.pendingCount<=1||(AiSegmentedBundle.isPacked(p.candidate.get("schema"))&&j.next>0&&j.next+j.pendingCount<=p.total()-1),"observed compact grouped cursor");
    }
    interface ObservedProof {void check(Observation observation)throws IOException;}
    static Observation observe(Plan p,Backend b,long minimum,ObservedProof proof)throws IOException{return observe(p,b,minimum,true,proof);}
    static Observation observe(Plan p,Backend b,long minimum,boolean source,ObservedProof proof)throws IOException{
        return R112StableRead.prove(minimum,()->b.inspect().revision,rev->{
            Observation o=b.inspect();R112StableRead.sameRevision(rev,o.revision);
            require(p.base.source.equals(o.source),"compact source changed");
            if(source)b.verifySource(rev,p.base.source);proof.check(o);fence(o,b.inspect());return o;
        });
    }
    static void fence(Observation a,Observation b)throws IOException{
        R112StableRead.sameRevision(a.revision,b.revision);require(a.same(b),"compact observation changed");
    }
    static boolean hasAllocation(Plan p,Observation o){
        return o.grids.size()==p.all.size()&&o.grids.values().containsAll(p.all);
    }
    static void layout(Plan p,Observation o,boolean allocated,boolean published)throws IOException{
        require((allocated?hasAllocation(p,o):p.base.grids.equals(o.grids))&&(published?p.pointer:p.base.pointer).equals(o.pointer),"compact layout or pointer conflict");
    }
    static void prefix(Plan p,Backend b,int next)throws IOException{
        for(int i=1;i<p.total()-1;i++)require(matches(b,p.chunk(i),i>=next),i<next?"completed compact range changed":"unwritten compact range changed");
    }

}

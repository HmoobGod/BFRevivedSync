package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;

/** Host control-flow checks. Actual retained tables and native parser are
 * exercised by the existing combined-production Android regression. */
public final class R216DeferredProofTest {
    static int checks;
    static final String SOURCE=String.join("",Collections.nCopies(64,"a"));
    static final List<AiStagePlan.Grid> GRIDS=Collections.singletonList(new AiStagePlan.Grid(1,1,1,"pointer"));
    static final AiStagedPublisher.Inspection EXPECTED=new AiStagedPublisher.Inspection(10,SOURCE,GRIDS);
    static void check(boolean yes){if(!yes)throw new AssertionError("R216 assertion "+checks);checks++;}
    interface Work {void run()throws IOException;}
    static void refuse(Work w)throws IOException{try{w.run();throw new AssertionError("expected refusal");}catch(IOException expected){checks++;}}
    static class Remote implements AiStagedPublisher.Backend {
        long revision=10; int inspections,proofs,ends,builds; boolean fail,moveAtProof,moveAtEnd,alwaysMove,wrongLayout,wrongSource,regress;
        final List<String> trace=new ArrayList<>();
        public AiStagedPublisher.Inspection inspect(){throw new AssertionError("fresh inspection required");}
        public AiStagedPublisher.Inspection inspectFresh(){inspections++;trace.add("inspect");return new AiStagedPublisher.Inspection(revision,wrongSource?"wrong":SOURCE,wrongLayout?Collections.emptyList():GRIDS);}
        public void verifySource(long at)throws IOException{proofs++;trace.add("source");check(at==revision);if(fail)throw new IOException("literal source mismatch");if(moveAtProof){moveAtProof=false;throw new AiStagedPublisher.ObservationMoved("moved",++revision);}}
        public long observedRevision(){ends++;trace.add("end");if(regress)return revision-1;if(moveAtEnd||alwaysMove){moveAtEnd=false;revision++;}return revision;}
        AiStagePlan build(){builds++;trace.add("build");return null;}
        long run()throws IOException{return AiStagedPublisher.verifyUnchangedDeferred(EXPECTED,this,this::build);}
        public List<? extends List<?>> read(AiStagePlan.Chunk chunk){throw new AssertionError("no table read for a cache miss");}
        public void write(AiStagePlan.Chunk chunk){throw new AssertionError("read only");}
    }
    public static void main(String[] args)throws Exception{
        Remote normal=new Remote();check(normal.run()==0);check(normal.trace.equals(Arrays.asList("inspect","source","build","end")));
        Remote failed=new Remote();failed.fail=true;refuse(failed::run);check(failed.builds==0&&failed.ends==0);
        Remote moved=new Remote();moved.moveAtProof=true;check(moved.run()==0);check(moved.proofs==2&&moved.builds==1&&moved.ends==1);
        Remote late=new Remote();late.moveAtEnd=true;check(late.run()==0);check(late.proofs==2&&late.builds==2&&late.ends==2);
        Remote unstable=new Remote();unstable.alwaysMove=true;refuse(unstable::run);check(unstable.proofs==3&&unstable.builds==3);
        Remote layout=new Remote();layout.wrongLayout=true;refuse(layout::run);check(layout.proofs==0&&layout.builds==0);
        Remote source=new Remote();source.wrongSource=true;refuse(source::run);check(source.proofs==0&&source.builds==0);
        Remote regressed=new Remote();regressed.regress=true;refuse(regressed::run);check(regressed.proofs==1&&regressed.builds==1);
        Remote older=new Remote();older.revision=9;refuse(older::run);check(older.proofs==0&&older.builds==0);
        Remote buildFail=new Remote();refuse(()->AiStagedPublisher.verifyUnchangedDeferred(EXPECTED,buildFail,()->{throw new IOException("invalid plan");}));check(buildFail.proofs==1&&buildFail.ends==0);
        System.out.println("R216 deferred source-first proof: "+checks+" assertions PASS; no writes; full retained-grid proof exercised separately in native CI.");
    }
}

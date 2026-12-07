package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
public final class R92RevisionTest {
    static int n;
    static void check(boolean b,String label){if(!b)throw new AssertionError(label);n++;}
    static final class Fake implements R92Revision.Version{
        final long[] samples;int calls;Fake(long... samples){this.samples=samples;}
        public long read(){if(calls>=samples.length)throw new AssertionError("unexpected version read");return samples[calls++];}
    }
    static R92Revision.Result run(Fake f,int writes,boolean tail,boolean history)throws IOException{
        return R92Revision.reconcile(218,writes,f,()->tail,()->history);
    }
    public static void main(String[] args)throws Exception{
        Fake delayed=new Fake(218,218,219,219);int[] checks={0};
        R92Revision.Result ok=R92Revision.reconcile(218,1,delayed,()->true,()->{checks[0]++;return true;});
        check(ok.accepted&&ok.observed==219&&checks[0]==1&&delayed.calls==4,"owner late sequence");
        check(!run(new Fake(218,219),1,true,false).accepted,"late version cannot certify edited history");
        check(!run(new Fake(218,220),1,true,true).accepted,"unexpected advance");
        check(!run(new Fake(218,218,218,218),1,true,true).accepted,"bounded stale read");
        check(!run(new Fake(218,217),1,true,true).accepted,"backwards revision");
        check(!run(new Fake(218,-1),1,true,true).accepted,"unavailable revision");
        check(!run(new Fake(218,219),1,false,true).accepted,"tail conflict");
        check(!run(new Fake(218,219,220),1,true,true).accepted,"edit during scan");
        check(run(new Fake(219,219),1,true,false).accepted,"ordinary verified append");
        check(run(new Fake(218,218),0,true,false).accepted,"unchanged sync");
        check(!run(new Fake(219),0,true,true).accepted,"unexplained no-write advance");
        check(run(new Fake(218,219,220,220),2,true,true).accepted,"multiple appends");
        String scope="bulk-"+String.join("",Collections.nCopies(64,"a"));
        R80BulkIndex a=new R80BulkIndex(scope),b=new R80BulkIndex(scope),c=new R80BulkIndex(scope);
        List<String> r=new ArrayList<>(Collections.nCopies(12,""));r.set(0,"synthetic");r.set(1,"other");r.set(8,"first");
        a.observe(r);b.observe(r);r.set(8,"edited");c.observe(r);
        r.set(8,"same tail");a.observe(r);b.observe(r);c.observe(r);
        check(a.sameHistory(b),"equal ledger");check(!a.sameHistory(c),"historical edit with same tail");
        a.version(218);R80BulkIndex restored=R80BulkIndex.decodeCheckpoint(a.encodeCheckpoint("synthetic-tracker"),"synthetic-tracker",scope,218);
        check(a.sameHistory(restored),"checkpoint hash round trip");
        r.set(8,"new row");a.observe(r);restored.observe(r);check(a.sameHistory(restored),"hash continues after restart");
        System.out.println(n+" R92 delayed revision and exact ledger assertions passed");
    }
}

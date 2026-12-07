package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
public final class R93ProjectionReadbackTest {
    static int n;
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);n++;}
    interface Work{void run()throws IOException;}
    static void reject(Work w)throws IOException{try{w.run();throw new AssertionError("expected rejection");}catch(IOException expected){n++;}}
    static final String SCOPE=R86MembershipTest.SCOPE;
    static class IO extends R88ProjectionTest.Memory{
        int bumps,verified;long verifiedAt=-1;boolean clean;
        @Override public List<List<String>> read(int a,int b){
            List<List<String>> rows=super.read(a,b);
            if(writes>0&&bumps>0){version++;bumps--;}
            return rows;
        }
        @Override public void verifiedWrite(long at,boolean ack){verified++;verifiedAt=at;clean=ack;}
    }
    public static void main(String[] args)throws Exception{
        R80BulkIndex index=new R80BulkIndex(SCOPE);
        List<List<String>> rows=R88ProjectionTest.projection(index,R86MembershipTest.snapshot(100,1,4));
        IO io=new IO();io.bumps=1;
        check(R88Projection.publish(SCOPE,rows,io,1).contains("verified"),"late revision read-only retry");
        check(io.writes==1&&io.reads==2&&io.verified==1&&io.verifiedAt==3&&io.clean,"no repeated POST");
        check(!R93ProjectionReadback.canRetain(1,io.verifiedAt,1),"unaccounted revision prevents caching");
        IO unstable=new IO();unstable.bumps=2;
        reject(()->R88Projection.publish(SCOPE,rows,unstable,1));
        check(unstable.writes==1&&unstable.verified==0&&unstable.reads==2,"unstable proof remains unresolved");
        IO lost=new IO();lost.lost=true;
        check(R88Projection.publish(SCOPE,rows,lost,1).contains("verified"),"lost acknowledgement recovered");
        check(lost.writes==1&&lost.verified==1&&!lost.clean,"lost acknowledgement not cache eligible");
        IO normal=new IO();R88Projection.publish(SCOPE,rows,normal,1);
        check(normal.verifiedAt==2&&normal.clean&&R93ProjectionReadback.canRetain(1,2,1),"stable exact single write");
        check(R93ProjectionReadback.canRetain(218,220,2),"exact expansion and write");
        check(!R93ProjectionReadback.canRetain(218,218,1),"stale revision");
        check(!R93ProjectionReadback.canRetain(218,221,2),"extra revision");
        check(!R93ProjectionReadback.canRetain(218,218,0),"no publication");
        check(!R93ProjectionReadback.canRetain(-1,1,2),"unavailable version");
        normal.grid.get(3).set(2,"Manual edit");
        reject(()->R93ProjectionReadback.verify(normal,SCOPE,rows,rows.size()));
        check(normal.writes==1,"verification is read only");
        System.out.println(n+" R93 stable projection readback and cache assertions passed");
    }
}

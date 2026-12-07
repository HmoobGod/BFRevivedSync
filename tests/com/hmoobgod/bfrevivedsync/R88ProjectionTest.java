package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;
public final class R88ProjectionTest {
    static int n;
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);n++;}
    interface Work{void run()throws IOException;}
    static void reject(Work w)throws IOException{try{w.run();throw new AssertionError("expected rejection");}catch(IOException expected){n++;}}
    static final String SCOPE=R86MembershipTest.SCOPE;
    static class Memory implements R88Projection.IO {
        List<List<String>> grid;long version=1;int writes,reads;boolean lost,fail,concurrent;
        public int capacity(){return grid==null?-1:grid.size();}
        public long revision(){return version;}
        public List<List<String>> read(int a,int b){reads++;if(concurrent)version++;return grid.subList(a-1,b);}
        public void replace(int capacity,List<List<String>> rows)throws IOException{
            writes++;if(fail)throw new SocketTimeoutException();
            int size=Math.max(capacity,rows.size());grid=new ArrayList<>();
            for(List<String> r:rows)grid.add(new ArrayList<>(r));while(grid.size()<size)grid.add(new ArrayList<>(R88Projection.blank()));
            version++;if(lost)throw new SocketTimeoutException();
        }
    }
    static List<List<String>> projection(R80BulkIndex idx,ProvisionalUnitSnapshot capture)throws IOException{
        for(List<String> row:capture.rows())idx.observe(row);
        for(List<String> row:R86Membership.from(capture).rows())idx.observe(row);
        idx.audit(capture);return idx.projection();
    }
    public static void main(String[] args)throws Exception{
        R80BulkIndex index=new R80BulkIndex(SCOPE);
        List<List<String>> a=projection(index,R86MembershipTest.snapshot(100,1,4083));
        List<List<String>> b=projection(index,R86MembershipTest.snapshot(101,496,4083));
        check(a.size()==4085&&b.size()==4085,"history retained");
        check(b.get(0).get(3).equals("3588"),"current count");
        check(b.stream().filter(r->R88Projection.HISTORICAL.equals(r.get(8))).count()==495,"historical count");
        check(b.stream().anyMatch(r->r.get(0).equals("1")&&r.get(7).equals("3")&&r.get(8).equals(R88Projection.HISTORICAL)),"historical omni");
        check(R88Projection.validate(b,SCOPE).equals(b),"digest and membership");
        Memory io=new Memory();
        check(R88Projection.publish(SCOPE,a,io).contains("4083 current, 0 historical"),"initial write");
        check(io.writes==1&&io.reads==5,"bounded verification");
        check(R88Projection.publish(SCOPE,a,io).contains("unchanged")&&io.writes==1,"unchanged no write");
        io.lost=true;
        check(R88Projection.publish(SCOPE,b,io).contains("3588 current, 495 historical")&&io.writes==2,"lost ack readback");
        reject(()->R88Projection.publish(SCOPE,a,io));check(io.writes==2,"no stale rollback");
        io.grid.get(3).set(2,"Manual edit");
        reject(()->R88Projection.publish(SCOPE,b,io));check(io.writes==2,"manual edit preserved");
        io.grid.get(3).set(2,b.get(3).get(2));
        reject(()->R88Projection.validate(b,SCOPE.replace('a','b')));
        io.concurrent=true;reject(()->R88Projection.publish(SCOPE,b,io));check(io.writes==2,"concurrent edit guard");
        io.concurrent=false;io.lost=false;io.fail=true;
        List<List<String>> c=projection(index,R86MembershipTest.snapshot(102,495,4083));
        reject(()->R88Projection.publish(SCOPE,c,io));check(io.writes==3,"failed write not blindly retried");
        check(R88Projection.validate(io.grid,SCOPE).equals(b),"old projection preserved");
        System.out.println(n+" R88 projection ownership, membership and recovery assertions passed");
    }
}

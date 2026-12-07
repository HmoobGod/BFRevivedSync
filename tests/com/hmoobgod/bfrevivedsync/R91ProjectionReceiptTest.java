package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
public final class R91ProjectionReceiptTest {
    static int checks;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
    interface Work{void run()throws IOException;}
    static void rejects(Work w)throws IOException{try{w.run();throw new AssertionError("expected refusal");}catch(IOException expected){checks++;}}
    static final String SCOPE=R86MembershipTest.SCOPE,TRACKER=R88Projection.APPROVED;
    static class Journal implements R91ProjectionReceipt.Journal{
        byte[] bytes;int clears;
        public byte[] load(){return bytes;}
        public void save(byte[] value){bytes=value.clone();}
        public void clear(){bytes=null;clears++;}
    }
    public static void main(String[] args)throws Exception{
        R80BulkIndex index=new R80BulkIndex(SCOPE);
        List<List<String>> old=R88ProjectionTest.projection(index,R86MembershipTest.snapshot(100,1,4083));
        List<List<String>> next=R88ProjectionTest.projection(index,R86MembershipTest.snapshot(101,496,4083));
        R88ProjectionTest.Memory io=new R88ProjectionTest.Memory();io.replace(-1,old);
        R91ProjectionReceipt receipt=R91ProjectionReceipt.create(TRACKER,SCOPE,old.size(),next);
        Journal journal=new Journal();journal.save(receipt.encode());
        check(R91ProjectionReceipt.decode(journal.bytes).proof.equals(receipt.proof),"round trip");
        int writes=io.writes;
        rejects(()->R91ProjectionReceipt.recover(journal,TRACKER,SCOPE,io));
        rejects(()->R91ProjectionReceipt.recover(journal,"different-acceptance-workbook",SCOPE,io));
        check(journal.bytes!=null&&io.writes==writes&&journal.clears==0,"old table cannot authorize another write");
        rejects(()->R91ProjectionReceipt.recover(journal,TRACKER,SCOPE.replace('a','b'),io));
        io.replace(io.capacity(),next);
        io.concurrent=true;rejects(()->R91ProjectionReceipt.recover(journal,TRACKER,SCOPE,io));io.concurrent=false;
        check(journal.bytes!=null,"unstable revision retains receipt");
        io.grid.get(3).set(2,"Manual edit");rejects(()->R91ProjectionReceipt.recover(journal,TRACKER,SCOPE,io));io.grid.get(3).set(2,next.get(3).get(2));
        check(R91ProjectionReceipt.recover(journal,TRACKER,SCOPE,io)&&journal.bytes==null&&journal.clears==1,"late commit recovered by full exact proof");
        check(!R91ProjectionReceipt.recover(journal,TRACKER,SCOPE,io),"no pending receipt");
        journal.save(receipt.encode());journal.bytes[10]^=1;
        rejects(()->R91ProjectionReceipt.recover(journal,TRACKER,SCOPE,io));check(journal.bytes!=null,"corrupt receipt fails closed");
        check(R91ProjectionReceipt.reason(new IOException("projection payload limit")).equals("PAYLOAD_LIMIT"),"specific payload error");
        check(R91ProjectionReceipt.reason(new IOException("private content")).equals("PROJECTION_OPERATION_FAILED"),"no arbitrary exception content");
        System.out.println(checks+" R91 projection receipt and diagnostics assertions passed");
    }
}

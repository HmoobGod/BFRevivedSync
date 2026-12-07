package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;
public final class R89PerformanceTest {
    static int n;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);n++;}
    interface Work{void run()throws IOException;}
    static void reject(Work w)throws IOException{try{w.run();throw new AssertionError("expected rejection");}catch(IOException expected){n++;}}
    static final String SCOPE=R86MembershipTest.SCOPE, TRACKER="synthetic-tracker-123";
    static List<List<String>> read(List<List<String>> rows,int a,int b){
        return a>rows.size()?Collections.emptyList():rows.subList(a-1,Math.min(b,rows.size()));
    }
    static List<List<List<String>>> grouped(List<List<String>> rows,List<R89ReadBatch.Range> ranges){
        List<List<List<String>>> out=new ArrayList<>();for(R89ReadBatch.Range r:ranges)out.add(read(rows,r.first,r.last));return out;
    }
    public static void main(String[] args)throws Exception{
        ProvisionalUnitSnapshot capture=R86MembershipTest.snapshot(100,1,4083);
        List<List<String>> ledger=new ArrayList<>();ledger.add(SheetsSnapshot.HEADER);ledger.addAll(capture.rows());ledger.addAll(R86Membership.from(capture).rows());
        int grid=ledger.size()+16;
        List<List<String>> ordinary=new ArrayList<>(),batched=new ArrayList<>();
        PagedSheetRead.visit(grid,20000,(a,b)->read(ledger,a,b),ordinary::add);
        int[] calls={0,0};
        PagedSheetRead.visitGrouped(grid,20000,(a,b)->{calls[1]++;return read(ledger,a,b);},ranges->{calls[0]++;return grouped(ledger,ranges);},batched::add);
        check(ordinary.equals(batched)&&calls[1]==0,"grouped exact history parity");
        check(calls[0]==(grid+39999)/40000,"bounded groups");
        batched.clear();
        PagedSheetRead.visitGrouped(grid,20000,(a,b)->read(ledger,a,b),ranges->{throw new SocketTimeoutException();},batched::add);
        check(ordinary.equals(batched),"timeout fallback exact parity");
        batched.clear();
        PagedSheetRead.visitGrouped(grid,20000,(a,b)->read(ledger,a,b),ranges->{throw new PagedSheetRead.TooLarge();},batched::add);
        check(ordinary.equals(batched),"size fallback exact parity");
        reject(()->PagedSheetRead.visitGrouped(grid,20000,(a,b)->{throw new AssertionError("invalid response not retried");},r->Collections.emptyList(),x->{}));
        List<List<String>> gapped=new ArrayList<>(ledger);gapped.set(3,Collections.nCopies(12,""));
        reject(()->PagedSheetRead.visitGrouped(grid,100,(a,b)->read(gapped,a,b),r->grouped(gapped,r),x->{}));
        check(R89ReadBatch.ranges(1,4307,1000,5).size()==5,"projection group count");
        check(new R89ReadBatch.Range(1,20).matches("'BF Sync Observations v1'!A1:L20",SheetsSnapshot.TAB,"L"),"range identity");
        check(!new R89ReadBatch.Range(1,20).matches("'BF Sync Observations v1'!A2:L20",SheetsSnapshot.TAB,"L"),"wrong origin");
        R80BulkIndex index=new R80BulkIndex(SCOPE);for(List<String> row:ordinary)index.observe(row);index.version(1000);
        String proof=R88Projection.digest(index.projection());index.projectionProof(proof);
        byte[] bytes=index.encodeCheckpoint(TRACKER);
        R80BulkIndex restored=R80BulkIndex.decodeCheckpoint(bytes,TRACKER,SCOPE,1000);
        check(restored.lastRow()==index.lastRow()&&restored.fieldCount()==index.fieldCount(),"compact roundtrip");
        check(restored.audit(capture).equals(index.audit(capture))&&restored.projection().equals(index.projection()),"audit and projection parity");
        check(restored.delta(R86MembershipTest.snapshot(101,1,4083))==null,"unchanged parity");
        check(restored.matchesTail(Collections.singletonList(index.tail())),"exact tail");
        check(restored.canReuseProjection(proof,1000)&&!restored.canReuseProjection(proof,1001)&&!restored.canReuseProjection("other",1000),"proof exact revision and digest");
        reject(()->R80BulkIndex.decodeCheckpoint(bytes,TRACKER,SCOPE,1001));
        reject(()->R80BulkIndex.decodeCheckpoint(bytes,"other-tracker",SCOPE,1000));
        reject(()->R80BulkIndex.decodeCheckpoint(bytes,TRACKER,SCOPE.replace('a','b'),1000));
        byte[] damaged=bytes.clone();damaged[45]^=1;
        reject(()->R80BulkIndex.decodeCheckpoint(damaged,TRACKER,SCOPE,1000));
        reject(()->R80BulkIndex.decodeCheckpoint(Arrays.copyOf(bytes,bytes.length-1),TRACKER,SCOPE,1000));
        restored.committed(R86Membership.from(R86MembershipTest.snapshot(102,2,4083)).rows());
        check(!restored.canReuseProjection(proof,1000),"append invalidates proof");
        reject(()->restored.encodeCheckpoint(TRACKER));
        R80BulkIndex partial=new R80BulkIndex(SCOPE);partial.version(1);
        partial.observe(R86Membership.from(capture).rows().get(0));
        reject(()->partial.encodeCheckpoint(TRACKER));
        System.out.println(n+" R89 grouped-read and exact-revision checkpoint assertions passed");
    }
}

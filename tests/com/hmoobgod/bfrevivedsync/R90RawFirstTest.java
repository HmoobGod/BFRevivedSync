package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;
public final class R90RawFirstTest {
    static int n;
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);n++;}
    interface Work{void run()throws IOException;}
    static void reject(Work w)throws IOException{try{w.run();throw new AssertionError("expected reject");}catch(IOException expected){n++;}}
    public static void main(String[] args)throws Exception{
        Random random=new Random(90);
        List<String> samples=new ArrayList<>(Arrays.asList("", "0","1","00","01","-1"," 1","1\n","１２","١٢","9999999999999999","99999999999999999"));
        for(int i=0;i<10000;i++){StringBuilder s=new StringBuilder();for(int j=random.nextInt(40);j>0;j--)s.append("0123456789x-".charAt(random.nextInt(12)));samples.add(s.toString());}
        for(String s:samples){check(R90Fast.id(s)==s.matches("[1-9][0-9]{0,31}"),"id parity");check(R90Fast.whole(s)==s.matches("0|[1-9][0-9]{0,15}"),"whole parity");}
        byte[] bytes=new byte[256];for(int i=0;i<256;i++)bytes[i]=(byte)i;
        StringBuilder legacy=new StringBuilder();for(byte b:bytes)legacy.append(String.format(Locale.ROOT,"%02x",b&255));check(legacy.toString().equals(R90Fast.hex(bytes)),"hex parity");
        ProvisionalUnitSnapshot capture=R86MembershipTest.snapshot(100,1,4083);
        List<List<String>> ledger=new ArrayList<>();ledger.add(SheetsSnapshot.HEADER);ledger.addAll(capture.rows());ledger.addAll(R86Membership.from(capture).rows());
        List<List<String>> read=new ArrayList<>();int[] calls={0};int grid=ledger.size()+50;
        PagedSheetRead.visit(grid,5000,(a,b)->{calls[0]++;check(b-a+1<=5000,"raw range bound");return R89PerformanceTest.read(ledger,a,b);},read::add);
        check(calls[0]==(grid+4999)/5000&&read.equals(ledger.subList(1,ledger.size())),"raw scan parity");
        int[] timeout={0};reject(()->PagedSheetRead.visit(grid,5000,(a,b)->{timeout[0]++;throw new SocketTimeoutException();},r->{}));check(timeout[0]==1,"timeout circuit stops");
        R80BulkIndex index=new R80BulkIndex(R86MembershipTest.SCOPE);for(List<String> row:read)index.observe(row);
        List<List<String>> prior=index.projection();
        check(prior.size()==4085&&prior.get(0).get(3).equals("4083"),"index projection parity");
        List<List<String>> next=new ArrayList<>(prior);List<String> modified=new ArrayList<>(next.get(12));modified.set(5,"150");next.set(12,modified);
        List<R90ProjectionDelta.Span> spans=R90ProjectionDelta.spans(prior,next);
        check(spans.size()==1&&R90ProjectionDelta.cells(spans)==1,"single-cell delta");
        check(R90ProjectionDelta.spans(prior,prior).isEmpty(),"unchanged delta");
        next=new ArrayList<>(prior.subList(0,prior.size()-1));spans=R90ProjectionDelta.spans(prior,next);
        check(spans.size()==1&&spans.get(0).first==prior.size()-1,"old tail cleared");
        System.out.println(n+" R90 raw history, validation parity and projection delta assertions passed");
    }
}

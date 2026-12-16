package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;

/** Exact order, padded literals, full grid and transactional bounded fallback. */
public final class R217HistoryScanTest {
    private static int checks;
    private static void check(boolean ok){if(!ok)throw new AssertionError("R217 assertion "+checks);checks++;}
    private interface Work{void run()throws IOException;}
    private static void refuse(Work work)throws IOException{try{work.run();throw new AssertionError("expected rejection");}catch(IOException expected){checks++;}}
    private static List<String> row(int n){return Arrays.asList("fixture-"+n,"scope","UNITS","1","coverage","bulk-1","label","name",n%2==0?"\u00e9 水":"=literal","","source","field");}
    private static void serve(R217HistoryScan.Page page,int count)throws IOException{
        for(int i=page.first;i<=Math.min(page.last,count);i++)page.row(i==1?SheetsSnapshot.HEADER:row(i));
        page.position(page.first-1,0);
    }
    public static void main(String[] args)throws Exception{
        final int count=133591,grid=135000;
        R80BulkIndex.HistoryProof expected=new R80BulkIndex.HistoryProof();
        for(int i=2;i<=count;i++)expected.observe(row(i));
        List<Integer> starts=new ArrayList<>();
        R80BulkIndex.HistoryProof streamed=R217HistoryScan.scan(grid,p->{starts.add(p.first);serve(p,count);});
        check(starts.size()==14&&starts.get(13)==130001);check(streamed.rows()==count&&streamed.digestHex().equals(expected.digestHex()));
        starts.clear();
        streamed=R217HistoryScan.scan(grid,p->{starts.add(p.first);if(starts.size()==1){serve(p,count);throw new SocketTimeoutException("late timeout");}serve(p,count);});
        check(starts.size()==28&&starts.get(0)==1&&starts.get(1)==1);check(streamed.rows()==count&&streamed.digestHex().equals(expected.digestHex()));
        starts.clear();
        streamed=R217HistoryScan.scan(grid,p->{starts.add(p.first);if(starts.size()==1){serve(p,count);throw new PagedSheetRead.TooLarge();}serve(p,count);});
        check(starts.size()==28&&starts.get(1)==1);check(streamed.digestHex().equals(expected.digestHex()));
        refuse(()->R217HistoryScan.scan(10,p->{}));
        refuse(()->R217HistoryScan.scan(10,p->{p.position(0,0);}));
        refuse(()->R217HistoryScan.scan(10,p->{serve(p,10);throw new IOException("invalid identity after rows");}));
        refuse(()->R217HistoryScan.scan(10,p->{p.row(SheetsSnapshot.HEADER);p.position(1,0);}));
        refuse(()->R217HistoryScan.scan(10,p->{p.row(SheetsSnapshot.HEADER);p.position(0,1);}));
        refuse(()->R217HistoryScan.scan(10,p->{p.row(SheetsSnapshot.HEADER);p.position(0,0);p.position(0,0);}));
        refuse(()->R217HistoryScan.scan(10,p->{p.row(Collections.singletonList("wrong header"));p.position(0,0);}));
        refuse(()->R217HistoryScan.scan(2,p->{serve(p,2);p.row(row(3));}));
        refuse(()->R217HistoryScan.scan(3,p->{p.row(SheetsSnapshot.HEADER);p.row(Collections.emptyList());p.row(row(3));}));
        refuse(()->R217HistoryScan.scan(10001,p->{if(p.first==1)serve(p,9999);else serve(p,10001);}));
        refuse(()->R217HistoryScan.scan(2,p->{p.row(SheetsSnapshot.HEADER);p.row(Arrays.asList("id",null));}));
        refuse(()->R217HistoryScan.scan(2,p->{p.row(SheetsSnapshot.HEADER);p.row(Collections.nCopies(13,"x"));}));
        refuse(()->R217HistoryScan.scan(2,p->{p.row(SheetsSnapshot.HEADER);p.row(Arrays.asList("","not empty"));}));
        refuse(()->R217HistoryScan.scan(2,p->{throw new SocketTimeoutException();}));
        refuse(()->R217HistoryScan.scan(0,p->{}));
        refuse(()->R217HistoryScan.scan(PagedSheetRead.MAX_ROWS+1,p->{}));
        R80BulkIndex.HistoryProof padded=R217HistoryScan.scan(4,p->{p.row(SheetsSnapshot.HEADER);p.row(Collections.singletonList("id"));p.row(Collections.emptyList());p.position(0,0);});
        List<String> literal=new ArrayList<>(Collections.nCopies(12,""));literal.set(0,"id");R80BulkIndex.HistoryProof original=new R80BulkIndex.HistoryProof();original.observe(literal);
        check(padded.rows()==2&&padded.digestHex().equals(original.digestHex()));
        // R224: current-size private segmented proof covers the entire allocated
        // grid and all literal rows, including empty trailing pages.
        int large=229661,physical=250000;R80BulkIndex.HistoryProof largeExpected=new R80BulkIndex.HistoryProof();
        for(int i=2;i<=large;i++)largeExpected.observe(row(i));
        starts.clear();R80BulkIndex.HistoryProof largeActual=R217HistoryScan.scan(physical,p->{starts.add(p.first);serve(p,large);});
        check(starts.size()==25&&starts.get(24)==240001);check(largeActual.rows()==large&&largeActual.digestHex().equals(largeExpected.digestHex()));
        starts.clear();largeActual=R217HistoryScan.scan(physical,p->{starts.add(p.first);if(starts.size()==1){serve(p,large);throw new PagedSheetRead.TooLarge();}serve(p,large);});
        check(starts.size()==51&&starts.get(1)==1);check(largeActual.rows()==large&&largeActual.digestHex().equals(largeExpected.digestHex()));
        R80BulkIndex.HistoryProof fork=expected.fork();fork.observe(row(count+1));check(expected.rows()==count&&fork.rows()==count+1&&!expected.digestHex().equals(fork.digestHex()));
        System.out.println("R217 streamed proof: "+checks+" assertions PASS; "+count+" rows; 14 successful contiguous reads vs 27 single 5000-row reads; identical ordered digest; bounded failures discard fork and reread.");
    }
}

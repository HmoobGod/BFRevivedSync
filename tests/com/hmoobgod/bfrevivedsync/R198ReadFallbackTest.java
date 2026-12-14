package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;

/** Exercise the exact shared subdivision policy, without an Android parser. */
public final class R198ReadFallbackTest {
    private static int checks;
    private static void check(boolean ok){if(!ok)throw new AssertionError();checks++;}
    private static void reject(List<Integer> items,IOException fault,int expected)throws IOException{
        int[] calls={0};try{R89ReadBatch.compareBounded(items,g->{calls[0]++;throw fault;});throw new AssertionError("failure accepted");}
        catch(IOException e){check(e==fault);check(calls[0]==expected);}
    }
    public static void main(String[] args)throws IOException{
        List<Integer> pair=Arrays.asList(4,7),many=Arrays.asList(1,2,3,4,5);
        List<Integer> complete=new ArrayList<>();int[] calls={0};
        R89ReadBatch.compareBounded(pair,g->{calls[0]++;complete.addAll(g);});check(calls[0]==1);check(pair.equals(complete));
        for(IOException fault:Arrays.asList(new SocketTimeoutException(),new PagedSheetRead.TooLarge())){
            calls[0]=0;complete.clear();R89ReadBatch.compareBounded(pair,g->{calls[0]++;if(g.size()>1)throw fault;complete.addAll(g);});
            check(calls[0]==3);check(pair.equals(complete));reject(Collections.singletonList(4),fault,1);
        }
        calls[0]=0;complete.clear();R89ReadBatch.compareBounded(many,g->{calls[0]++;if(g.size()>1)throw new PagedSheetRead.TooLarge();complete.addAll(g);});
        check(calls[0]==9);check(many.equals(complete));
        for(IOException fault:Arrays.asList(new IOException("literal mismatch"),new IOException("wrong range"),new IOException("quota"),new IOException("cancelled")))reject(pair,fault,1);
        try{R89ReadBatch.compareBounded(Collections.emptyList(),g->{throw new AssertionError("empty read attempted");});throw new AssertionError();}catch(IOException expected){check(true);}
        calls[0]=0;try{R89ReadBatch.compareBounded(pair,g->{calls[0]++;if(g.size()>1)throw new SocketTimeoutException();throw new IOException("literal mismatch");});throw new AssertionError();}
        catch(IOException e){check(e.getMessage().equals("literal mismatch"));check(calls[0]==2);}
        long mib=1024L*1024;check(!R89ReadBatch.canGroupHistory(191*mib,0));check(R89ReadBatch.canGroupHistory(192*mib,96*mib));check(!R89ReadBatch.canGroupHistory(192*mib,96*mib+1));check(R89ReadBatch.canGroupHistory(256*mib,96*mib));check(!R89ReadBatch.canGroupHistory(256*mib,96*mib+1));
        System.out.println("R198 shared bounded read fallback: "+checks+" assertions PASS; timeout/size only, exact coverage, no mismatch retry, heap thresholds");
    }
}

package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
/** Ordered bounded ranges; no parallel traffic or unbounded whole-grid responses. */
final class R89ReadBatch {
    static final int HISTORY_GROUP=2, PROJECTION_GROUP=5, HISTORY_TIMEOUT=20000;
    // R104 approached the 192 MiB emulator heap ceiling even with a 96 MiB
    // reserve. Do not group at all on such a heap. On larger heaps retain a
    // conservative 160 MiB reserve; neither heuristic guarantees no OOM.
    static final long MIN_GROUP_HEAP=256L*1024*1024;
    static final long GROUP_HEADROOM=160L*1024*1024;
    static boolean groupWithinHeadroom(long headroom){return headroom>=GROUP_HEADROOM;}
    static long eligibleHeadroom(long max,long used){
        if(max<MIN_GROUP_HEAP||used<0||used>max)return 0L;
        return max-used;
    }
    static long heapHeadroom(){
        Runtime r=Runtime.getRuntime();
        return eligibleHeadroom(r.maxMemory(),r.totalMemory()-r.freeMemory());
    }
    static final class Range{
        final int first,last;
        Range(int first,int last){if(first<1||last<first)throw new IllegalArgumentException("range");this.first=first;this.last=last;}
        String a1(String tab,String endColumn){return "'"+tab+"'!A"+first+":"+endColumn+last;}
        int size(){return last-first+1;}
        boolean matches(String returned,String tab,String endColumn){
            return a1(tab,endColumn).equals(returned)||(tab+"!A"+first+":"+endColumn+last).equals(returned);
        }
    }
    static List<Range> ranges(int first,int end,int page,int max){
        if(first<1||end<first||page<1||max<1||max>5)throw new IllegalArgumentException("range group");
        List<Range> r=new ArrayList<>();
        for(int a=first;a<=end&&r.size()<max;a+=page)r.add(new Range(a,Math.min(end,a+page-1)));
        return r;
    }
    static void checkShape(List<Range> ranges,List<List<List<String>>> pages,boolean padded)throws IOException{
        if(pages==null||pages.size()!=ranges.size())throw new IOException("Invalid grouped range response");
        for(int i=0;i<ranges.size();i++){
            List<List<String>> rows=pages.get(i);int n=ranges.get(i).size();
            if(rows==null||rows.size()>n||(padded&&rows.size()!=n))throw new IOException("Invalid grouped range response");
        }
    }
}

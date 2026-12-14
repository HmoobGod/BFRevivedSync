package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
/** Ordered bounded ranges; no parallel traffic or unbounded whole-grid responses. */
final class R89ReadBatch {
    static final int HISTORY_GROUP=2, PROJECTION_GROUP=5, HISTORY_TIMEOUT=20000;
    static final int HISTORY_GROUP_BYTES = 8 * 1024 * 1024;
    // Private segmented experiment only. A successful pair at <= 5 MiB
    // predicts <= 7.5 MiB for three similar ranges; the hard cap stays 8 MiB.
    static final int WIDE_HISTORY_GROUP=3, WIDE_PAIR_BYTES=5*1024*1024;
    // Gzip reduces network bytes, not the decoded JSON byte ceiling. Ask Google
    // for compact formatting on Sheets GETs without changing fields or proofs.
    static String compactSheetGet(String method,String spreadsheet,String url){
        if(!"GET".equals(method)||!(url.equals(spreadsheet)||url.startsWith(spreadsheet+"?")
                ||url.startsWith(spreadsheet+"/")))return url;
        return url+(url.indexOf('?')<0?"?":"&")+"prettyPrint=false";
    }
    /** First-fit read-only packing: preserve every range exactly once, without
     * changing write batches or admitting an over-budget range. */
    static <T> List<List<T>> packReadGroups(List<T> ranges, java.util.function.ToIntFunction<T> cells,
            int maxRanges, int maxCells) {
        if(maxRanges<1||maxCells<1)throw new IllegalArgumentException("read group budget");
        List<List<T>> groups=new ArrayList<>();
        List<Integer> used=new ArrayList<>();
        for(T range:ranges){
            int size=cells.applyAsInt(range);
            if(size<1||size>maxCells)throw new IllegalArgumentException("read range budget");
            int group=0;
            while(group<groups.size()&&(groups.get(group).size()>=maxRanges||size>maxCells-used.get(group)))group++;
            if(group==groups.size()){groups.add(new ArrayList<>());used.add(0);}
            groups.get(group).add(range);used.set(group,used.get(group)+size);
        }
        return groups;
    }
    /** Only bounded transport failures may subdivide an exact read proof.
     * A mismatch, cancellation, quota refusal or malformed response propagates. */
    interface Comparison<T>{void compare(List<T> ranges)throws IOException;}
    static <T> void compareBounded(List<T> ranges,Comparison<T> comparison)throws IOException{
        if(ranges.isEmpty())throw new IOException("empty read group");
        try{comparison.compare(ranges);}
        catch(java.net.SocketTimeoutException|PagedSheetRead.TooLarge bounded){
            if(ranges.size()==1)throw bounded;
            int middle=ranges.size()/2;
            compareBounded(ranges.subList(0,middle),comparison);
            compareBounded(ranges.subList(middle,ranges.size()),comparison);
        }
    }
    static final long MIN_GROUP_HEAP = 192L * 1024 * 1024;
    static boolean canGroupHistory(long max, long used){
        if (max < MIN_GROUP_HEAP || used < 0 || used > max) return false;
        // The streamed ledger response has its own byte ceiling. Keep the
        // existing reserve on larger heaps and sample again before each group.
        long reserve = (max < 256L * 1024 * 1024 ? 96L : 160L) * 1024 * 1024;
        return max - used >= reserve;
    }
    static boolean canGroupHistory(){
        Runtime runtime = Runtime.getRuntime();
        return canGroupHistory(runtime.maxMemory(), runtime.totalMemory() - runtime.freeMemory());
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

package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;

/** Request planner regression with independent literal history and bounded faults. */
public final class R208WideLedgerTest {
    static final int GRID=165000,PAGE=5000;
    static int checks;
    static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);checks++;}
    static class Model {
        final List<List<String>> rows;
        final PagedSheetRead.AdaptiveWindow window=new PagedSheetRead.AdaptiveWindow(PAGE);
        final List<Integer> widths=new ArrayList<>();
        int calls,failures; long bytesPerRow=350; IOException fault;
        Model(List<List<String>> rows,boolean wide){this.rows=rows;if(wide)window.enableWideGroups();}
        List<List<String>> page(int a,int b){return a>rows.size()?Collections.emptyList():rows.subList(a-1,Math.min(b,rows.size()));}
        List<List<List<String>>> group(List<R89ReadBatch.Range> ranges)throws IOException{
            calls++;widths.add(ranges.size());
            if(ranges.size()==3&&fault!=null){failures++;throw fault;}
            List<List<List<String>>> pages=new ArrayList<>();long bytes=100;
            for(R89ReadBatch.Range r:ranges){List<List<String>> p=page(r.first,r.last);pages.add(p);bytes+=bytesPerRow*p.size();}
            if(bytes>R89ReadBatch.HISTORY_GROUP_BYTES){failures++;throw new PagedSheetRead.TooLarge();}
            window.observeGroup(ranges,pages,bytes);return pages;
        }
        R80BulkIndex.HistoryProof scan(boolean headroom)throws IOException{
            R80BulkIndex.HistoryProof proof=new R80BulkIndex.HistoryProof();
            PagedSheetRead.visitAdaptiveGrouped(GRID,PAGE,(a,b)->{calls++;widths.add(1);return page(a,b);},this::group,()->headroom,window,proof::observe);
            return proof;
        }
    }
    public static void main(String[] args)throws Exception{
        List<List<String>> tail=R151PackedLedgerFixture.tail(),rows=R151PackedLedgerFixture.prior(tail.size());rows.addAll(tail);
        R80BulkIndex expected=R151PackedLedgerFixture.index(rows,true);
        Model pair=new Model(rows,false),wide=new Model(rows,true);
        check(pair.scan(true).matches(expected)&&pair.calls==17,"legacy pair proof and requests");
        check(wide.scan(true).matches(expected)&&wide.calls==12&&wide.widths.contains(3),"wide proof and reduced requests");
        int first=wide.calls;check(wide.scan(true).matches(expected)&&wide.calls-first==11,"learned width retained across scans");
        int old=wide.calls;check(wide.scan(false).matches(expected)&&wide.calls-old==33,"low headroom exact single path");
        for(IOException failure:Arrays.asList(new SocketTimeoutException("fixture timeout"),new PagedSheetRead.TooLarge())){
            Model fallback=new Model(rows,true);fallback.fault=failure;
            check(fallback.scan(true).matches(expected)&&fallback.failures==1&&fallback.calls==18,"wide failure retries same rows as pair");
            check(fallback.window.group()==2&&fallback.window.page()==PAGE&&fallback.window.reductions()==1,"pair width retained after wide refusal");
            old=fallback.calls;check(fallback.scan(true).matches(expected)&&fallback.calls-old==17&&fallback.failures==1,"no repeat failed wide attempt");
        }
        Model dense=new Model(rows,true);dense.bytesPerRow=650;
        check(dense.scan(true).matches(expected)&&dense.calls==17&&!dense.widths.contains(3),"dense pair not expanded");
        Model tooDense=new Model(rows,true);tooDense.bytesPerRow=1000;
        check(tooDense.scan(true).matches(expected)&&tooDense.window.page()==3750&&tooDense.failures==1,"dense existing subdivision retained");
        Model mismatch=new Model(rows,true);mismatch.fault=new IOException("literal mismatch");
        try{mismatch.scan(true);throw new AssertionError("mismatch accepted");}catch(IOException e){check(e==mismatch.fault&&mismatch.calls==2,"non-bounded failure no retry");}
        PagedSheetRead.AdaptiveWindow w=new PagedSheetRead.AdaptiveWindow(PAGE);w.enableWideGroups();
        List<R89ReadBatch.Range> ranges=R89ReadBatch.ranges(1,GRID,PAGE,2);
        w.observeGroup(ranges,Arrays.asList(rows.subList(0,PAGE),Collections.emptyList()),100);
        check(w.group()==2,"trimmed page cannot teach wide plan");
        w.observeGroup(ranges,Arrays.asList(rows.subList(0,PAGE),rows.subList(PAGE,2*PAGE)),R89ReadBatch.WIDE_PAIR_BYTES+1L);
        check(w.group()==2,"threshold exact");
        w.observeGroup(ranges,Arrays.asList(rows.subList(0,PAGE),rows.subList(PAGE,2*PAGE)),R89ReadBatch.WIDE_PAIR_BYTES);
        check(w.group()==3,"successful full measured pair admits wide");
        System.out.println("R208 adaptive wide ledger: "+checks+" assertions PASS; rows="+expected.lastRow()+" pair=17 first_wide=12 learned_wide=11; bounded failure=18; low_heap=33; exact history="+expected.historyDigestHex());
    }
}

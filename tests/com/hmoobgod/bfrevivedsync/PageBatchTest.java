package com.hmoobgod.bfrevivedsync;

import java.util.*;
import com.hmoobgod.bfrevivedsync.SnapshotMerge.*;

public final class PageBatchTest {
    static int count;
    static SnapshotMerge.Record row(String id) { return new SnapshotMerge.Record(id, Collections.singletonMap("species", "same")); }
    static PageBatch batch(int pages, int total, boolean verified) { return new PageBatch("acct", Category.UNITS, "epoch", 1, pages, total, verified); }
    static void add(PageBatch b, int p, SnapshotMerge.Record... rows) { b.add("acct", Category.UNITS, "epoch", p, Arrays.asList(rows)); }
    static void check(boolean value, String name) { if (!value) throw new AssertionError(name); count++; System.out.println("PASS " + name); }
    static void reject(Runnable r, String name) { try { r.run(); } catch (IllegalArgumentException e) { check(true,name); return; } throw new AssertionError(name); }
    static boolean complete(PageBatch b) { return b.snapshot().coverage == Coverage.AUTHORITATIVE_COMPLETE; }
    public static void main(String[] args) {
        PageBatch b = batch(2,2,true); add(b,2,row("b"));
        check(!complete(b),"missing page remains partial");
        reject(() -> add(b,2,row("c")),"repeat page rejected");
        reject(() -> add(b,1,row("a"),row("b")),"overlap rejected atomically");
        check(b.snapshot().records.size()==1,"no partial page mutation");
        reject(() -> b.add("other",Category.UNITS,"epoch",1,Collections.singletonList(row("a"))),"account mismatch");
        reject(() -> b.add("acct",Category.ITEMS,"epoch",1,Collections.singletonList(row("a"))),"category mismatch");
        reject(() -> b.add("acct",Category.UNITS,"other",1,Collections.singletonList(row("a"))),"epoch mismatch");
        reject(() -> add(b,3,row("a")),"out of range page");
        add(b,1,row("a")); check(complete(b),"out of order full coverage and distinct copies");
        PageBatch unknown=batch(-1,-1,true); add(unknown,1,row("a")); check(!complete(unknown),"unknown count remains partial");
        PageBatch unverified=batch(1,1,false); add(unverified,1,row("a")); check(!complete(unverified),"unverified identity remains partial");
        PageBatch under=batch(1,2,true); add(under,1,row("a")); check(!complete(under),"count deficit remains partial");
        PageBatch excess=batch(1,1,true); reject(() -> add(excess,1,row("a"),row("b")),"count surplus rejected");
        PageBatch zero=batch(1,0,true); add(zero,1); check(complete(zero),"explicit verified empty inventory");
        PageBatch large=batch(15,1500,true); for(int p=1;p<=15;p++){ List<SnapshotMerge.Record> r=new ArrayList<>(); for(int i=0;i<100;i++)r.add(row(p+":"+i)); large.add("acct",Category.UNITS,"epoch",p,r); }
        check(complete(large)&&large.snapshot().records.size()==1500,"1500 copies in 15 pages");
        System.out.println(count+"/15 PASS");
    }
}

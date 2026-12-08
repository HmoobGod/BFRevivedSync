package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;
public final class R94ReconcileTest {
    static int n;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);n++;}
    static List<String> row(String value){List<String> r=new ArrayList<>(Collections.nCopies(12,""));r.set(0,value);return r;}
    public static void main(String[] args)throws Exception{
        List<String> expected=row("last");int[] calls={0};
        check(R94Reconcile.tail(121363,125000,expected,(a,b)->{
            check(b-a+1<=1000,"bounded request");calls[0]++;
            return a==121363?Collections.singletonList(expected):Collections.emptyList();
        }),"large ledger exact tail");
        check(calls[0]==4,"all remaining grid covered");
        check(!R94Reconcile.tail(121363,125000,expected,(a,b)->a==121363?Collections.singletonList(expected):Collections.singletonList(row("unexpected"))),"later append rejected");
        check(!R94Reconcile.tail(121363,121363,expected,(a,b)->Collections.singletonList(row("wrong"))),"tail mismatch");
        check(R94Reconcile.tail(1,1000,expected,(a,b)->Collections.singletonList(expected)),"header only");
        R94Reconcile.Result fast=R94Reconcile.prove(220,1,()->221,()->true,()->{throw new AssertionError("unnecessary full scan");});
        check(fast.publication&&fast.cache&&fast.revision==221,"normal fast path");
        R94Reconcile.Result recovered=R94Reconcile.prove(220,1,()->221,()->{throw new SocketTimeoutException();},()->true);
        check(recovered.publication&&!recovered.cache&&recovered.revision==221,"timeout does not block verified projection");
        R94Reconcile.Result extra=R94Reconcile.prove(219,1,()->221,()->true,()->true);
        check(extra.publication&&!extra.cache,"extra revision only with exact ledger");
        check(!R94Reconcile.prove(220,1,()->221,()->false,()->false).publication,"ledger mismatch blocks");
        check(!R94Reconcile.prove(220,1,()->220,()->true,()->true).publication,"unsettled revision blocks");
        long[] versions={221,221,222};int[] i={0};
        check(!R94Reconcile.prove(220,1,()->versions[i[0]++],()->false,()->true).publication,"concurrent change blocks");
        R94Reconcile.Result coalesced=R94Reconcile.proveObserved(10,()->12,()->true);
        check(coalesced.publication&&coalesced.revision==12,"75 confirmed appends need no 75-version increment");
        check(R94Reconcile.proveObserved(14,()->14,()->true).publication,"unchanged Drive version with exact source");
        long[] delayed={14,15,15};int[] j={0},proofs={0};
        check(R94Reconcile.proveObserved(14,()->delayed[j[0]++],()->{proofs[0]++;return true;}).publication
            &&proofs[0]==2,"delayed revision restarts the exact read-only proof");
        check(!R94Reconcile.proveObserved(15,()->15,()->false).publication,"same-version edit fails exact source");
        check(!R94Reconcile.proveObserved(15,()->14,()->true).publication,"revision regression fails closed");
        List<String> account=row("counter");account.set(2,"ACCOUNT");
        List<String> unit=row("unit");unit.set(2,"UNITS");
        check(R94Reconcile.accountOnly(Arrays.asList(account,account)),"counter-only repair eligible");
        check(!R94Reconcile.accountOnly(Arrays.asList(account,unit)),"unit changes do not prepublish stale roster");
        check(!R94Reconcile.accountOnly(Collections.emptyList()),"empty delta uses normal path");
        System.out.println(n+" R94 bounded tail and publication reconciliation assertions passed");
    }
}

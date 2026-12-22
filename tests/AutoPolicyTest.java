package com.hmoobgod.bfrevivedsync;
public class AutoPolicyTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        AutoPolicy p=new AutoPolicy();
        p.defer(100);
        check(!p.due(300099,false));
        check(!p.due(300100,true));
        check(p.due(300101,false));
        check(!p.due(300101,false));
        check(p.due(9999999,false));
        check(p.remaining(9999999)==300000);
        check(AutoPolicy.verified("Tracker verified unchanged • Verified unchanged"));
        check(!AutoPolicy.verified("Tracker pending • Verified latest-account.json"));
        check(!AutoPolicy.verified("Absent copies 1 • latest preserved"));
        check(AutoPolicy.requiresAction("Transfer interrupted. Check Drive before retrying."));
        check(AutoPolicy.requiresAction("Drive sign-in required."));
        check(!AutoPolicy.summary("Tracker verified • 4000 records • 80 historical copies").contains("historical"));
        System.out.println("Auto sync cadence and publication status passed");
    }
}

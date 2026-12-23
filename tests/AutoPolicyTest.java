package com.hmoobgod.bfrevivedsync;
public class AutoPolicyTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        check(AutoPolicy.summary("Verified unchanged • Squad details incomplete").equals("Saved • Squad details incomplete"));
        AutoPolicy p=new AutoPolicy();
        p.restore(200,1200000,1100000);
        check(p.remaining(200)==200000);
        check(!p.ready(200199,false,true));
        check(!p.ready(200200,false,false));
        check(!p.ready(200200,true,true));
        check(p.ready(200201,false,true));
        p.restore(0,2000000,1);
        check(p.due(0,false)&&!p.due(0,false));
        p.restore(100,1000,5000);
        check(p.ready(100,false,true));
        p.restore(500,400000,0);
        check(p.ready(500,false,true));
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

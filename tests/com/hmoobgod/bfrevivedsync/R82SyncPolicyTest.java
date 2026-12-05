package com.hmoobgod.bfrevivedsync;
public final class R82SyncPolicyTest {
    static int checks;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
    public static void main(String[] args){
        String scope="bulk-"+new String(new char[64]).replace('\0','a'),other=scope.replace('a','b');
        String tracker="approved-tracker-123";
        String saved=R82SyncPolicy.consent(tracker,scope);
        check(R82SyncPolicy.permits(saved,tracker,scope),"explicit same account");
        check(!R82SyncPolicy.permits(saved,tracker,other),"other account");
        check(!R82SyncPolicy.permits(saved,"different-tracker-123",scope),"other tracker");
        check(!R82SyncPolicy.permits(saved,tracker,"UNVERIFIED"),"unverified identity");
        check(!R82SyncPolicy.permits("",tracker,scope),"default review");
        check(!R82SyncPolicy.permits(saved,null,scope),"missing target");
        check("no retained index".equals(R82SyncPolicy.lookup(false,true,true,10,10)),"no cache");
        check("revision changed".equals(R82SyncPolicy.lookup(true,true,true,10,11)),"changed revision");
        check("different account scope".equals(R82SyncPolicy.lookup(true,true,false,10,10)),"scope");
        check("different tracker".equals(R82SyncPolicy.lookup(true,false,true,10,10)),"tracker");
        check("candidate".equals(R82SyncPolicy.lookup(true,true,true,10,10)),"same revision");
        check("unaccounted revision advance".equals(R82SyncPolicy.admission(10,12,1)),"strict revision admission");
        check("candidate".equals(R82SyncPolicy.admission(10,11,1)),"exact increment");
        check("revision unavailable".equals(R82SyncPolicy.admission(10,-1,1)),"missing revision");
        check((86763+R80BulkIndex.PAGE-1)/R80BulkIndex.PAGE==5,"five cold pages");
        System.out.println(checks+" R82 sync policy assertions passed");
    }
}

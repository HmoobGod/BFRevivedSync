package com.hmoobgod.bfrevivedsync;
/** The opt-in is restricted to the exact previously reviewed account and tracker.
 * It authorizes only explicit Sync All taps, never background work. */
final class R82SyncPolicy {
    static String consent(String tracker,String scope){
        if(tracker==null||!tracker.matches("[A-Za-z0-9_-]{15,200}")||scope==null||!R74BulkDelta.validScope(scope))return "";
        return tracker+":"+scope+":materialized-v1";
    }
    static boolean permits(String saved,String tracker,String scope){
        String current=consent(tracker,scope);return !current.isEmpty()&&current.equals(saved);
    }
    static String lookup(boolean present,boolean tracker,boolean scope,long cached,long current){
        if(!present)return "no retained index";
        if(!tracker)return "different tracker";
        if(!scope)return "different account scope";
        if(current<=0||cached<=0)return "revision unavailable";
        if(cached!=current)return "revision changed";
        return "candidate";
    }
    static String admission(long before,long after,int writes){
        if(before<=0||after<=0)return "revision unavailable";
        if(!R80BulkIndex.accountsFor(before,after,writes))return "unaccounted revision advance";
        return "candidate";
    }
}

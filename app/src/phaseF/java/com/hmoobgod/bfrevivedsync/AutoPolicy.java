package com.hmoobgod.bfrevivedsync;

/** Monotonic cadence. Never queue missed ticks or interrupt an active upload. */
final class AutoPolicy {
    static final long PERIOD=300_000L;
    private long next;
    void restore(long elapsed,long wall,long verified){
        long age=verified>0&&wall>=verified?wall-verified:PERIOD;
        next=elapsed+Math.max(0,PERIOD-age);
    }
    boolean ready(long now,boolean occupied,boolean online){
        return online&&!occupied&&now>=next;
    }
    void defer(long now){next=now+PERIOD;}
    long remaining(long now){return Math.max(0,next-now);}
    boolean due(long now,boolean occupied){
        if(occupied||now<next)return false;
        defer(now);
        return true;
    }
    static boolean verified(String result){
        return (result.startsWith("Tracker verified")||result.startsWith("Verified latest-account.json")
                ||result.startsWith("Verified unchanged"))&&!result.contains("Guide pending");
    }
    static boolean requiresAction(String result){
        String s=result.toLowerCase(java.util.Locale.ROOT);
        return s.contains("snapshot only")||s.contains("latest skipped")||s.contains("receipt failed")||s.contains("before retrying")||s.contains("sign in")||s.contains("sign-in")
            ||s.contains("reconnect")||s.contains("changed outside")||s.contains("unverified")
            ||s.contains("http 401")||s.contains("http 403")||s.contains("not visible");
    }
    static String summary(String result){
        if(verified(result)&&result.contains("Squad details incomplete"))return "Saved • Squad details incomplete";
        if(verified(result)&&result.contains("Squad review"))return "Saved • Check SP and gear";
        if(verified(result))return "Synced";
        if(requiresAction(result))return "Check sync • Tap for details";
        if(result.contains("latest preserved")||result.contains("Latest preserved"))
            return "Checking inventory • Last verified data kept";
        if(result.startsWith("Tracker pending"))return "Tracker update pending";
        return result;
    }
}

package com.hmoobgod.bfrevivedsync;
/** One automatic unit sweep per explicitly enabled foreground browse session.
 * No account identity or navigation authority; the Activity must validate its route,
 * generation and actual rendered manifest before using the existing scanner. */
final class UnitBrowseSession {
    private boolean enabled, claimed, pending;
    void enable(){enabled=true;claimed=false;pending=false;}
    void disable(){enabled=false;claimed=false;pending=false;}
    boolean available(){return enabled&&!claimed;}
    boolean claim(){if(!available())return false;claimed=true;pending=true;return true;}
    boolean pending(){return enabled&&pending;}
    boolean cancelPending(){boolean was=pending;pending=false;return was;}
    boolean beginSweep(){if(!pending())return false;pending=false;return true;}
    /** Shared admission for the existing explicit Sync All and passive browse probe. */
    static boolean manifest(int count,int linked,int distinct,int unlabeled){
        return count>0&&count<=2500&&linked==count&&distinct==count&&unlabeled==0;
    }
}

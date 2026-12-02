package com.hmoobgod.bfrevivedsync;

import java.util.Map;
/** UI summary only. Never changes archive, remote outcome or retry semantics. */
final class R53SyncFeedback {
    final boolean success;
    final String status;
    private R53SyncFeedback(boolean success,String status){this.success=success;this.status=status;}
    static R53SyncFeedback captured(Map<String,String> outcomes){
        int written=0,existing=0,failed=0;
        String units=outcomes.get("UNITS");
        boolean unitConfirmed="WRITTEN".equals(units)||"ALREADY_PRESENT".equals(units);
        boolean unitSkipped="NOT_CAPTURED".equals(units);
        if(!unitConfirmed&&!unitSkipped)failed++;
        for(Map.Entry<String,String> e:outcomes.entrySet()){
            if("UNITS".equals(e.getKey()))continue;
            if("WRITTEN".equals(e.getValue()))written++;
            else if("ALREADY_PRESENT".equals(e.getValue()))existing++;
            else failed++;
        }
        boolean success=failed==0&&(unitConfirmed||written+existing>0);
        String title=success?"Sync complete":failed==0?"No confirmed drafts":"Sync needs attention";
        return new R53SyncFeedback(success,title+": "+written+" new drafts, "+existing+" already present; Units "+(unitConfirmed?"confirmed":unitSkipped?"not scanned":"unconfirmed")+(failed==0?".":"; "+failed+" unconfirmed outcomes.")+" See Saved categories > Last upload result.");
    }
}

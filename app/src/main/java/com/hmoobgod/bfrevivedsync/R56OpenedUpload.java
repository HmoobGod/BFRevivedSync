package com.hmoobgod.bfrevivedsync;
import java.util.Collection;
/** Choose the exact durable matching evidence, not a freshly generated snapshot or a different view. */
final class R56OpenedUpload {
    static ProvisionalCategorySnapshot select(ProvisionalCategorySnapshot candidate, Collection<ProvisionalCategorySnapshot> saved) {
        if(candidate==null||saved==null)return null;
        ProvisionalCategorySnapshot latest=null;
        boolean tied=false;
        for(ProvisionalCategorySnapshot s:saved){
            if(s==null||!candidate.sameEvidence(s)||s.observedAt()>candidate.observedAt())continue;
            if(latest==null||s.observedAt()>latest.observedAt()){latest=s;tied=false;}
            else if(s.observedAt()==latest.observedAt()&&!s.draftKey().equals(latest.draftKey()))tied=true;
        }
        return tied?null:latest;
    }
}

package com.hmoobgod.bfrevivedsync;
import java.io.IOException;

/** Bounded reconciliation of a verified append with asynchronously visible Drive versions.
 * A late matching version is not sufficient: require exact literal ledger equality,
 * a verified tail, and a stable final revision. Never repeats a POST. */
final class R92Revision {
    interface Version {long read()throws IOException;}
    interface Check {boolean read()throws IOException;}
    static final class Result {
        final boolean accepted;final long observed;final String reason;
        Result(boolean ok,long at,String reason){accepted=ok;observed=at;this.reason=reason;}
    }
    static Result reconcile(long before,int writes,Version versions,Check tail,Check history)throws IOException{
        if(before<=0||writes<0||before>Long.MAX_VALUE-writes)return new Result(false,-1,"revision unavailable");
        long target=before+writes,observed=versions.read(),previous=before;
        boolean late=observed<target;
        for(int i=0;i<4;i++){
            if(observed<=0)return new Result(false,observed,"revision unavailable");
            if(observed<previous||observed>target)return new Result(false,observed,"unaccounted revision advance");
            if(observed==target)break;
            previous=observed;
            if(i==3)return new Result(false,observed,"revision not settled");
            observed=versions.read();
        }
        if(late&&!history.read())return new Result(false,observed,"late revision ledger mismatch");
        if(!tail.read())return new Result(false,observed,"tail mismatch");
        long finalVersion=versions.read();
        if(finalVersion!=target)return new Result(false,finalVersion,"revision changed during reconciliation");
        return new Result(true,target,late?"retained exact ledger after delayed revision":writes==0?"retained verified scan":"retained verified append");
    }
}

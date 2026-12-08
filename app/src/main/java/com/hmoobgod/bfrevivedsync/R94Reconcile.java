package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.List;

/** Bounded literal tail reads. Optional cache admission is distinct from a
 * stable exact ledger proof; neither permits an unverified write retry. */
final class R94Reconcile {
    static final int PAGE=1000;
    static boolean accountOnly(List<List<String>> rows){
        if(rows==null||rows.isEmpty())return false;
        int first=0;
        List<String> marker=rows.get(0);
        if(marker!=null&&marker.size()==12&&"PROVISIONAL_SNAPSHOT".equals(marker.get(11))){
            if(!"UNITS".equals(marker.get(2))||!"bulk_count_evidence".equals(marker.get(7))||
                !R73BulkData.SOURCE.equals(marker.get(10)))return false;
            first=1;
        }
        if(first==rows.size())return false;
        for(int i=first;i<rows.size();i++){
            List<String> row=rows.get(i);
            if(row==null||row.size()!=12||!"ACCOUNT".equals(row.get(2)))return false;
        }
        return true;
    }
    static boolean tail(int last,int capacity,List<String> expected,PagedSheetRead.Reader raw)throws IOException{
        if(last<1||capacity<last||capacity>PagedSheetRead.MAX_ROWS||expected==null||expected.size()!=12)
            throw new IOException("Invalid managed grid row count");
        // Include the complete trailing grid, not merely the next blank row.
        // This preserves detection of a later append or a nonempty gap.
        for(int a=last;a<=capacity;){
            int b=Math.min(capacity,a+PAGE-1);
            List<List<String>> rows=raw.read(a,b);
            if(rows==null||rows.size()>b-a+1)throw new IOException("Invalid range response");
            if(a==last&&(rows.isEmpty()||!expected.equals(rows.get(0))))return false;
            for(int i=a==last?1:0;i<rows.size();i++){
                List<String> row=rows.get(i);
                if(row==null||row.size()!=12)throw new IOException("Invalid raw grid shape");
                for(String cell:row)if(!"".equals(cell))return false;
            }
            a=b+1;
        }
        return true;
    }
    static final class Result {
        final boolean publication,cache;final long revision;final String reason;
        Result(boolean publication,boolean cache,long revision,String reason){
            this.publication=publication;this.cache=cache;this.revision=revision;this.reason=reason;
        }
    }
    static Result prove(long before,int writes,R92Revision.Version versions,R92Revision.Check tail,R92Revision.Check history)throws IOException{
        if(before<=0||writes<0||before>Long.MAX_VALUE-writes)return new Result(false,false,-1,"revision unavailable");
        try{
            R92Revision.Result fast=R92Revision.reconcile(before,writes,versions,tail,history);
            if(fast.accepted)return new Result(true,true,fast.observed,fast.reason);
        }catch(SheetsRateLimit limited){throw limited;}
        catch(IOException optional){/* exact ledger proof below, never retry POST */}
        long candidate=versions.read();
        if(candidate<before+writes||candidate<=0)return new Result(false,false,candidate,"revision not settled");
        if(!history.read())return new Result(false,false,candidate,"literal ledger mismatch");
        if(versions.read()!=candidate)return new Result(false,false,candidate,"revision changed during ledger proof");
        // An exact stable history can authorize the roster even if write
        // accounting or cache-tail checks failed. Do not retain that cache.
        return new Result(true,false,candidate,"publication-only exact ledger proof; cache discarded");
    }

    /** Eligibility only: a newer observed version does not establish freshness.
     * The caller must verify the saved receipt and every managed literal cell. */
    static boolean canVerifySavedReceipt(long saved,long observed){
        return saved>0&&observed>=saved;
    }

    interface IndexScan {R80BulkIndex read()throws IOException;}
    /** Discard the entire partial observation when Drive advances during a scan.
     * Each retry builds a new literal index. No POST, quota retry, or reuse of
     * an unfenced index is permitted. Normal timestamp/ID guards still apply. */
    static R80BulkIndex readObservedIndex(long before,R92Revision.Version versions,IndexScan scan)throws IOException{
        if(before<=0)throw new IOException("Ledger revision unavailable before scan");
        for(int attempt=0;attempt<3;attempt++){
            R80BulkIndex candidate=scan.read();
            long after=versions.read();
            if(after<before)throw new IOException("Ledger revision unavailable or regressed during scan");
            if(after==before){candidate.version(after);return candidate;}
            before=after;
        }
        throw new IOException("Tracker revision did not settle during history scan");
    }

    static Result proveObserved(long before,R92Revision.Version versions,R92Revision.Check history)throws IOException{
        long candidate=versions.read();
        for(int attempt=0;attempt<2;attempt++){
            if(before<=0||candidate<before)return new Result(false,false,candidate,"ledger revision unavailable or regressed");
            if(!history.read())return new Result(false,false,candidate,"literal ledger mismatch");
            long after=versions.read();
            if(after==candidate)return new Result(true,true,after,"stable exact ledger readback");
            if(after<candidate)return new Result(false,false,after,"ledger revision regressed during verification");
            candidate=after;
        }
        return new Result(false,false,candidate,"revision changed during ledger proof");
    }
}

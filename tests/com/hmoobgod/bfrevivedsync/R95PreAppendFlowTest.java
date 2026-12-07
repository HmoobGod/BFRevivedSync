package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
/** Exercises real indexed publication with a synthetic backend, not Google HTTPS. */
public final class R95PreAppendFlowTest {
    static int checks;
    static final String SCOPE=R86MembershipTest.SCOPE;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
    static ProvisionalUnitSnapshot snapshot(long at,int count,String energy,String level)throws IOException{
        List<R73BulkData.Record> records=new ArrayList<>();
        for(int i=1;i<=count;i++){
            Map<String,String> fields=new TreeMap<>();fields.put("unit_id","123");fields.put("name","Synthetic");fields.put("level",level);
            records.add(new R73BulkData.Record("UNITS",Integer.toString(i),fields));
        }
        records.add(new R73BulkData.Record("ACCOUNT","current",Collections.singletonMap("energy_now",energy)));
        return ProvisionalUnitSnapshot.createBulk(at,count,SCOPE,records);
    }
    static class Backend extends R86MembershipTest.Fake {
        final List<String> events=new ArrayList<>();
        boolean failRecovery,failRepair,rateLimitRepair;
        @Override public void recoverPendingProjection(R80BulkIndex index)throws IOException{
            events.add("receipt");if(failRecovery)throw new IOException("projection receipt pending");
        }
        @Override public R80BulkIndex repairBeforeAccountAppend(R80BulkIndex index)throws IOException{
            events.add("repair");if(rateLimitRepair)throw quota.record("60");
            if(failRepair)throw new IOException("repair unconfirmed");
            return readBulkIndex(index.scope);
        }
        @Override public void appendIndexed(R80BulkIndex index,List<List<String>> rows)throws IOException{
            events.add("append");super.appendIndexed(index,rows);
        }
        @Override public String publishProjection(R80BulkIndex index){events.add("projection");return "verified";}
    }
    static void reject(Backend b,ProvisionalUnitSnapshot s)throws IOException{
        try{new SheetsWriter(b).publishBulk(s);throw new AssertionError("expected refusal");}catch(IOException expected){checks++;}
    }
    public static void main(String[] args)throws Exception{
        Backend b=new Backend();SheetsWriter w=new SheetsWriter(b);
        final int count=3886;
        w.publishBulk(snapshot(100,count,"69","150"));int posts=b.posts;
        b.events.clear();
        ProvisionalUnitSnapshot s=snapshot(101,count,"95","150");
        R80BulkIndex index=b.readBulkIndex(SCOPE);ProvisionalUnitSnapshot delta=index.delta(s);
        check(delta.rows().size()==3,"real energy-only delta has marker plus two account rows");
        check(R94Reconcile.accountOnly(delta.rows()),"real account delta recognized, including snapshot envelope");
        check(!R94Reconcile.accountOnly(delta.rows().subList(0,1)),"snapshot marker alone not account-only");
        List<List<String>> bad=new ArrayList<>(delta.rows());List<String> marker=new ArrayList<>(bad.get(0));marker.set(7,"wrong");bad.set(0,marker);
        check(!R94Reconcile.accountOnly(bad),"invalid snapshot envelope rejected");
        int[] history={0},tail={0},versions={0};long[] samples={220,220,221,221,221};
        R94Reconcile.Result delayed=R94Reconcile.prove(220,1,()->samples[Math.min(versions[0]++,samples.length-1)],
            ()->{tail[0]++;throw new java.net.SocketTimeoutException();},()->{history[0]++;return true;});
        check(delayed.publication&&!delayed.cache&&delayed.revision==221&&tail[0]==1&&history[0]==2,"late revision then tail timeout independently proves history");
        history[0]=0;check(!R94Reconcile.prove(221,1,()->221,()->true,()->{history[0]++;return true;}).publication&&history[0]==0,"persistent revision cannot authorize post-append publication");
        SheetsRateLimit.Window window=new SheetsRateLimit.Window(()->0,()->0);
        history[0]=0;try{R94Reconcile.prove(221,0,()->221,()->{throw window.record("60");},()->{history[0]++;return true;});throw new AssertionError("expected quota refusal");}catch(SheetsRateLimit expected){checks++;}
        check(history[0]==0,"429 skips further history request");
        check(w.publishBulk(s)==SheetsWriter.Outcome.WRITTEN,"account delta written");
        check(b.events.equals(Arrays.asList("receipt","repair","append","projection")),"repair before account append");
        check(b.posts==posts+1,"one append only");
        b.events.clear();posts=b.posts;
        check(new SheetsWriter(b).publishBulk(snapshot(102,count,"95","150"))==SheetsWriter.Outcome.ALREADY_PRESENT,"restart same data");
        check(b.posts==posts&&b.events.equals(Arrays.asList("receipt","projection")),"restart no duplicate");
        b.events.clear();b.failRecovery=true;reject(b,snapshot(103,count,"96","150"));
        check(b.posts==posts&&b.events.equals(Collections.singletonList("receipt")),"unresolved receipt blocks writes");
        b.failRecovery=false;b.failRepair=true;b.events.clear();reject(b,snapshot(103,count,"96","150"));
        check(b.posts==posts&&b.events.equals(Arrays.asList("receipt","repair")),"repair failure defers append");
        b.failRepair=false;b.rateLimitRepair=true;b.events.clear();reject(b,snapshot(103,count,"96","150"));
        check(b.posts==posts&&b.events.equals(Arrays.asList("receipt","repair")),"429 stops before append");
        b.rateLimitRepair=false;b.time=61000;b.events.clear();
        check(new SheetsWriter(b).publishBulk(snapshot(104,count,"96","150"))==SheetsWriter.Outcome.WRITTEN,"explicit retry after quota");
        check(b.posts==posts+1,"retry appends exactly once");
        b.events.clear();w.publishBulk(snapshot(105,count,"97","149"));
        check(!b.events.contains("repair"),"mixed unit and account change does not prepublish stale roster");
        System.out.println(checks+" R95 real-delta indexed-flow assertions passed (synthetic backend, 3886 copies)");
    }
}

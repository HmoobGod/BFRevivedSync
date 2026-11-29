package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;
import com.hmoobgod.bfrevivedsync.SnapshotMerge.*;
public final class HistorySheetsTest {
    static int count;
    static class Memory implements EvidenceStore.Backend {byte[] b;boolean fail;public byte[] read(){return b==null?null:b.clone();}public void replace(byte[] x)throws IOException{if(fail)throw new IOException("failed");b=x.clone();}}
    interface Task{void run()throws Exception;}
    static void check(boolean b,String n){if(!b)throw new AssertionError(n);count++;System.out.println("PASS "+n);}
    static void reject(Task t,String n)throws Exception{try{t.run();}catch(IOException e){check(true,n);return;}throw new AssertionError(n);}
    static SnapshotMerge.Record row(String id,String k,String v){return new SnapshotMerge.Record(id,Collections.singletonMap(k,v));}
    static Snapshot s(long t,Coverage c,SnapshotMerge.Record... rows){return new Snapshot("account-private",Category.UNITS,t,c,Arrays.asList(rows));}
    public static void main(String[] args)throws Exception{
        Memory m=new Memory();EvidenceStore legacy=new EvidenceStore(m,"account-private",Category.UNITS);
        legacy.accept(s(1,Coverage.AUTHORITATIVE_COMPLETE,row("copy1","level","10"),row("copy2","level","20")),"display");
        HistoryBackend h=new HistoryBackend(m);EvidenceStore es=new EvidenceStore(h,"account-private",Category.UNITS);
        check(h.history().size()==1,"R04 legacy history readable");
        check(es.load().snapshot.records.size()==2,"R04 legacy current readable");
        es.accept(s(2,Coverage.PARTIAL,row("copy1","type","=ANIMA()")),"detail");
        check(h.history().size()==2,"migration preserves baseline");
        check(h.history().get(0).snapshot.records.get("copy1").fields.get("level").equals("10"),"baseline immutable");
        check(es.load().snapshot.records.size()==2,"partial retains unseen copy");
        List<List<String>> rows=SheetsSnapshot.rows(es.load());
        check(rows.size()==6,"manifest plus copy and field rows");
        check(rows.get(0).get(11).equals("SNAPSHOT")&&rows.get(0).get(4).equals("PARTIAL"),"partial coverage exported");
        check(rows.stream().anyMatch(r->r.get(7).equals("level")&&r.get(9).equals("1")&&r.get(11).equals("HISTORICAL_FIELD")),"historical field timestamp exported");
        check(rows.stream().anyMatch(r->r.get(8).equals("=ANIMA()")&&r.get(11).equals("OBSERVED_FIELD")),"formula-looking value retained for RAW transport");
        check(rows.stream().anyMatch(r->r.get(5).equals("copy2")&&r.get(11).equals("HISTORICAL_RECORD")),"unseen membership flagged");
        check(!rows.toString().contains("account-private"),"account identifier hashed");
        check(rows.equals(SheetsSnapshot.rows(es.load())),"deterministic retry identity and rows");
        es.accept(s(3,Coverage.AUTHORITATIVE_COMPLETE,row("copy1","level","11")),"display");
        check(es.load().snapshot.records.size()==1&&h.history().get(1).snapshot.records.containsKey("copy2"),"removal preserves history");
        check(!rows.get(0).get(0).equals(SheetsSnapshot.rows(es.load()).get(0).get(0)),"new snapshot identity");
        check(new HistoryBackend(m).history().size()==3,"restart history restored");
        byte[] old=m.b.clone();m.fail=true;reject(()->es.accept(s(4,Coverage.PARTIAL),"display"),"atomic failure reported");
        check(Arrays.equals(old,m.b),"failure retains entire journal");m.fail=false;
        m.b[10]^=1;reject(()->h.history(),"corruption rejected");m.b=old;
        Memory other=new Memory();new EvidenceStore(other,"other",Category.UNITS).accept(new Snapshot("other",Category.UNITS,4,Coverage.PARTIAL,Collections.emptyList()),"display");
        reject(()->h.replace(other.b),"cross account journal rejected");
        reject(()->h.replace(h.read()),"duplicate timestamp rejected");
        Memory empty=new Memory();HistoryBackend eh=new HistoryBackend(empty);EvidenceStore ee=new EvidenceStore(eh,"account-private",Category.UNITS);
        ee.accept(s(1,Coverage.AUTHORITATIVE_COMPLETE),"display");check(SheetsSnapshot.rows(ee.load()).size()==1,"empty inventory manifest retained");
        List<SnapshotMerge.Record> large=new ArrayList<>();for(int i=0;i<1500;i++)large.add(row("unit-"+i,"level","1"));
        ee.accept(new Snapshot("account-private",Category.UNITS,2,Coverage.AUTHORITATIVE_COMPLETE,large),"display");
        check(SheetsSnapshot.rows(ee.load()).size()==3001,"1500-copy export");
        check(eh.history().size()==2,"large snapshot journal retained");
        System.out.println(count+"/23 PASS");
    }
}

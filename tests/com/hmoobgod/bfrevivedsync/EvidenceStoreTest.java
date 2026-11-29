package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;
import com.hmoobgod.bfrevivedsync.SnapshotMerge.*;
public final class EvidenceStoreTest {
    static int count;
    static class Memory implements EvidenceStore.Backend {
        byte[] bytes; boolean fail;
        public byte[] read(){return bytes==null?null:bytes.clone();}
        public void replace(byte[] b)throws IOException{if(fail)throw new IOException("simulated failure");bytes=b.clone();}
    }
    static void check(boolean b,String n){if(!b)throw new AssertionError(n);count++;System.out.println("PASS "+n);}
    interface Task {void run()throws Exception;}
    static void reject(Task t,Class<? extends Exception> kind,String n)throws Exception{try{t.run();}catch(Exception e){if(!kind.isInstance(e))throw e;check(true,n);return;}throw new AssertionError(n);}
    static SnapshotMerge.Record row(String id,String key,String value){return new SnapshotMerge.Record(id,Collections.singletonMap(key,value));}
    static Snapshot snap(long t,Coverage c,SnapshotMerge.Record... r){return new Snapshot("a",Category.UNITS,t,c,Arrays.asList(r));}
    public static void main(String[] args)throws Exception{
        Memory m=new Memory(); EvidenceStore s=new EvidenceStore(m,"a",Category.UNITS);
        check(s.load()==null,"empty store");
        s.accept(snap(1,Coverage.AUTHORITATIVE_COMPLETE,row("a1","level","10"),row("a2","level","10")),"display");
        EvidenceStore.State v=s.load(); check(v.snapshot.records.size()==2,"round trip distinct copies");
        check(v.evidence.get("a1").get("level").at==1,"initial field timestamp");
        s.accept(snap(2,Coverage.PARTIAL,row("a1","type","anima")),"detail");v=s.load();
        check(v.snapshot.records.get("a1").fields.get("level").equals("10"),"omitted field retained");
        check(v.evidence.get("a1").get("level").at==1,"omitted field not refreshed");
        check(v.evidence.get("a1").get("type").source.equals("detail"),"new field provenance");
        check(v.lastSeen.get("a2")==1,"unseen copy not refreshed");
        check(v.lastSeen.get("a1")==2,"observed copy refreshed");
        s.accept(snap(3,Coverage.PARTIAL,row("a1","type","anima")),"display");
        check(s.load().evidence.get("a1").get("type").at==3,"unchanged observed field refreshed");
        s.accept(snap(4,Coverage.AUTHORITATIVE_COMPLETE,row("a1","type","")),"display");
        check(s.load().snapshot.records.get("a1").fields.get("type").isEmpty(),"explicit empty retained");
        check(!s.load().evidence.containsKey("a2"),"verified removal clears current provenance");
        byte[] old=m.bytes.clone();m.fail=true;
        reject(()->s.accept(snap(5,Coverage.PARTIAL,row("a1","level","11")),"display"),IOException.class,"failed transaction");
        check(Arrays.equals(old,m.bytes),"failed write preserves state");m.fail=false;
        reject(()->s.accept(snap(4,Coverage.PARTIAL),"display"),IllegalArgumentException.class,"stale observation rejected");
        reject(()->s.accept(new Snapshot("b",Category.UNITS,5,Coverage.PARTIAL,Collections.emptyList()),"display"),IllegalArgumentException.class,"cross account rejected");
        reject(()->new EvidenceStore(m,"b",Category.UNITS).load(),IOException.class,"stored account mismatch");
        m.bytes[10]^=1;reject(()->s.load(),IOException.class,"corruption rejected");m.bytes=old;
        check(new EvidenceStore(m,"a",Category.UNITS).load().snapshot.observedAt==4,"restart reload");
        List<SnapshotMerge.Record> large=new ArrayList<>();for(int i=0;i<1500;i++)large.add(row("unit-"+i,"level","1"));
        s.accept(new Snapshot("a",Category.UNITS,5,Coverage.AUTHORITATIVE_COMPLETE,large),"display");
        check(s.load().snapshot.records.size()==1500,"1500 persisted copies");
        s.accept(snap(6,Coverage.PARTIAL),"display");check(s.load().snapshot.records.size()==1500,"empty partial preserves store");
        System.out.println(count+"/20 PASS");
    }
}

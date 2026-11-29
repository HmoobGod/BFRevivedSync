package com.hmoobgod.bfrevivedsync;
import java.io.*;import java.util.*;import com.hmoobgod.bfrevivedsync.SnapshotMerge.*;
public final class SheetsWriterTest {
 static int count;
 static class Fake implements SheetsWriter.Transport {
  List<List<String>> cells=new ArrayList<>();int writes,mode;
  Fake(){cells.add(SheetsSnapshot.HEADER);}
  public List<List<String>> readOwnedTab(){return new ArrayList<>(cells);}
  public void appendRaw(List<List<String>> rows)throws IOException{writes++;if(mode==1)throw new IOException("before");if(mode==3)return;cells.addAll(rows);if(mode==2)throw new IOException("after");}
 }
 interface Task{void run()throws Exception;}
 static void check(boolean b,String n){if(!b)throw new AssertionError(n);count++;System.out.println("PASS "+n);}
 static void reject(Task t,String n)throws Exception{try{t.run();}catch(IOException e){check(true,n);return;}throw new AssertionError(n);}
 public static void main(String[]args)throws Exception{
  HistorySheetsTest.Memory m=new HistorySheetsTest.Memory();EvidenceStore s=new EvidenceStore(m,"a",Category.UNITS);
  s.accept(new Snapshot("a",Category.UNITS,1,Coverage.PARTIAL,Collections.singletonList(new SnapshotMerge.Record("1",Collections.singletonMap("type","=RAW")))),"display");EvidenceStore.State state=s.load();
  Fake f=new Fake();SheetsWriter w=new SheetsWriter(f);
  check(w.publish(state)==SheetsWriter.Outcome.WRITTEN,"append confirmed");
  check(w.publish(state)==SheetsWriter.Outcome.ALREADY_PRESENT&&f.writes==1,"retry is idempotent");
  check(f.cells.get(3).get(8).equals("=RAW"),"literal formula-like value passed to RAW transport");
  Fake missing=new Fake();missing.cells.clear();reject(()->new SheetsWriter(missing).publish(state),"missing header rejected");check(missing.writes==0,"missing tab no write");
  Fake conflict=new Fake();conflict.cells.add(SheetsSnapshot.rows(state).get(0));reject(()->new SheetsWriter(conflict).publish(state),"incomplete previous snapshot rejected");check(conflict.writes==0,"conflicting snapshot no write");
  Fake before=new Fake();before.mode=1;reject(()->new SheetsWriter(before).publish(state),"failed append before commit");check(before.writes==1,"no blind retries");
  Fake after=new Fake();after.mode=2;check(new SheetsWriter(after).publish(state)==SheetsWriter.Outcome.WRITTEN&&after.writes==1,"ambiguous successful append recovered");
  Fake no=new Fake();no.mode=3;reject(()->new SheetsWriter(no).publish(state),"missing readback rejected");
  f.cells.addAll(SheetsSnapshot.rows(state));reject(()->w.publish(state),"duplicate remote snapshot detected");
  System.out.println(count+"/12 PASS");
 }
}

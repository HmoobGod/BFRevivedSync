package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;
public final class PagedSheetReadTest {
 static int n;
 static void check(boolean b,String name){if(!b)throw new AssertionError(name);n++;System.out.println("PASS "+name);}
 interface Task {void run()throws IOException;}
 static void fail(Task t,String name)throws IOException{try{t.run();}catch(IOException e){check(true,name);return;}throw new AssertionError(name);}
 static List<String> row(String id){List<String> r=new ArrayList<>(Collections.nCopies(12,""));r.set(0,id);r.set(11,"SNAPSHOT");return r;}
 static List<List<String>> slice(List<List<String>> rows,int start,int end){return new ArrayList<>(rows.subList(Math.min(start-1,rows.size()),Math.min(end,rows.size())));}
 public static void main(String[] args)throws IOException{
  Set<String> ids=Collections.singleton("wanted");List<List<String>> all=new ArrayList<>();all.add(SheetsSnapshot.HEADER);
  for(int i=1;i<=25000;i++)all.add(row(i%5000==0?"wanted":"other"));
  int[] calls={0};List<List<String>> result=PagedSheetRead.scan(30000,ids,(a,b)->{calls[0]++;return slice(all,a,b);});
  check(result.size()==6,"25000 rows streamed, only five matching retained");check(calls[0]==6,"bounded grid page reads");
  check(PagedSheetRead.scan(30000,Collections.emptySet(),(a,b)->slice(all,a,b)).size()==1,"empty ID filter still verifies header and grid");
  check(PagedSheetRead.scan(5000,ids,(a,b)->slice(Collections.singletonList(SheetsSnapshot.HEADER),a,b)).size()==1,"empty initialized tab");
  List<List<String>> small=Arrays.asList(SheetsSnapshot.HEADER,row("wanted"),row("other"),row("wanted"));
  check(PagedSheetRead.scan(4,ids,(a,b)->{if(b>a)throw new PagedSheetRead.TooLarge();return slice(small,a,b);}).size()==3,"oversize range split preserves order and duplicates");
  fail(()->PagedSheetRead.scan(1,ids,(a,b)->{throw new PagedSheetRead.TooLarge();}),"single oversized row fails closed");
  fail(()->PagedSheetRead.scan(1,ids,(a,b)->Collections.emptyList()),"missing header");
  fail(()->PagedSheetRead.scan(1,ids,(a,b)->Collections.singletonList(row("wrong"))),"wrong header");
  fail(()->PagedSheetRead.scan(2,ids,(a,b)->Arrays.asList(SheetsSnapshot.HEADER,Collections.singletonList("other"))),"unrelated malformed row blocked");
  fail(()->PagedSheetRead.scan(5001,ids,(a,b)->a==1?Collections.singletonList(SheetsSnapshot.HEADER):Collections.singletonList(row("wanted"))),"gap across pages rejected");
  fail(()->PagedSheetRead.scan(3,ids,(a,b)->Arrays.asList(SheetsSnapshot.HEADER,Collections.emptyList(),row("wanted"))),"gap inside page rejected");
  fail(()->PagedSheetRead.scan(1,ids,(a,b)->small),"oversized row count rejected");
  fail(()->PagedSheetRead.scan(0,ids,(a,b)->small),"invalid grid rejected");
  fail(()->PagedSheetRead.scan(5001,ids,(a,b)->{if(a>1)throw new IOException("network");return Collections.singletonList(SheetsSnapshot.HEADER);}),"later failure propagated, no incomplete scan");
  class PagedRemote implements SheetsWriter.Transport {
   final List<List<String>> rows=new ArrayList<>(all);int writes,scans;boolean broken;
   public List<List<String>> readOwnedTab(){throw new AssertionError("unbounded read attempted");}
   public List<List<String>> readForSnapshots(Set<String> filter)throws IOException{scans++;return PagedSheetRead.scan(rows.size()+5,filter,(a,b)->{if(broken&&a>1)throw new IOException("late page failed");return slice(rows,a,b);});}
   public void appendRaw(List<List<String>> data){writes++;rows.addAll(data);}
  }
  EvidenceStore s=new EvidenceStore(new EvidenceStore.Backend(){byte[] b;public byte[] read(){return b;}public void replace(byte[] x){b=x.clone();}},"fixture",SnapshotMerge.Category.UNITS);
  s.accept(new SnapshotMerge.Snapshot("fixture",SnapshotMerge.Category.UNITS,1,SnapshotMerge.Coverage.PARTIAL,Collections.singletonList(new SnapshotMerge.Record("copy",Collections.singletonMap("level","1")))),"fixture");
  EvidenceStore.State state=s.load();PagedRemote remote=new PagedRemote();SheetsWriter writer=new SheetsWriter(remote);
  check(writer.publish(state)==SheetsWriter.Outcome.WRITTEN&&remote.writes==1&&remote.scans==2,"actual writer uses paged preflight and readback");
  check(writer.publishBatch(Collections.singletonList(state)).alreadyPresent==1&&remote.writes==1,"paged batch retry avoids duplicate append");
  remote.rows.addAll(SheetsSnapshot.rows(state));
  fail(()->writer.publishBatch(Collections.singletonList(state)),"duplicate snapshot across paged read rejected");
  remote.broken=true;
  fail(()->writer.publish(state),"late page failure blocks writer");
  check(remote.writes==1,"no writes after duplicate or late failure");
  System.out.println(n+"/19 paged read checks PASS");
 }
}

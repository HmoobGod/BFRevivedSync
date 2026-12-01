package com.hmoobgod.bfrevivedsync;
import java.util.*;import java.io.*;
public final class HistoricalUnitSyncTest {
 static int n;static void check(boolean b){if(!b)throw new AssertionError("check "+n);n++;}
 static void reject(byte[] b){try{GuidedUnitCollection.historicalInventorySnapshot(b);throw new AssertionError("accepted");}catch(IOException expected){n++;}}
 static byte[] reseal(byte[] b){byte[] body=Arrays.copyOf(b,b.length-32);System.arraycopy(EvidenceStore.hash(body),0,b,body.length,32);return b;}
 public static void main(String[] args)throws Exception{
  String l="/my-summoner/test-list";List<String> p=new ArrayList<>(),labels=new ArrayList<>();List<GuidedUnitCollection.ListIdentity> ids=new ArrayList<>();
  for(int i=0;i<3322;i++){p.add("/my-summoner/test-copy-"+i);labels.add("Lv.MAX");ids.add(new GuidedUnitCollection.ListIdentity("123","Fixture unit","VISIBLE_PUBLIC_UNIT_LINK"));}
  GuidedUnitCollection c=new GuidedUnitCollection(l,p.subList(0,1700),labels.subList(0,1700));
  check(c.accumulateObservedWindow(l,p.subList(0,1700),labels.subList(0,1700),ids.subList(0,1700),100));
  check(c.accumulateObservedWindow(l,p.subList(1699,3322),labels.subList(1699,3322),ids.subList(1699,3322),200));
  check(c.accept(p.get(3321),ProvisionalSyncTest.fields()));check(c.accumulateObservedWindow(l,p.subList(1699,3322),labels.subList(1699,3322),ids.subList(1699,3322),300));
  ProvisionalUnitSnapshot live=c.provisionalInventorySnapshot();byte[] saved=c.checkpoint();ProvisionalUnitSnapshot history=GuidedUnitCollection.historicalInventorySnapshot(saved);
  check(history.id().equals(live.id()));check(history.rows().equals(live.rows()));check(history.details==1&&history.listOnly==3321&&history.labels==3322);
  check(history.rows().stream().allMatch(r->r.get(1).equals("UNVERIFIED")&&r.get(4).equals("PROVISIONAL_PARTIAL")));check(!history.rows().toString().contains("/my-summoner/"));check(ProvisionalUnitChunks.partition(history).equals(ProvisionalUnitChunks.partition(live)));
  ProvisionalSyncTest.Fake remote=new ProvisionalSyncTest.Fake();check(ProvisionalSyncTest.coordinator(remote).publishProvisionalUnits(history)==SheetsWriter.Outcome.WRITTEN);int writes=remote.writes;check(ProvisionalSyncTest.coordinator(remote).publishProvisionalUnits(live)==SheetsWriter.Outcome.ALREADY_PRESENT);check(remote.writes==writes);
  check(GuidedUnitCollection.historicalInventorySnapshot(null)==null);
  byte[] bad=saved.clone();bad[20]^=1;reject(bad);reject(Arrays.copyOf(saved,32));bad=saved.clone();bad[6]=(byte)'!';reject(reseal(bad));bad=saved.clone();bad[3]=0x35;reject(reseal(bad));
  GuidedUnitCollection legacy=new GuidedUnitCollection(l,p.subList(0,2),labels.subList(0,2));check(legacy.accept(p.get(0),ProvisionalSyncTest.fields()));check(GuidedUnitCollection.historicalInventorySnapshot(legacy.checkpoint())==null);check(legacy.accumulateRenderedWindow(l,p.subList(0,2),labels.subList(0,2)));check(GuidedUnitCollection.historicalInventorySnapshot(legacy.checkpoint())==null);
  // Historical export never activates an unmatched collection or changes checkpoint bytes.
  GuidedUnitCollection unrelated=new GuidedUnitCollection(l,Collections.singletonList("/my-summoner/other"),Collections.singletonList("Lv.1"));try{unrelated.restore(saved);throw new AssertionError("unmatched restore");}catch(IOException expected){n++;}
  check(Arrays.equals(saved,c.checkpoint()));check(GuidedUnitCollection.historicalInventorySnapshot(saved).rows().equals(history.rows()));
  System.out.println(n+"/"+n+" historical unit sync checks PASS");
 }
}

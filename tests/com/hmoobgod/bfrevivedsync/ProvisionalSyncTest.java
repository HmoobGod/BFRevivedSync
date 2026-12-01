package com.hmoobgod.bfrevivedsync;
import java.io.*;import java.util.*;
public final class ProvisionalSyncTest {
 static int n;static void check(boolean b){if(!b)throw new AssertionError("check "+n);n++;}
 interface Action{void run()throws IOException;}
 static void reject(Action a){try{a.run();throw new AssertionError("not rejected");}catch(IOException e){n++;}}
 static final String L="/my-summoner/list-private",A="/my-summoner/private-a",B="/my-summoner/private-b";
 static final List<String> PATHS=Arrays.asList(A,B), LABELS=Arrays.asList("Fixture same","Fixture same");
 static GuidedUnitCollection fresh(){return new GuidedUnitCollection(L,PATHS,LABELS);}
 static Map<String,String> fields(){Map<String,String> f=new LinkedHashMap<>();for(String k:GuidedUnitCollection.CORE)f.put(k,k.equals("level")?"120":"1,234");return f;}
 static final class Fake implements SheetsWriter.Transport {
  final List<List<String>> cells=new ArrayList<>();int writes,mode;Fake(){cells.add(SheetsSnapshot.HEADER);}
  public List<List<String>> readOwnedTab(){return new ArrayList<>(cells);}
  public void appendRaw(List<List<String>> rows)throws IOException{writes++;if(mode==1)throw new IOException("before");if(mode==3)return;cells.addAll(rows);if(mode==2)throw new IOException("after");}
 }
 static SyncCoordinator coordinator(Fake f){return new SyncCoordinator((a,c)->{throw new AssertionError("verified store must not open");},new SheetsWriter(f));}
 public static void main(String[]args)throws Exception{
  GuidedUnitCollection c=fresh();reject(c::provisionalSnapshot);check(c.accept(A,fields()));reject(c::provisionalSnapshot);check(c.compare(L,PATHS,LABELS));
  ProvisionalUnitSnapshot s=c.provisionalSnapshot();check(s.details==1);check(s.labels==1);check(s.rows().size()==9);check(s.id().startsWith("provisional-"));check(s.rows().stream().allMatch(r->r.size()==12&&r.get(0).equals(s.id())&&r.get(1).equals("UNVERIFIED")&&r.get(4).equals("PROVISIONAL_PARTIAL")&&r.get(11).startsWith("PROVISIONAL_")));
  check(!s.rows().toString().contains(A)&&!s.rows().toString().contains(L));check(s.rows().get(2).get(8).equals("Fixture same"));check(s.rows().get(2).get(9).isEmpty());check(s.rows().get(3).get(9).equals(s.rows().get(3).get(6)));check(s.id().equals(c.provisionalSnapshot().id()));
  GuidedUnitCollection restored=fresh();restored.restore(c.checkpoint());reject(restored::provisionalSnapshot);restored.compare(L,PATHS,LABELS);check(restored.provisionalSnapshot().rows().equals(s.rows()));
  check(c.accept(B,fields()));reject(c::provisionalSnapshot);check(c.compare(L,PATHS,LABELS));ProvisionalUnitSnapshot two=c.provisionalSnapshot();check(two.details==2);check(!two.id().equals(s.id()));check(two.rows().stream().anyMatch(r->r.get(5).equals("observation-2")));check(s.details==1);check(c.compare(L,Arrays.asList(B,A),LABELS));check(c.provisionalSnapshot().rows().equals(two.rows()));
  check(!c.compare(L,PATHS,Arrays.asList("changed","Fixture same")));reject(c::provisionalSnapshot);
  GuidedUnitCollection unsafe=new GuidedUnitCollection(L,PATHS,Arrays.asList("https://private.test/secret","Fixture"));unsafe.accept(A,fields());unsafe.compare(L,PATHS,Arrays.asList("https://private.test/secret","Fixture"));ProvisionalUnitSnapshot masked=unsafe.provisionalSnapshot();check(masked.labels==0);check(!masked.rows().toString().contains("secret"));check(masked.rows().size()==8);
  Fake f=new Fake();check(coordinator(f).publishProvisionalUnits(s)==SheetsWriter.Outcome.WRITTEN);check(f.writes==1);check(coordinator(f).publishProvisionalUnits(s)==SheetsWriter.Outcome.ALREADY_PRESENT);check(f.writes==1);check(coordinator(f).publishProvisionalUnits(two)==SheetsWriter.Outcome.WRITTEN);check(f.cells.size()==1+s.rows().size()+two.rows().size());
  Fake bad=new Fake();bad.cells.clear();reject(()->coordinator(bad).publishProvisionalUnits(s));check(bad.writes==0);Fake conflict=new Fake();conflict.cells.add(s.rows().get(0));reject(()->coordinator(conflict).publishProvisionalUnits(s));check(conflict.writes==0);
  Fake uncertain=new Fake();uncertain.mode=2;check(coordinator(uncertain).publishProvisionalUnits(s)==SheetsWriter.Outcome.WRITTEN);check(uncertain.writes==1);Fake fail=new Fake();fail.mode=1;reject(()->coordinator(fail).publishProvisionalUnits(s));check(fail.writes==1);Fake no=new Fake();no.mode=3;reject(()->coordinator(no).publishProvisionalUnits(s));
  List<String> p=new ArrayList<>(),l=new ArrayList<>();for(int i=0;i<1500;i++){p.add("/my-summoner/fixture-"+i);l.add("Fixture");}GuidedUnitCollection big=new GuidedUnitCollection(L,p,l);for(String path:p)big.accept(path,fields());big.compare(L,p,l);ProvisionalUnitSnapshot large=big.provisionalSnapshot();check(large.details==1500);check(large.rows().size()==12001);check(coordinator(new Fake()).publishProvisionalUnits(large)==SheetsWriter.Outcome.WRITTEN);
  // Large exact parts: previous confirmed groups remain; retry never repeats them.
  List<String> q=new ArrayList<>(),ql=new ArrayList<>();for(int i=0;i<3322;i++){q.add("/my-summoner/r39-"+i);ql.add("Same fixture");}
  GuidedUnitCollection window=new GuidedUnitCollection(L,q.subList(0,1700),ql.subList(0,1700));for(String path:q.subList(0,1700))window.accept(path,fields());
  check(window.accumulateRenderedWindow(L,q.subList(1699,3322),ql.subList(1699,3322)));for(String path:q.subList(1700,3322))window.accept(path,fields());
  check(window.accumulateRenderedWindow(L,q.subList(1699,3322),ql.subList(1699,3322)));ProvisionalUnitSnapshot huge=window.provisionalSnapshot();List<List<List<String>>> parts=ProvisionalUnitChunks.partition(huge);check(parts.size()>1);
  Fake chunked=new Fake();check(coordinator(chunked).publishProvisionalUnits(huge)==SheetsWriter.Outcome.WRITTEN);check(chunked.writes==parts.size());check(coordinator(chunked).publishProvisionalUnits(huge)==SheetsWriter.Outcome.ALREADY_PRESENT);check(chunked.writes==parts.size());
  Fake interrupted=new Fake();interrupted.cells.addAll(parts.get(0));interrupted.mode=1;reject(()->coordinator(interrupted).publishProvisionalUnits(huge));check(interrupted.writes==1);interrupted.mode=0;check(coordinator(interrupted).publishProvisionalUnits(huge)==SheetsWriter.Outcome.WRITTEN);check(interrupted.writes==parts.size());
  Fake conflictPart=new Fake();conflictPart.cells.add(parts.get(1).get(0));reject(()->coordinator(conflictPart).publishProvisionalUnits(huge));check(conflictPart.writes==0);
  Fake legacyLarge=new Fake();legacyLarge.cells.addAll(s.rows());legacyLarge.cells.addAll(huge.rows());check(coordinator(legacyLarge).publishProvisionalUnits(huge)==SheetsWriter.Outcome.ALREADY_PRESENT);check(legacyLarge.writes==0);legacyLarge.cells.addAll(parts.get(0));reject(()->coordinator(legacyLarge).publishProvisionalUnits(huge));check(legacyLarge.writes==0);
  Fake uncertainParts=new Fake();uncertainParts.mode=2;check(coordinator(uncertainParts).publishProvisionalUnits(huge)==SheetsWriter.Outcome.WRITTEN);check(uncertainParts.writes==parts.size());
  System.out.println(n+"/"+n+" provisional sync checks PASS");
 }
}

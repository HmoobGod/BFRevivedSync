package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;

public final class R62DomDeltaTest {
 static int checks;
 static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
 interface Action{void run()throws Exception;}
 static void reject(Action a,String name)throws Exception{try{a.run();}catch(IOException e){checks++;return;}throw new AssertionError(name);}
 static ProvisionalUnitSnapshot scan(long at,int tag,String... fields)throws Exception{
  List<R50DomUnitSweep.Copy> copies=new ArrayList<>();for(int i=0;i<fields.length;i+=2)copies.add(new R50DomUnitSweep.Copy(fields[i],"/my-summoner/units/"+fields[i],fields[i+1],at));
  R50DomUnitSweep s=new R50DomUnitSweep(String.format(Locale.ROOT,"00000000-0000-0000-0000-%012d",tag),b->{});
  R50DomUnitSweep.Frame f=new R50DomUnitSweep.Frame(copies.size(),copies.size(),0,0,100,true,copies);
  return ProvisionalUnitSnapshot.createDomList(s.accept(f,f));
 }
 static final class Remote implements SheetsWriter.Transport{
  final List<List<String>> rows=new ArrayList<>();int writes,visits,reads;boolean uncertain,failVisit,partial;
  Remote(){rows.add(SheetsSnapshot.HEADER);}
  public List<List<String>> readOwnedTab(){throw new AssertionError("unbounded read");}
  List<List<String>> slice(int a,int b){return new ArrayList<>(rows.subList(Math.min(a-1,rows.size()),Math.min(b,rows.size())));}
  public List<List<String>> readForSnapshots(Set<String> ids)throws IOException{reads++;return PagedSheetRead.scan(rows.size()+3,ids,this::slice);}
  public void visitOwnedRows(PagedSheetRead.Visitor visitor)throws IOException{visits++;PagedSheetRead.visit(rows.size()+3,(a,b)->{if(failVisit)throw new IOException("read");return slice(a,b);},visitor);}
  public void appendRaw(List<List<String>> r)throws IOException{writes++;if(partial){rows.add(r.get(0));throw new IOException("incomplete");}rows.addAll(r);if(uncertain)throw new IOException("response lost");}
  long labels(){return rows.stream().filter(r->"rendered_entry_label".equals(r.get(7))).count();}
 }
 public static void main(String[] args)throws Exception{
  ProvisionalUnitSnapshot a=scan(100,1,"1","Alpha","2","Twin","3","Twin"),b=scan(200,2,"1","Alpha","2","Twin max","4","Twin"),c=scan(300,3,"1","Alpha","2","Twin","4","Twin");
  Remote r=new Remote();SheetsWriter w=new SheetsWriter(r);
  check(w.publishCapturedUnits(a)==SheetsWriter.Outcome.WRITTEN&&r.labels()==3,"no baseline full upload");
  check(w.publishCapturedUnits(a)==SheetsWriter.Outcome.ALREADY_PRESENT&&r.writes==1,"full retry");
  int n=r.rows.size();check(w.publishCapturedUnits(b)==SheetsWriter.Outcome.WRITTEN,"delta write");
  check(r.rows.size()-n==7&&r.labels()==5,"only changed/new copied; missing not removed");
  check(r.rows.get(n).get(7).equals("rendered_delta_count_evidence")&&r.rows.get(n).get(8).equals("2"),"delta count not total");
  check(w.publishCapturedUnits(b)==SheetsWriter.Outcome.ALREADY_PRESENT&&r.writes==2,"delta retry");
  n=r.rows.size();check(w.publishCapturedUnits(c)==SheetsWriter.Outcome.WRITTEN&&r.rows.size()-n==4,"A to B to A recorded");
  ProvisionalUnitSnapshot d=scan(400,4,"1","Alpha","2","Twin","4","Twin");n=r.rows.size();check(w.publishCapturedUnits(d)==SheetsWriter.Outcome.WRITTEN&&r.rows.size()-n==1,"unchanged scan marker only");
  check(r.rows.get(n).get(8).equals("0"),"zero changed copies");check(w.publishCapturedUnits(d)==SheetsWriter.Outcome.ALREADY_PRESENT,"zero retry");
  check(w.publishCapturedUnits(b)==SheetsWriter.Outcome.ALREADY_PRESENT,"old delta retry after later scans");
  Remote bad=new Remote();bad.rows.addAll(a.rows());bad.rows.addAll(b.rows().subList(1,3));SheetsWriter bw=new SheetsWriter(bad);n=bad.rows.size();bw.publishCapturedUnits(c);check(bad.rows.size()-n==7,"incomplete prior triple is not proof");
  Remote tie=new Remote();tie.rows.addAll(a.rows());tie.rows.addAll(scan(100,5,"1","Other","2","Twin","3","Twin").rows());n=tie.rows.size();new SheetsWriter(tie).publishCapturedUnits(scan(200,6,"1","Alpha","2","Twin","3","Twin"));check(tie.rows.size()-n==4,"equal-time conflict retained");
  Remote same=new Remote();same.rows.addAll(a.rows());same.rows.addAll(scan(200,7,"1","Other","2","Twin","3","Twin").rows());n=same.rows.size();new SheetsWriter(same).publishCapturedUnits(scan(200,8,"1","Alpha","2","Twin","3","Twin"));check(same.rows.size()-n==4,"same-time conflicting evidence not omitted");
  Remote lost=new Remote();lost.rows.addAll(a.rows());lost.uncertain=true;SheetsWriter lw=new SheetsWriter(lost);check(lw.publishCapturedUnits(b)==SheetsWriter.Outcome.WRITTEN,"uncertain delta verified once");check(lw.publishCapturedUnits(b)==SheetsWriter.Outcome.ALREADY_PRESENT&&lost.writes==1,"uncertain retry no duplicate");
  Remote half=new Remote();half.rows.addAll(a.rows());half.partial=true;SheetsWriter hw=new SheetsWriter(half);reject(()->hw.publishCapturedUnits(b),"partial append rejected");reject(()->hw.publishCapturedUnits(b),"partial delta retry conflict");check(half.writes==1,"never append over incomplete delta");
  Remote mixed=new Remote();mixed.rows.addAll(a.rows());SheetsWriter mw=new SheetsWriter(mixed);mw.publishCapturedUnits(b);mixed.rows.addAll(b.rows());reject(()->mw.publishCapturedUnits(b),"full and delta conflict");check(mixed.writes==1,"mixed history no rewrite");
  Remote future=new Remote();future.rows.addAll(scan(400,11,"1","Alpha","2","Twin","3","Twin").rows());new SheetsWriter(future).publishCapturedUnits(a);check(future.labels()==6,"future record cannot suppress older observation");
  Remote detached=new Remote();detached.rows.addAll(a.rows());List<String> onlyLabel=new ArrayList<>(scan(150,12,"1","Other").rows().get(3));detached.rows.add(onlyLabel);n=detached.rows.size();new SheetsWriter(detached).publishCapturedUnits(scan(200,13,"1","Alpha","2","Twin","3","Twin"));check(detached.rows.size()-n==4,"detached prior label cannot suppress current evidence");
  Remote fail=new Remote();fail.rows.addAll(a.rows());fail.failVisit=true;reject(()->new SheetsWriter(fail).publishCapturedUnits(b),"history read failure");check(fail.writes==0,"no writes after failed read");
  String[] old=new String[2863*2],now=new String[2882*2];for(int i=0;i<2882;i++){now[i*2]=Integer.toString(i+1);now[i*2+1]="Fixture, Omni fire, level 1";if(i<2863){old[i*2]=now[i*2];old[i*2+1]=now[i*2+1];}}
  Remote large=new Remote();SheetsWriter big=new SheetsWriter(large);ProvisionalUnitSnapshot base=scan(500,9,old),next=scan(600,10,now);big.publishCapturedUnits(base);n=large.rows.size();int writes=large.writes;
  Map<String,String> outcomes=new SyncCoordinator((account,category)->{throw new AssertionError("verified store");},big).publishCapturedGrouped(next,Collections.emptyList());
  check("WRITTEN".equals(outcomes.get("UNITS")),"production grouped route");check(large.rows.size()-n==58&&large.labels()==2882,"2863 to 2882: 19 triples plus marker");check(large.writes==writes+1,"single bounded delta append");check(big.publishCapturedUnits(next)==SheetsWriter.Outcome.ALREADY_PRESENT,"large retry");
  System.out.println(checks+"/"+checks+" R62 incremental roster assertions PASS");
 }
}

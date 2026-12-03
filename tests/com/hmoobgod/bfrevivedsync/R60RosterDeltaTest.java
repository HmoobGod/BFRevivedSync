package com.hmoobgod.bfrevivedsync;
import java.util.*;
public final class R60RosterDeltaTest {
 static int checks;
 static void check(boolean ok){if(!ok)throw new AssertionError("check "+checks);checks++;}
 static R50DomUnitSweep.Saved scan(long at,int tag,boolean partial,String... rows)throws Exception{
  List<R50DomUnitSweep.Copy> copies=new ArrayList<>();for(int i=0;i<rows.length;i+=2)copies.add(new R50DomUnitSweep.Copy(rows[i],"/my-summoner/units/"+rows[i],rows[i+1],at));
  R50DomUnitSweep.Frame f=new R50DomUnitSweep.Frame(copies.size()+(partial?1:0),copies.size()+(partial?1:0),0,partial?100:0,100,!partial,copies);
  return new R50DomUnitSweep(String.format(Locale.ROOT,"00000000-0000-0000-0000-%012d",tag),b->{}).accept(f,f);
 }
 public static void main(String[] args)throws Exception{
  R50DomUnitSweep.Saved p=scan(100,1,false,"1","Alpha, 5★ fire","2","Beta","3","Gamma");
  R50DomUnitSweep.Saved n=scan(200,2,false,"1","Alpha, 6★ fire","2","Beta","4","Beta");
  String d=R60RosterDelta.compare(n,Arrays.asList(p));check(d.contains("1 newly observed copies"));check(d.contains("1 changed list labels"));check(d.contains("1 previously observed copies not seen (not confirmed removals)"));check(d.contains("New-copy preview: Beta"));check(d.contains("Changes within unit details are not measured"));
  check(R60RosterDelta.compare(n,Collections.emptyList()).contains("no unambiguous"));check(R60RosterDelta.compare(n,Arrays.asList(n)).contains("no unambiguous"));check(R60RosterDelta.compare(p,Arrays.asList(n)).contains("no unambiguous"));
  check(R60RosterDelta.compare(n,Arrays.asList(scan(150,3,true,"1","Alpha"))).contains("no unambiguous"));check(R60RosterDelta.compare(scan(300,4,true,"1","Alpha"),Arrays.asList(p)).contains("incomplete scan"));
  check(R60RosterDelta.compare(n,Arrays.asList(p,scan(100,5,false,"1","Alpha"))).contains("no unambiguous"));
  check(R60RosterDelta.compare(n,Arrays.asList(scan(150,6,false,"99","Other"))).contains("no shared copy IDs"));
  check(R60RosterDelta.compare(n,Arrays.asList(p,scan(150,7,false,"1","Alpha, 6★ fire","2","Beta","4","Beta"))).contains("0 newly observed copies, 0 changed list labels"));
  String[] old=new String[2863*2],now=new String[2882*2];for(int i=0;i<2882;i++){now[i*2]=Integer.toString(i+1);now[i*2+1]="Unit "+i;if(i<2863){old[i*2]=now[i*2];old[i*2+1]=now[i*2+1];}}
  d=R60RosterDelta.compare(scan(500,9,false,now),Arrays.asList(scan(400,8,false,old)));check(d.contains("19 newly observed copies, 0 changed list labels, 0 previously observed"));check(d.contains("Unit 2863")&&!d.contains("Unit 2868"));
  System.out.println(checks+"/"+checks+" R60 roster change checks PASS");
 }
}

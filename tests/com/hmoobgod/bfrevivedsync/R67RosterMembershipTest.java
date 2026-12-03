package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;
public final class R67RosterMembershipTest {
 static int checks;
 static void check(boolean ok){if(!ok)throw new AssertionError("check "+checks);checks++;}
 static void reject(String cat,String tab,List<Map<String,String>> rows)throws Exception{
  try{ProvisionalCategorySnapshot.createTab(cat,tab,false,100,rows);}catch(IOException e){checks++;return;}throw new AssertionError("expected rejection");
 }
 static R50DomUnitSweep.Saved scan(String...labels)throws Exception{
  List<R50DomUnitSweep.Copy> copies=new ArrayList<>();
  for(int i=0;i<labels.length;i++){String id=Integer.toString(i+1);copies.add(new R50DomUnitSweep.Copy(id,"/my-summoner/units/"+id,labels[i],100+i));}
  R50DomUnitSweep.Frame f=new R50DomUnitSweep.Frame(copies.size(),copies.size(),0,0,100,true,copies);
  return new R50DomUnitSweep("00000000-0000-0000-0000-000000000001",b->{}).accept(f,f);
 }
 public static void main(String[] args)throws Exception{
  String label="Example, Omni fire, level max, power 74 tier A, in Squad 1 and Raid squad 1";
  List<Map<String,String>> rows=R67RosterMembership.parse("123",label);
  check(rows.size()==2&&rows.get(0).get("name").equals("Example")&&rows.get(1).get("squad_kind").equals("raid"));
  check(rows.get(0).get("member_copy_id").equals("123")&&!rows.get(0).containsKey("display_order")&&!rows.get(0).containsKey("member_role"));
  check(R67RosterMembership.parse("1","Example, 0★ , level 150, locked, in Squad 1 and Squad 10").size()==2);
  check(R67RosterMembership.parse("1","Example, 2★ water, level 1, power 2 tier D, in Raid squad 2 and Raid squad 10").size()==2);
  check(R67RosterMembership.parse("1","Example, Omni light, level max, in Summoner squad 3").size()==1);
  for(String bad:new String[]{"Example, Omni fire, level max","Example, Omni fire, level max, in Squad 11",label+" and Squad 1",label+" and Other",label+", extra",label.replace(" in "," recommended in "),label.replace("fire","unknown")})check(R67RosterMembership.parse("1",bad).isEmpty());
  check(R67RosterMembership.parse("bad",label).isEmpty());
  ProvisionalCategorySnapshot s=ProvisionalCategorySnapshot.createTab("SQUADS","Roster copy 123",false,100,rows);
  check(Arrays.equals(s.payload(),ProvisionalCategorySnapshot.decode(s.payload()).payload()));
  reject("SQUADS","Roster copy 999",rows);reject("SQUADS","Squad 1",rows);
  reject("SQUADS","Roster copy 123",rows.subList(0,1));
  List<Map<String,String>> forged=new ArrayList<>(rows);Map<String,String> wrong=new TreeMap<>(rows.get(0));wrong.put("member_role","leader");forged.set(0,wrong);reject("SQUADS","Roster copy 123",forged);
  R50DomUnitSweep.Saved saved=scan(label,label,"Example, Omni fire, level max");
  R67RosterMembership.Batch batch=R67RosterMembership.prepare(saved,Collections.emptyList());
  check(!batch.omitted&&batch.links==4&&batch.copies==2&&batch.drafts.size()==2);
  check(batch.drafts.get(0).observedAt()==100&&batch.drafts.get(1).observedAt()==101);
  R67RosterMembership.Batch repeat=R67RosterMembership.prepare(saved,Collections.emptyList());
  check(batch.drafts.get(0).rows().equals(repeat.drafts.get(0).rows()));
  check(R67RosterMembership.prepare(saved,batch.drafts).omitted);
  check(R67RosterMembership.prepare(null,Collections.emptyList()).omitted);
  String[] large=new String[2882];Arrays.fill(large,"Example, Omni fire, level max");large[0]=label;large[2881]=label;
  batch=R67RosterMembership.prepare(scan(large),Collections.emptyList());check(!batch.omitted&&batch.links==4&&batch.copies==2);
  System.out.println(checks+"/"+checks+" R67 roster membership checks PASS");
 }
}

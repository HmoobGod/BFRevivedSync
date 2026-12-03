package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;
public final class R63AbilityIndexTest {
 static int checks;static void check(boolean b){if(!b)throw new AssertionError("check "+checks);checks++;}
 static R50DomUnitSweep.Copy copy(String id,String label){return new R50DomUnitSweep.Copy(id,"/my-summoner/units/"+id,label,100);}
 public static void main(String[] args)throws Exception{
  CompanionReference r=new CompanionReference();r.add("UNITS","1","Alpha, Hero","Fire","8");r.add("UNITS","2","Alpha, Hero","Fire","7");r.add("UNITS","3","Alpha, Hero","Water","8");r.add("UNITS","4","Twin","Fire","8");r.add("UNITS","5","Twin","Fire","8");r.add("UNITS","6","Missing","Fire","8");
  R63AbilityIndex a=new R63AbilityIndex(r);for(int i=1;i<=5;i++)a.add(Integer.toString(i),"BB: Fixture "+i);
  check(a.size()==5);check("1".equals(a.candidate("Alpha, Hero, Omni fire, level max, power 95 tier S")));check("2".equals(a.candidate("Alpha, Hero, 7★ fire, level 1")));check("3".equals(a.candidate("Alpha, Hero, Omni water, level 150")));
  check(a.candidate("Twin, Omni fire, level 150")==null);check(a.candidate("Missing, Omni fire, level 1")==null);check(a.candidate("Alpha, Hero, Omni light, level 1")==null);check(a.candidate("Alpha, Hero, Omni fire")==null);check(a.candidate("Alpha, hero, Omni fire, level 1")==null);check(a.candidate(null)==null);
  String summary=a.review(Arrays.asList(copy("11","Alpha, Hero, Omni fire, level max"),copy("12","Alpha, Hero, Omni fire, level 1"),copy("13","Twin, Omni fire, level 1")));check(summary.contains("2/3 copies"));check(summary.contains("1 distinct templates"));check(summary.contains("Not verified owned upgrades"));check(a.lookup("alpha").contains("BB: Fixture 1"));check(a.lookup("ALPHA").contains("BB: Fixture 3"));check(a.lookup("unknown").contains("No matching"));check(a.lookup("").contains("Enter"));check(a.lookup("alpha").contains("not actual SP"));
  try{a.add("1","duplicate");throw new AssertionError();}catch(IOException e){checks++;}try{a.add("99","unknown");throw new AssertionError();}catch(IOException e){checks++;}try{a.add("6",String.join("",Collections.nCopies(5001,"x")));throw new AssertionError();}catch(IOException e){checks++;}
  System.out.println(checks+"/"+checks+" R63 reference matching checks PASS");
 }
}

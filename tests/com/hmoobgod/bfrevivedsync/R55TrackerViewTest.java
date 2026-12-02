package com.hmoobgod.bfrevivedsync;
public final class R55TrackerViewTest {
 public static void main(String[] args){
  String id="example_Test_Tracker_123456";
  if(!TrackerTarget.managedRosterUrl(id).equals("https://docs.google.com/spreadsheets/d/"+id+"/edit#gid=2055"))throw new AssertionError();
  int n=1;for(String bad:new String[]{null,"","short"," https://docs.google.com/spreadsheets/d/"+id,"https://evil.test/"+id,id+"#gid=1",id+"/edit",id+"?token=bad",id+"\n"}){try{TrackerTarget.managedRosterUrl(bad);throw new AssertionError("bad ID accepted");}catch(IllegalArgumentException expected){n++;}}
  System.out.println(n+"/"+n+" R55 tracker view checks PASS");
 }
}

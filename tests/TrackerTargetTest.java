package com.hmoobgod.bfrevivedsync;
public final class TrackerTargetTest {
 static int n;static final String ID="synthetic_test_tracker_001";
 static void ok(String s){if(!ID.equals(TrackerTarget.parse(s)))throw new AssertionError(s);n++;}
 static void bad(String s){try{TrackerTarget.parse(s);}catch(IllegalArgumentException e){n++;return;}throw new AssertionError(s);}
 public static void main(String[]args){ok(ID);ok(" "+ID+" ");ok("https://docs.google.com/spreadsheets/d/"+ID+"/edit#gid=2007");ok("https://docs.google.com/spreadsheets/d/"+ID+"/edit?usp=sharing");bad(null);bad("abc");bad("http://docs.google.com/spreadsheets/d/"+ID);bad("https://docs.google.com.evil.test/spreadsheets/d/"+ID);bad("https://docs.google.com/spreadsheets/d/"+ID+"/export");bad("https://docs.google.com@evil.test/spreadsheets/d/"+ID);System.out.println(n+"/10 tracker target checks PASS");}
}

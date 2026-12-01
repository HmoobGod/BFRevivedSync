package com.hmoobgod.bfrevivedsync;
public final class R48UnitBrowseTest {
 static int n;static void check(boolean b){if(!b)throw new AssertionError("check "+n);n++;}
 public static void main(String[] args){
  UnitBrowseSession s=new UnitBrowseSession();check(!s.available());check(!s.claim());check(!s.beginSweep());check(!s.cancelPending());
  s.enable();check(s.available());check(s.claim());check(!s.available());check(s.pending());check(!s.claim());check(s.beginSweep());check(!s.pending());check(!s.beginSweep());check(!s.available());
  s.disable();check(!s.available());check(!s.pending());s.enable();check(s.claim());check(s.cancelPending());check(!s.pending());check(!s.beginSweep());check(!s.claim());check(!s.cancelPending());
  s.enable();check(s.claim());s.disable();check(!s.beginSweep());check(!s.claim());s.enable();check(s.available());
  check(UnitBrowseSession.manifest(35,35,35,0));check(UnitBrowseSession.manifest(2500,2500,2500,0));check(!UnitBrowseSession.manifest(0,0,0,0));check(!UnitBrowseSession.manifest(2501,2501,2501,0));check(!UnitBrowseSession.manifest(35,34,35,0));check(!UnitBrowseSession.manifest(35,35,34,0));check(!UnitBrowseSession.manifest(35,35,35,1));check(!UnitBrowseSession.manifest(-1,-1,-1,0));
  System.out.println(n+"/"+n+" R48 foreground unit browse admission checks PASS");
 }
}

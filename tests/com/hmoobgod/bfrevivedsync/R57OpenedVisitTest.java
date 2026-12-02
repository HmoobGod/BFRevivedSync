package com.hmoobgod.bfrevivedsync;
public final class R57OpenedVisitTest {
 static int n;static void check(boolean b){if(!b)throw new AssertionError("check "+(n+1));n++;}
 public static void main(String[] args){
  R57OpenedVisit v=new R57OpenedVisit();String a="https://bfrevive.net/my-summoner/squads/1?kind=raid",b="https://bfrevive.net/my-summoner/units/123",c="https://bfrevive.net/my-summoner/items";
  check(!v.claim(a,1,1));v.observe(a,1,1);check(!v.claim(a,2,1));check(!v.claim(a,1,2));check(!v.claim(b,1,1));check(v.claim(a,1,1));check(!v.claim(a,1,1));v.observe(a,1,1);check(!v.claim(a,1,1));v.observe(b,1,1);check(v.claim(b,1,1));v.observe(c,1,1);check(!v.claim(c,1,1));v.observe(a,1,1);check(v.claim(a,1,1));v.observe(a,2,1);check(v.claim(a,2,1));v.observe(a,2,2);check(v.claim(a,2,2));v.observe(a+"#x",2,2);check(!v.claim(a+"#x",2,2));System.out.println("R57 visit gate: "+n+"/"+n+" PASS");
 }
}

package com.hmoobgod.bfrevivedsync;
import java.util.*;
import java.io.*;
public final class R58SphereEvidenceTest {
 static int n;
 static void ok(boolean b){if(!b)throw new AssertionError("check "+(n+1));n++;}
 interface Work{void run()throws Exception;}
 static void rejects(Work f)throws Exception{try{f.run();throw new AssertionError("accepted invalid");}catch(IOException e){n++;}}
 static Map<String,String> row(String...a){Map<String,String> m=new TreeMap<>();for(int i=0;i<a.length;i+=2)m.put(a[i],a[i+1]);return m;}
 static List<Map<String,String>> worn(String id){return Arrays.asList(row("name","Test Sphere","rarity","7","sphere_evidence","rendered_wearer_links","sphere_held_count","2","sphere_worn_count","1","sphere_free_count","1"),row("name","Test Sphere","wearer_copy_id",id));}
 static List<Map<String,String>> none(){return Collections.singletonList(row("name","Test Sphere","rarity","7","sphere_evidence","explicit_no_wear","sphere_held_count","2"));}
 static ProvisionalCategorySnapshot make(List<Map<String,String>> rows,long at)throws Exception{return R58SphereEvidence.create("https://bfrevive.net/my-summoner/items","Sphere wearers: Test Sphere",rows,at);}
 public static void main(String[] args)throws Exception{
  ProvisionalCategorySnapshot a=make(worn("123"),100),b=make(none(),200),c=make(worn("123"),300);
  ok(a.openedEvidence()&&a.records==2);ok(b.openedEvidence()&&b.records==1);
  ok(a.rows().stream().anyMatch(r->"wearer_copy_id".equals(r.get(7))&&"123".equals(r.get(8))));
  ok(b.rows().stream().noneMatch(r->"wearer_copy_id".equals(r.get(7))||"sphere_worn_count".equals(r.get(7))));
  Map<String,ProvisionalCategorySnapshot> m=AutomaticCategoryCapture.stageCurrent(a,Collections.emptyMap());
  ok(m.size()==1);m=AutomaticCategoryCapture.stageCurrent(make(worn("123"),150),m);ok(m.size()==1);m=AutomaticCategoryCapture.stageCurrent(b,m);ok(m.size()==2);m=AutomaticCategoryCapture.stageCurrent(c,m);ok(m.size()==3);
  byte[] bytes=CategoryDraftArchive.encode(m.values());Map<String,ProvisionalCategorySnapshot> restored=CategoryDraftArchive.decode(bytes);ok(restored.size()==3);ok(R56OpenedUpload.select(c,restored.values()).rows().get(0).get(0).equals(c.rows().get(0).get(0)));
  rejects(()->R58SphereEvidence.create("https://example.com/my-summoner/items","Sphere wearers: Test Sphere",worn("123"),100));
  rejects(()->make(worn("https://bad"),100));
  rejects(()->ProvisionalCategorySnapshot.createTab("SPHERES","Spheres 2",false,100,worn("123")));
  rejects(()->{List<Map<String,String>> r=new ArrayList<>(worn("123"));r.add(r.get(1));make(r,100);});
  rejects(()->{List<Map<String,String>> r=new ArrayList<>(worn("123"));r.get(0).put("sphere_free_count","2");make(r,100);});
  rejects(()->{List<Map<String,String>> r=new ArrayList<>(worn("123"));r.get(0).put("sphere_evidence","explicit_no_wear");make(r,100);});
  rejects(()->{List<Map<String,String>> r=new ArrayList<>(worn("123"));r.get(1).put("name","Other");make(r,100);});
  System.out.println(n+"/"+n+" R58 sphere evidence checks PASS");
 }
}

package com.hmoobgod.bfrevivedsync;
import java.util.*;
public final class AutomaticCategoryCaptureTest {
 static int n;static void check(boolean ok){if(!ok)throw new AssertionError("check "+n);n++;}
 static List<String> cats=Arrays.asList("ITEMS","SPHERES"),tabs=Arrays.asList("Usable 10","Materials 24","Spheres 32","Evolution 6");
 static String cat(int hint,int count){return AutomaticCategoryCapture.selectedCategory(cats,tabs,hint,count);}
 static ProvisionalCategorySnapshot materials(long at,String quantity)throws Exception{
  Map<String,String> row=new LinkedHashMap<>();row.put("name","Fixture material");row.put("quantity",quantity);
  return ProvisionalCategorySnapshot.createObservedTab("ITEMS","Materials 24",false,at,Collections.singletonList(row),1,true);
 }
 public static void main(String[] args)throws Exception{
  check("ITEMS".equals(cat(0,1)));check("ITEMS".equals(cat(1,1)));check("SPHERES".equals(cat(2,1)));check("ITEMS".equals(cat(3,1)));
  check(cat(1,0)==null);check(cat(1,2)==null);check(cat(-1,1)==null);check(cat(4,1)==null);
  check(AutomaticCategoryCapture.selectedCategory(Collections.singletonList("SPHERES"),tabs,1,1)==null);
  check(AutomaticCategoryCapture.selectedCategory(Collections.singletonList("ITEMS"),tabs,2,1)==null);
  check(AutomaticCategoryCapture.selectedCategory(cats,Arrays.asList("Materials 24","Materials 24"),0,1)==null);
  check(AutomaticCategoryCapture.selectedCategory(cats,Arrays.asList("Materials 24","Squads 4"),1,1)==null);
  check(AutomaticCategoryCapture.selectedCategory(cats,Arrays.asList("Materials 24","Materials 9999999"),1,1)==null);
  check(AutomaticCategoryCapture.selectedCategory(Arrays.asList("ITEMS","ITEMS"),tabs,1,1)==null);
  check(AutomaticCategoryCapture.selectedCategory(Arrays.asList("ITEMS","ACCOUNT"),tabs,1,1)==null);
  Map<String,ProvisionalCategorySnapshot> empty=new LinkedHashMap<>();
  Map<String,ProvisionalCategorySnapshot> first=AutomaticCategoryCapture.stage(materials(100,"5"),empty);
  check(empty.isEmpty());check(first.size()==1);
  byte[] saved=CategoryDraftArchive.encode(first.values());
  Map<String,ProvisionalCategorySnapshot> same=AutomaticCategoryCapture.stage(materials(200,"5"),first);
  check(first.equals(same));check(Arrays.equals(saved,CategoryDraftArchive.encode(same.values())));
  Map<String,ProvisionalCategorySnapshot> changed=AutomaticCategoryCapture.stage(materials(300,"6"),same);
  check(changed.size()==2);check(same.size()==1);check(changed.values().stream().anyMatch(s->s.rows().stream().anyMatch(r->r.get(7).equals("quantity")&&r.get(8).equals("6"))));
  Map<String,ProvisionalCategorySnapshot> restored=CategoryDraftArchive.decode(CategoryDraftArchive.encode(changed.values()));
  check(restored.size()==2);check(Arrays.equals(CategoryDraftArchive.encode(changed.values()),CategoryDraftArchive.encode(restored.values())));
  ProvisionalSyncTest.Fake remote=new ProvisionalSyncTest.Fake();SheetsWriter writer=new SheetsWriter(remote);
  check(writer.publishProvisionalGrouped(new ArrayList<>(first.values())).values().stream().allMatch("WRITTEN"::equals));int writes=remote.writes;
  check(writer.publishProvisionalGrouped(new ArrayList<>(same.values())).values().stream().allMatch("ALREADY_PRESENT"::equals));check(remote.writes==writes);
  Map<String,String> outcomes=writer.publishProvisionalGrouped(new ArrayList<>(changed.values()));check(outcomes.containsValue("WRITTEN")&&outcomes.containsValue("ALREADY_PRESENT"));check(remote.writes==writes+1);
  Map<String,String> account=new LinkedHashMap<>();account.put("level","10");
  ProvisionalCategorySnapshot ac=ProvisionalCategorySnapshot.create("ACCOUNT",100,Collections.singletonList(account));
  Map<String,ProvisionalCategorySnapshot> accounts=AutomaticCategoryCapture.stage(ac,empty);account.put("level","11");
  try{AutomaticCategoryCapture.stage(ProvisionalCategorySnapshot.create("ACCOUNT",200,Collections.singletonList(account)),accounts);throw new AssertionError("changed unkeyed draft");}catch(java.io.IOException expected){n++;}
  check(accounts.values().iterator().next().rows().stream().anyMatch(r->r.get(7).equals("level")&&r.get(8).equals("10")));
  System.out.println(n+"/"+n+" automatic category capture checks PASS");
 }
}

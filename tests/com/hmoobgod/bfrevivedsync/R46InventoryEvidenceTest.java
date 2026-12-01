package com.hmoobgod.bfrevivedsync;
import java.util.*;import java.io.*;
public final class R46InventoryEvidenceTest {
 static int n;static void check(boolean ok){if(!ok)throw new AssertionError("check "+n);n++;}
 static Map<String,String> map(String... values){Map<String,String> r=new LinkedHashMap<>();for(int i=0;i<values.length;i+=2)r.put(values[i],values[i+1]);return r;}
 static ProvisionalCategorySnapshot account(long at,String energy)throws IOException{return ProvisionalCategorySnapshot.create("ACCOUNT",at,Collections.singletonList(map("energy",energy)));}
 static ProvisionalCategorySnapshot item(long at,String quantity)throws IOException{return ProvisionalCategorySnapshot.createObservedTab("ITEMS","Materials 1",false,at,Collections.singletonList(map("name","Fixture","quantity",quantity)),1,true);}
 static Map<String,ProvisionalCategorySnapshot> stage(Map<String,ProvisionalCategorySnapshot> m,ProvisionalCategorySnapshot s)throws IOException{return AutomaticCategoryCapture.stageCurrent(s,m);}
 public static void main(String[] args)throws Exception{
  Map<String,Map<String,String>> catalog=new LinkedHashMap<>();catalog.put("/items/spheres/",PublicItemCatalog.validate("/items/spheres/",map("44704","Schism Orb Sphere")));
  Map<String,String> link=map("catalog_item_id","44704","catalog_match_source",PublicItemCatalog.LINK);
  Map<String,String> resolved=PublicItemCatalog.resolveVisibleLink("SPHERES",link,catalog);
  check(resolved.get("catalog_label").equals("Schism Orb Sphere"));check(link.size()==2);check(!resolved.containsKey("name"));check(!resolved.containsKey("quantity"));check(resolved.get("catalog_match_source").equals(PublicItemCatalog.LINK));
  ProvisionalCategorySnapshot s=ProvisionalCategorySnapshot.createObservedTab("SPHERES","Spheres 1",false,100,Collections.singletonList(resolved),1,true);
  check(s.records==1);check(s.rows().stream().anyMatch(r->r.get(7).equals("catalog_label")&&r.get(8).equals("Schism Orb Sphere")));check(ProvisionalCategorySnapshot.decode(s.payload()).rows().equals(s.rows()));
  check(PublicItemCatalog.resolveVisibleLink("ITEMS",link,catalog)==link);
  check(PublicItemCatalog.resolveVisibleLink("SPHERES",link,Collections.emptyMap())==link);
  Map<String,String> name=new LinkedHashMap<>(link);name.put("name","Schism Orb");check(PublicItemCatalog.resolveVisibleLink("SPHERES",name,catalog).containsKey("catalog_label"));name.put("name","Different sphere");check(PublicItemCatalog.resolveVisibleLink("SPHERES",name,catalog)==name);
  Map<String,String> label=new LinkedHashMap<>(link);label.put("rendered_entry_label","Schism Orb");Map<String,String> rl=PublicItemCatalog.resolveVisibleLink("SPHERES",label,catalog);check(rl.size()==4);check(ProvisionalCategorySnapshot.createObservedTab("SPHERES","Spheres 1",false,100,Collections.singletonList(rl),1,true).records==1);
  catalog.put("/items/ls-spheres/",PublicItemCatalog.validate("/items/ls-spheres/",map("44704","Different LS Sphere")));check(PublicItemCatalog.resolveVisibleLink("SPHERES",link,catalog)==link);catalog.remove("/items/ls-spheres/");
  catalog.put("/items/materials/",PublicItemCatalog.validate("/items/materials/",map("44704","Different Material")));check(PublicItemCatalog.resolveVisibleLink("SPHERES",link,catalog)==link);
  ProvisionalCategorySnapshot old=ProvisionalCategorySnapshot.createTileTab("SPHERES","Spheres 1",false,100,Collections.singletonList(link),1);check(Arrays.equals(old.payload(),ProvisionalCategorySnapshot.decode(old.payload()).payload()));
  ProvisionalCategorySnapshot a=account(100,"10"),b=account(200,"11"),c=account(300,"10");Map<String,ProvisionalCategorySnapshot> first=stage(Collections.emptyMap(),a),second=stage(first,b),third=stage(second,c);
  check(first.size()==1);check(second.size()==2);check(third.size()==3);check(third.values().stream().anyMatch(x->x.rows().equals(c.rows())));check(stage(third,account(400,"10")).equals(third));check(stage(third,account(400,"11")).size()==4);
  byte[] archive=CategoryDraftArchive.encode(third.values());Map<String,ProvisionalCategorySnapshot> restored=CategoryDraftArchive.decode(archive);check(restored.size()==3);check(Arrays.equals(archive,CategoryDraftArchive.encode(restored.values())));check(stage(restored,account(400,"10")).equals(restored));check(stage(restored,account(400,"11")).size()==4);check(restored.get("ACCOUNT").rows().equals(a.rows()));
  try{stage(restored,account(299,"12"));throw new AssertionError("older");}catch(IOException expected){n++;}
  try{stage(restored,account(300,"12"));throw new AssertionError("same time");}catch(IOException expected){n++;}
  try{item(300,"1").retainAccountRecurrence();throw new AssertionError("item recurrence");}catch(IOException expected){n++;}
  Map<String,ProvisionalCategorySnapshot> views=stage(stage(Collections.emptyMap(),item(100,"1")),item(200,"2"));check(stage(views,item(300,"1")).equals(views));
  ProvisionalSyncTest.Fake fake=new ProvisionalSyncTest.Fake();SheetsWriter w=new SheetsWriter(fake);List<ProvisionalCategorySnapshot> reverse=new ArrayList<>(restored.values());reverse.sort(Comparator.comparingLong(ProvisionalCategorySnapshot::observedAt).reversed());
  check(w.publishProvisionalGrouped(reverse).values().stream().allMatch("WRITTEN"::equals));List<String> times=new ArrayList<>();for(List<String> row:fake.cells)if(row.get(11).equals("PROVISIONAL_SNAPSHOT"))times.add(row.get(3));check(times.equals(Arrays.asList("100","200","300")));int writes=fake.writes;check(w.publishProvisionalGrouped(reverse).values().stream().allMatch("ALREADY_PRESENT"::equals));check(fake.writes==writes);check(w.publishProvisionalGrouped(new ArrayList<>(stage(restored,account(400,"11")).values())).containsValue("WRITTEN"));check(fake.writes==writes+1);check(fake.cells.stream().anyMatch(row->row.get(3).equals("400")));
  Set<String> visited=new HashSet<>();CategorySweepScope visit=CategorySweepScope.begin(item(500,"1"),"parser",false);
  check(visit.claimBrowseVisit(visited));check(!visit.claimBrowseVisit(visited));check(!CategorySweepScope.begin(item(600,"2"),"other parser",false).claimBrowseVisit(visited));
  for(int i=0;i<31;i++){ProvisionalCategorySnapshot view=ProvisionalCategorySnapshot.createTab("ITEMS","Fixture "+i,false,100,Collections.singletonList(map("name","Fixture")));check(CategorySweepScope.begin(view,"parser",false).claimBrowseVisit(visited));}
  check(visited.size()==32);check(!CategorySweepScope.begin(ProvisionalCategorySnapshot.createTab("SQUADS","Normal",false,100,Collections.singletonList(map("name","Fixture"))),"parser",false).claimBrowseVisit(visited));visited.clear();check(visit.claimBrowseVisit(visited));
  System.out.println(n+"/"+n+" R46 catalog identity, chronological publication and browse sweep checks PASS");
 }
}

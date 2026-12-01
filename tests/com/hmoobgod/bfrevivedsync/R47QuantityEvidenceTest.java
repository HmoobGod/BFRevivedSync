package com.hmoobgod.bfrevivedsync;
import java.util.*;import java.io.*;
public final class R47QuantityEvidenceTest {
 static int n;static void check(boolean b){if(!b)throw new AssertionError("check "+n);n++;}
 static Map<String,String> map(String... kv){Map<String,String> m=new LinkedHashMap<>();for(int i=0;i<kv.length;i+=2)m.put(kv[i],kv[i+1]);return m;}
 static Map<String,String> owned(String name,String qty){return map("name",name,"quantity",qty,"quantity_source","VISIBLE_OWNED_LABEL");}
 @SafeVarargs static ProvisionalCategorySnapshot snap(String cat,String tab,long at,Map<String,String>... rows)throws IOException{return ProvisionalCategorySnapshot.createObservedTab(cat,tab,false,at,Arrays.asList(rows),rows.length,true);}
 static Map<String,ProvisionalCategorySnapshot> stage(Map<String,ProvisionalCategorySnapshot> p,ProvisionalCategorySnapshot c)throws IOException{return AutomaticCategoryCapture.stageCurrent(c,p);}
 public static void main(String[] args)throws Exception{
  ProvisionalCategorySnapshot a=snap("ITEMS","Materials 55",100,owned("Grass","10")),b=snap("ITEMS","Materials 55",200,owned("Grass","11")),c=snap("ITEMS","Materials 55",300,owned("Grass","10"));
  Map<String,ProvisionalCategorySnapshot> m=stage(Collections.emptyMap(),a);m=stage(m,b);m=stage(m,c);check(m.size()==3);check(QuantityEvidence.latest(m.values()).values().iterator().next().value.equals("10"));check(QuantityEvidence.latest(m.values()).values().iterator().next().at==300);
  byte[] bytes=CategoryDraftArchive.encode(m.values());Map<String,ProvisionalCategorySnapshot> restored=CategoryDraftArchive.decode(bytes);check(Arrays.equals(bytes,CategoryDraftArchive.encode(restored.values())));check(restored.size()==3);check(stage(restored,snap("ITEMS","Materials 55",400,owned("Grass","10"))).equals(restored));check(stage(restored,snap("ITEMS","Materials 55",250,owned("Grass","11"))).equals(restored));check(stage(restored,snap("ITEMS","Materials 55",400,owned("Grass","11"))).size()==4);
  check(QuantityEvidence.window(snap("ITEMS","Materials 55",400,map("name","Grass","quantity","9"))).isEmpty());check(QuantityEvidence.window(snap("ITEMS","Materials 55",400,map("rendered_entry_label","1 worn"))).isEmpty());
  check(QuantityEvidence.latest(Arrays.asList(a,snap("ITEMS","Materials 56",400,owned("Grass","1,000")))).values().iterator().next().value.equals("1000"));
  check(QuantityEvidence.latest(Arrays.asList(a,snap("ITEMS","Usable 1",400,owned("Grass","2")))).size()==2);
  check(QuantityEvidence.latest(Arrays.asList(a,snap("ITEMS","Materials 55",100,owned("Grass","12")))).values().iterator().next().ambiguous);
  check(QuantityEvidence.window(snap("ITEMS","Materials 55",400,owned("Grass","10"),owned("Grass","10"))).values().iterator().next().ambiguous);
  check(QuantityEvidence.window(snap("ITEMS","Materials 55",400,owned("Grass","10"),map("name","Grass"))).values().iterator().next().ambiguous);
  Map<String,String> id=owned("Grass","8");id.put("catalog_item_id","123");id.put("catalog_match_source",PublicItemCatalog.LINK);check(QuantityEvidence.latest(Arrays.asList(a,snap("ITEMS","Materials 55",400,id))).size()==2);
  check(QuantityEvidence.latest(Arrays.asList(a,snap("ITEMS","Materials 55",400,owned("Other","1")))).size()==2);
  ProvisionalCategorySnapshot held=snap("SPHERES","Detail fixture",500,map("name","Sword","rarity","2★","held_quantity","4","catalog_item_id","456","catalog_match_source",PublicItemCatalog.LINK));check(QuantityEvidence.window(held).keySet().iterator().next().endsWith("Held"));
  check(QuantityEvidence.summary(restored.values()).contains("1 candidate fields"));check(QuantityEvidence.review(restored.values()).contains("Grass / Owned: 10"));
  ProvisionalSyncTest.Fake fake=new ProvisionalSyncTest.Fake();SheetsWriter w=new SheetsWriter(fake);check(w.publishProvisionalGrouped(new ArrayList<>(restored.values())).values().stream().allMatch("WRITTEN"::equals));int writes=fake.writes;check(w.publishProvisionalGrouped(new ArrayList<>(restored.values())).values().stream().allMatch("ALREADY_PRESENT"::equals));check(fake.writes==writes);check(fake.cells.stream().filter(r->r.get(11).equals("PROVISIONAL_SNAPSHOT")).count()==3);
  try{a.retainQuantityRecurrence().retainQuantityRecurrence();throw new AssertionError();}catch(IOException ok){n++;}
  System.out.println(n+"/"+n+" R47 quantity recurrence and reconciliation checks PASS");
 }
}

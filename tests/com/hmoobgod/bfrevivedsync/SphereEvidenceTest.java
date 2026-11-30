package com.hmoobgod.bfrevivedsync;
import java.io.*;import java.util.*;
public final class SphereEvidenceTest {
 static int n;static void check(boolean b){if(!b)throw new AssertionError(n);n++;}
 static Map<String,String> map(String... kv){Map<String,String> m=new LinkedHashMap<>();for(int i=0;i<kv.length;i+=2)m.put(kv[i],kv[i+1]);return m;}
 static ProvisionalCategorySnapshot create(String cat,String tab,List<Map<String,String>> rows,int visible)throws IOException{return ProvisionalCategorySnapshot.createObservedTab(cat,tab,false,123,rows,visible,true);}
 static boolean has(ProvisionalCategorySnapshot s,String k,String v){return s.rows().stream().anyMatch(r->r.get(7).equals(k)&&r.get(8).equals(v));}
 static void rejects(String cat,Map<String,String> row){try{create(cat,"Detail fixture",Collections.singletonList(row),1);throw new AssertionError(n);}catch(IOException expected){n++;}}
 public static void main(String[] args)throws Exception{
  List<Map<String,String>> rows=new ArrayList<>();for(int i=0;i<18;i++)rows.add(map("name","Fixture "+i,"quantity","2","quantity_source","VISIBLE_OWNED_LABEL"));for(int i=0;i<6;i++)rows.add(map("rendered_entry_label","1 worn"));
  ProvisionalCategorySnapshot s=create("SPHERES","Spheres 32",rows,24);check(s.records==24);check(s.identifiedRows==18);check(s.displayedTabCount==32);check(has(s,"structured_identity_candidates","18"));check(has(s,"unidentified_readable_rows","6"));check(has(s,"displayed_tab_count_hint","32"));check(has(s,"unresolved_visible_rows","0"));check(s.draftKey().endsWith("structured partial rows"));check(s.rows().stream().allMatch(r->r.get(4).equals("PROVISIONAL_PARTIAL")));check(Arrays.equals(s.payload(),ProvisionalCategorySnapshot.decode(s.payload()).payload()));
  ProvisionalCategorySnapshot old=ProvisionalCategorySnapshot.createTileTab("SPHERES","Spheres 32",false,123,Collections.singletonList(map("name","Fixture, 2 owned")),1);check(!old.draftKey().equals(s.draftKey()));check(Arrays.equals(old.payload(),ProvisionalCategorySnapshot.decode(old.payload()).payload()));check(CategoryDraftArchive.decode(CategoryDraftArchive.encode(Arrays.asList(old,s))).size()==2);
  Map<String,String> detail=map("name","Fixture Sword","rarity","2★","held_quantity","2","sphere_effect","Boosts Atk by 30%","worn_status","NO_UNIT_WEARS_IT_DISPLAYED");ProvisionalCategorySnapshot d=create("SPHERES","Detail fixture",Collections.singletonList(detail),1);check(has(d,"held_quantity","2"));check(!has(d,"quantity","2"));check(has(d,"worn_status","NO_UNIT_WEARS_IT_DISPLAYED"));check(has(d,"sphere_effect","Boosts Atk by 30%"));check(d.displayedTabCount==-1);check(d.identifiedRows==1);check(Arrays.equals(d.payload(),ProvisionalCategorySnapshot.decode(d.payload()).payload()));
  rejects("ITEMS",detail);rejects("SPHERES",map("name","Fixture","held_quantity","2"));rejects("SPHERES",map("name","Fixture","rarity","2★","held_quantity","x"));rejects("SPHERES",map("name","Fixture","worn_status","NO_UNIT_WEARS_IT_DISPLAYED"));rejects("SPHERES",map("name","Fixture","quantity_source","VISIBLE_OWNED_LABEL"));rejects("SPHERES",map("name","Fixture","quantity","2","quantity_source","GUESS"));rejects("SPHERES",map("rendered_entry_label","1 worn","quantity","1"));
  System.out.println(n+"/"+n+" R29 structured sphere evidence checks PASS");
 }
}

package com.hmoobgod.bfrevivedsync;
import java.io.*;import java.util.*;
public final class R69SphereCardsTest{
 static int n;
 static void ok(boolean b){if(!b)throw new AssertionError("check "+n);n++;}
 static Map<String,String> row(){Map<String,String> r=new TreeMap<>();String[] a={"name","Fixture","typing","Anima","detail_copy_id","123","detail_rarity","Omni","hp","100","atk","20","def","30","rec","40","sp","120/120","sp_enhancements_picked","5","sp_unspent","0","sphere_layout_scope","RATED_UNIT_DISPLAYED_CARDS","sphere_displayed_slots","2","sphere_empty_slots","0","equipped_sphere_names","Fixture Sphere; Other Sphere"};for(int i=0;i<a.length;i+=2)r.put(a[i],a[i+1]);return r;}
 static ProvisionalCategorySnapshot make(Map<String,String> r)throws IOException{return R54OpenedEvidence.create("https://bfrevive.net/my-summoner/units/123","UNIT_DETAILS","Unit copy 123",Collections.singletonList(r),100);}
 static void bad(String k,String v)throws Exception{Map<String,String> r=row();if(v==null)r.remove(k);else r.put(k,v);try{make(r);throw new AssertionError(k);}catch(IOException e){n++;}}
 public static void main(String[] args)throws Exception{
  ProvisionalCategorySnapshot s=make(row());ok(ProvisionalCategorySnapshot.decode(s.payload()).rows().equals(s.rows()));ok(CategoryDraftArchive.decode(CategoryDraftArchive.encode(Collections.singletonList(s))).values().iterator().next().rows().equals(s.rows()));
  Map<String,String> r=row();r.remove("equipped_sphere_names");r.put("sphere_empty_slots","2");ok(make(r).rows().stream().noneMatch(x->x.get(7).equals("equipped_sphere_names")));
  r.put("sphere_empty_slots","1");r.put("equipped_sphere_names","Fixture Sphere");ok(make(r).rows().stream().anyMatch(x->x.get(7).equals("sphere_empty_slots")&&x.get(8).equals("1")));
  r=row();r.put("equipped_sphere_names","Fixture Sphere; Fixture Sphere");ok(make(r)!=null);
  bad("sphere_layout_scope",null);bad("sphere_layout_scope","COMPLETE");bad("sphere_displayed_slots","3");bad("sphere_displayed_slots",null);bad("sphere_empty_slots","1");bad("sphere_empty_slots","3");bad("sphere_empty_slots",null);bad("equipped_sphere_names",null);bad("equipped_sphere_names","Fixture Sphere; Empty slot");bad("equipped_sphere_names","Fixture Sphere; Recommended sphere");bad("equipped_sphere_names","Fixture Sphere; https://example.com");bad("sp_enhancements_picked",null);bad("detail_rarity",null);bad("detail_copy_id","999");
  r=row();r.keySet().removeAll(R69SphereCards.keys());ok(make(r)!=null);
  System.out.println(n+"/"+n+" R69 displayed sphere card checks PASS");
 }
}

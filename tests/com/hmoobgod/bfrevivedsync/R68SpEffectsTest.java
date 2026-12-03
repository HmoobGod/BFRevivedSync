package com.hmoobgod.bfrevivedsync;
import java.util.*;import java.io.*;
public final class R68SpEffectsTest{
 static int n;
 static void ok(boolean b){if(!b)throw new AssertionError("check "+n);n++;}
 static Map<String,String> row(){Map<String,String> r=new TreeMap<>();String[] a={"name","Fixture","typing","Anima","detail_copy_id","123","detail_rarity","Omni","hp","100","atk","20","def","30","rec","40","sp","120/120","sp_enhancements_picked","1","sp_unspent","0","sp_effect_scope","DISPLAYED_SQUAD_EFFECTS_ONLY","sp_effect_01","Raises max HP of all allies by 35% (15 SP; added to BB)","sp_effect_02","Stealth (self only; SP option 123456 (20 SP); added to BB)"};for(int i=0;i<a.length;i+=2)r.put(a[i],a[i+1]);return r;}
 static ProvisionalCategorySnapshot make(Map<String,String> r)throws IOException{return R54OpenedEvidence.create("https://bfrevive.net/my-summoner/units/123","UNIT_DETAILS","Unit copy 123",Collections.singletonList(r),100);}
 static void bad(String k,String v)throws Exception{Map<String,String> r=row();if(v==null)r.remove(k);else r.put(k,v);try{make(r);throw new AssertionError(k);}catch(IOException e){n++;}}
 public static void main(String[] args)throws Exception{
  ProvisionalCategorySnapshot s=make(row());ok(s.rows().stream().anyMatch(r->r.get(7).equals("sp_effect_02")));ok(s.rows().stream().allMatch(r->r.get(4).equals("PROVISIONAL_PARTIAL")));ok(ProvisionalCategorySnapshot.decode(s.payload()).rows().equals(s.rows()));ok(CategoryDraftArchive.decode(CategoryDraftArchive.encode(Collections.singletonList(s))).values().iterator().next().rows().equals(s.rows()));
  bad("sp_effect_scope",null);bad("sp_effect_scope","COMPLETE");bad("sp_effect_01",null);bad("sp_effect_02",row().get("sp_effect_01"));bad("sp_effect_17","Effect (15 SP; added to BB)");bad("sp_effect_04","Effect (15 SP; added to BB)");bad("sp_effect_01","Generic advice");bad("sp_effect_01","See https://example.com (15 SP; added to BB)");bad("sp_effect_01","Effect (0 SP; added to BB)");bad("sp_effect_01","Effect (15 SP; added to LS)");bad("sp_enhancements_picked","0");bad("sp","0/120");bad("sp_unspent",null);bad("detail_rarity",null);bad("detail_copy_id","999");
  Map<String,String> old=row();old.keySet().removeAll(R68SpEffects.keys());ok(make(old).rows().size()<s.rows().size());
  System.out.println(n+"/"+n+" R68 selected effect checks PASS");
 }
}

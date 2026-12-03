package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
/** Explicit owned-state fields from the detail page. Historical schemas remain readable. */
final class R64OwnedDetailFields {
 static boolean key(String k){return Arrays.asList("sp_enhancements_picked","sp_unspent","sbb_unlock_status","level_status").contains(k);}
 static boolean validField(String k,String v){
  if(v==null)return false;
  switch(k){case "sp_enhancements_picked":return v.matches("[0-9]{1,3}");case "sp_unspent":return v.matches("[0-9]{1,4}");case "sbb_unlock_status":return v.equals("NOT_UNLOCKED_DISPLAYED");case "level_status":return v.equals("MAX_DISPLAYED");default:return false;}
 }
 static void validate(String cat,String tab,List<Map<String,String>> rows)throws IOException{
  boolean active=rows!=null&&rows.stream().anyMatch(r->r!=null&&r.keySet().stream().anyMatch(R64OwnedDetailFields::key));if(!active)return;
  if(!"UNIT_DETAILS".equals(cat)||tab==null||!tab.matches("Unit copy [0-9]{1,32}")||rows.size()!=1)throw new IOException("R64 detail scope");
  Map<String,String> r=rows.get(0);if(!tab.equals("Unit copy "+r.get("detail_copy_id"))||!r.keySet().containsAll(Arrays.asList("name","typing","hp","atk","def","rec")))throw new IOException("R64 detail identity");
  boolean picked=r.containsKey("sp_enhancements_picked"),unspent=r.containsKey("sp_unspent");
  if(picked||unspent){String sp=r.get("sp");if(!picked||!unspent||!"Omni".equals(r.get("detail_rarity"))||sp==null||!sp.matches("[0-9]{1,4}/[0-9]{1,4}"))throw new IOException("R64 SP scope");String[] n=sp.split("/");if(Integer.parseInt(n[0])>Integer.parseInt(n[1]))throw new IOException("R64 SP total");}
  if(r.containsKey("sbb_unlock_status")&&r.containsKey("sbb_level"))throw new IOException("R64 SBB conflict");
  if(r.containsKey("level_status")&&(!"10".equals(r.get("bb_level"))||!"10".equals(r.get("sbb_level"))))throw new IOException("R64 max status scope");
 }
}

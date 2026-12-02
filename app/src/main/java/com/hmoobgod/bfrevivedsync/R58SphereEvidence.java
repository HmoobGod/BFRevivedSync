package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
/** Named dialog evidence; not a server equipment slot, item ID or verified account identity. */
final class R58SphereEvidence {
 static final String PREFIX="Sphere wearers: ";
 static boolean scope(String tab){return tab!=null&&tab.startsWith(PREFIX);}
 static boolean key(String key){return Arrays.asList("sphere_evidence","sphere_held_count","sphere_worn_count","sphere_free_count","wearer_copy_id").contains(key);}
 static boolean validField(String key,String v){
  if(v==null)return false;
  if("sphere_evidence".equals(key))return v.equals("explicit_no_wear")||v.equals("rendered_wearer_links");
  if("wearer_copy_id".equals(key))return v.matches("[0-9]{1,32}");
  return key(key)&&v.matches("[0-9]{1,12}");
 }
 private static long amount(Map<String,String> row,String key)throws IOException{
  String value=row.get(key);if(value==null||!value.matches("[0-9]{1,12}"))throw new IOException("SPHERE_COUNT");return Long.parseLong(value);
 }
 static void validate(String cat,String tab,List<Map<String,String>> rows)throws IOException{
  boolean newField=rows!=null&&rows.stream().anyMatch(r->r!=null&&r.keySet().stream().anyMatch(R58SphereEvidence::key));
  if(!scope(tab)&&!newField)return;
  if(!"SPHERES".equals(cat)||!scope(tab)||rows==null||rows.isEmpty()||rows.size()>65)throw new IOException("SPHERE_SCOPE");
  String name=tab.substring(PREFIX.length());if(name.length()>63||!PublicItemCatalog.label(name)||!name.equals(name.trim()))throw new IOException("SPHERE_NAME");
  Map<String,String> h=rows.get(0);
  if(h==null||!name.equals(h.get("name"))||!h.keySet().containsAll(Arrays.asList("name","rarity","sphere_evidence","sphere_held_count"))||!new HashSet<>(Arrays.asList("name","rarity","sphere_evidence","sphere_held_count","sphere_worn_count","sphere_free_count")).containsAll(h.keySet())||h.get("rarity")==null||!h.get("rarity").matches("[1-7]"))throw new IOException("SPHERE_HEADER");
  long held=amount(h,"sphere_held_count"),worn=h.containsKey("sphere_worn_count")?amount(h,"sphere_worn_count"):-1,free=h.containsKey("sphere_free_count")?amount(h,"sphere_free_count"):-1;
  if(worn>held||free>held||worn>=0&&free>=0&&worn+free!=held)throw new IOException("SPHERE_COUNT");
  String status=h.get("sphere_evidence");int n=rows.size()-1;
  if("explicit_no_wear".equals(status)){if(n!=0||worn>0)throw new IOException("WEARER_CONFLICT");}
  else if("rendered_wearer_links".equals(status)){if(n<1||worn<n)throw new IOException("WEARER_COUNT");}
  else throw new IOException("SPHERE_STATUS");
  String previous="";for(Map<String,String> r:rows.subList(1,rows.size())){
   if(r==null||r.size()!=2||!name.equals(r.get("name"))||!validField("wearer_copy_id",r.get("wearer_copy_id"))||previous.compareTo(r.get("wearer_copy_id"))>=0)throw new IOException("WEARER_LINK");
   previous=r.get("wearer_copy_id");
  }
 }
 static ProvisionalCategorySnapshot create(String url,String tab,List<Map<String,String>> rows,long at)throws IOException{
  if(url==null||!url.matches("https://bfrevive\\.net/my-summoner/items/?")||!scope(tab))throw new IOException("SPHERE_ROUTE");
  validate("SPHERES",tab,rows);return ProvisionalCategorySnapshot.createTab("SPHERES",tab,false,at,rows);
 }
}

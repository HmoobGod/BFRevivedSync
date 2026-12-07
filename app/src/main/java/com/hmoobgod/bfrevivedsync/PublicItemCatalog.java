package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
/** Public item finder observations, not account ownership or permanent owned-copy identity. */
public final class PublicItemCatalog {
 static final String LINK="VISIBLE_PUBLIC_ITEM_LINK", EXACT="EXACT_PUBLIC_CATALOG_LABEL";
 private static final Map<String,String> SECTIONS=new LinkedHashMap<>();
 static {SECTIONS.put("/items/spheres/","Sphere");SECTIONS.put("/items/ls-spheres/","LS Sphere");SECTIONS.put("/items/materials/","Material");SECTIONS.put("/items/evolution-items/","Evolution item");SECTIONS.put("/items/boosters/","Booster");SECTIONS.put("/items/consumables/","Consumable");}
 static Set<String> sections(){return Collections.unmodifiableSet(SECTIONS.keySet());}
 static boolean id(String s){return s!=null&&s.matches("[1-9][0-9]{0,9}");}
 private static final java.util.regex.Pattern LABEL_DENY=java.util.regex.Pattern.compile("(?is).*(?:https?:|www\\.|/my-summoner|[\\w.+-]+@[\\w.-]+\\.[a-z]{2,}|\\b(?:password|access token|refresh token|session token|authorization code|api key|cookie)\\b|[\\p{Cntrl}]).*");
 static boolean label(String s){return s!=null&&!s.trim().isEmpty()&&s.equals(s.trim())&&s.length()<=256&&!LABEL_DENY.matcher(s).matches();}
 static boolean item(String cat){return "ITEMS".equals(cat)||"SPHERES".equals(cat);}
 static boolean evidenceKey(String k){return Arrays.asList("catalog_item_id","catalog_match_source","catalog_label").contains(k);}
 static boolean validEvidence(String cat,Map<String,String> row,String k,String v){if(!item(cat))return false;if(k.equals("catalog_item_id"))return id(v);if(k.equals("catalog_match_source"))return LINK.equals(v)||EXACT.equals(v);return k.equals("catalog_label")&&label(v);}
 static boolean validRow(String cat,Map<String,String> row){boolean any=row.keySet().stream().anyMatch(PublicItemCatalog::evidenceKey);if(!any)return true;if(!item(cat)||!id(row.get("catalog_item_id")))return false;String src=row.get("catalog_match_source");if(LINK.equals(src))return !row.containsKey("catalog_label")||label(row.get("catalog_label"));if(EXACT.equals(src))return label(row.get("catalog_label"))&&(row.containsKey("name")^row.containsKey("rendered_entry_label"));return false;}
 static boolean linkOnly(String cat,Map<String,String> row){return item(cat)&&(row.size()==2||row.size()==3&&row.containsKey("catalog_label"))&&LINK.equals(row.get("catalog_match_source"))&&id(row.get("catalog_item_id"));}
 static boolean validLabelRow(String cat,Map<String,String> row){return item(cat)&&((row.size()==4&&EXACT.equals(row.get("catalog_match_source")))||((row.size()==3||row.size()==4&&row.containsKey("catalog_label"))&&LINK.equals(row.get("catalog_match_source"))))&&validRow(cat,row);}
 public static Map<String,String> validate(String section,Map<String,String> records)throws IOException{
  if(!SECTIONS.containsKey(section)||records==null||records.isEmpty()||records.size()>2500)throw new IOException("catalog shape");Map<String,String> copy=new TreeMap<>();int chars=0;for(Map.Entry<String,String> e:records.entrySet()){if(!id(e.getKey())||!label(e.getValue()))throw new IOException("catalog field");chars+=e.getValue().length();if(chars>250000)throw new IOException("catalog limit");copy.put(e.getKey(),e.getValue());}return Collections.unmodifiableMap(copy);
 }
 /** Resolve only the exact visible public ID against the local Revived catalog.
  * The reference label is not the rendered name or a quantity. Never change source or ID.
  * Conflicting section labels, wrong category, or disagreeing displayed name remain unresolved. */
 public static Map<String,String> resolveVisibleLink(String cat,Map<String,String> row,Map<String,Map<String,String>> sections){
  if(!item(cat)||!LINK.equals(row.get("catalog_match_source"))||!id(row.get("catalog_item_id"))||row.containsKey("catalog_label"))return row;
  String id=row.get("catalog_item_id"),name=row.containsKey("name")?row.get("name"):row.get("rendered_entry_label"),resolved=null;
  for(Map.Entry<String,Map<String,String>> section:sections.entrySet()){
   String suffix=SECTIONS.get(section.getKey());if(suffix==null||!section.getValue().containsKey(id))continue;
   String text=section.getValue().get(id);
   if(("SPHERES".equals(cat)!=suffix.endsWith("Sphere"))||!label(text)||name!=null&&(!label(name)||!(name.equals(text)||text.equals(name+" "+suffix)))||resolved!=null&&!resolved.equals(text))return row;
   resolved=text;
  }
  if(resolved==null)return row;
  Map<String,String> result=new LinkedHashMap<>(row);result.put("catalog_label",resolved);return result;
 }
 /** Match only exact catalog text, or an exact name after a documented category suffix.
  * Reject multiple matching IDs, including across sections and alias collisions. */
 public static Map<String,String> enrich(String cat,Map<String,String> row,Map<String,Map<String,String>> sections){
  if(!item(cat)||row.containsKey("catalog_item_id"))return row;
  String name=row.containsKey("name")?row.get("name"):row.get("rendered_entry_label");if(!label(name))return row;
  Map<String,String> matches=new LinkedHashMap<>();for(Map.Entry<String,Map<String,String>> section:sections.entrySet()){
   String suffix=SECTIONS.get(section.getKey());if(suffix==null)continue;boolean sphere=suffix.endsWith("Sphere");if("SPHERES".equals(cat)!=sphere)continue;
   for(Map.Entry<String,String> e:section.getValue().entrySet()){String text=e.getValue();if(!id(e.getKey())||!label(text))continue;if(name.equals(text)||text.equals(name+" "+suffix))matches.put(e.getKey(),text);}
  }
  if(matches.size()!=1)return row;Map.Entry<String,String> m=matches.entrySet().iterator().next();Map<String,String> result=new LinkedHashMap<>(row);result.put("catalog_item_id",m.getKey());result.put("catalog_match_source",EXACT);result.put("catalog_label",m.getValue());return result;
 }
}

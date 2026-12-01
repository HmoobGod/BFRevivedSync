package com.hmoobgod.bfrevivedsync;
import java.util.*;
/** Local provisional quantity observations, never totals or owned-copy identity. */
final class QuantityEvidence {
 static final class Seen {
  final long at; final String value; final boolean ambiguous;
  Seen(long at,String value,boolean ambiguous){this.at=at;this.value=value;this.ambiguous=ambiguous;}
 }
 private static void add(Map<String,Seen> out,String key,Seen v,boolean withinWindow){
  Seen p=out.get(key);
  if(p==null||v.at>p.at)out.put(key,v);
  else if(v.at==p.at&&(withinWindow||p.ambiguous||v.ambiguous||!Objects.equals(p.value,v.value)))out.put(key,new Seen(v.at,null,true));
 }
 static Map<String,Seen> window(ProvisionalCategorySnapshot s){
  Map<String,Seen> out=new TreeMap<>();if(!PublicItemCatalog.item(s.category))return out;
  Map<String,Map<String,String>> records=new LinkedHashMap<>();Map<String,Integer> candidateCounts=new HashMap<>();
  for(List<String> r:s.rows())if(!r.get(5).isEmpty()&&!r.get(7).isEmpty())records.computeIfAbsent(r.get(5),k->new HashMap<>()).put(r.get(7),r.get(8));
  for(Map<String,String> r:records.values()){
   String name=r.get("name"),id=r.get("catalog_item_id"),src=r.get("catalog_match_source"),tab=s.tab;
   if(!PublicItemCatalog.label(name))continue;
   // Exact catalog candidates and name-only candidates never cross-merge.
   String key;
   if(PublicItemCatalog.id(id)&&PublicItemCatalog.LINK.equals(src))key=s.category+" / ID "+id+" / "+name;
   else if(tab!=null&&tab.matches("(?:Spheres|Usable|Materials|Evolution|Other) [0-9]{1,6}"))key=s.category+" / "+tab.replaceFirst(" [0-9]+$","")+" / name "+name;
   else continue;
   candidateCounts.merge(key,1,Integer::sum);
   if("VISIBLE_OWNED_LABEL".equals(r.get("quantity_source")))quantity(out,key+" / Owned",r.get("quantity"),s.observedAt());
   if("SPHERES".equals(s.category)&&r.getOrDefault("rarity","").matches("[1-8][★☆]"))quantity(out,key+" / Held",r.get("held_quantity"),s.observedAt());
  }
  for(Map.Entry<String,Seen> e:out.entrySet()){String key=e.getKey().substring(0,e.getKey().lastIndexOf(" / "));if(candidateCounts.getOrDefault(key,0)>1)e.setValue(new Seen(s.observedAt(),null,true));}
  return out;
 }
 private static void quantity(Map<String,Seen> out,String key,String value,long at){
  if(value==null||!value.matches("(?:[0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12})"))return;
  add(out,key,new Seen(at,Long.toString(Long.parseLong(value.replace(",",""))),false),true);
 }
 static Map<String,Seen> latest(Collection<ProvisionalCategorySnapshot> snapshots){
  Map<String,Seen> out=new TreeMap<>();for(ProvisionalCategorySnapshot s:snapshots)for(Map.Entry<String,Seen> e:window(s).entrySet())add(out,e.getKey(),e.getValue(),false);return out;
 }
 /** Only re-admit a duplicate-content view if a strictly later explicit observation reverses
  * an intervening quantity observation for the same conservative candidate key. */
 static boolean recurrence(ProvisionalCategorySnapshot candidate,Collection<ProvisionalCategorySnapshot> prior){
  Map<String,Seen> now=window(candidate);if(now.isEmpty())return false;
  Map<String,Seen> previous=latest(prior);boolean changed=false;
  for(Map.Entry<String,Seen> e:now.entrySet()){
   Seen a=e.getValue(),b=previous.get(e.getKey());if(b==null||a.ambiguous)continue;
   if(a.at<=b.at)return false;
   if(b.ambiguous||!Objects.equals(a.value,b.value))changed=true;
  }
  return changed;
 }
 static String summary(Collection<ProvisionalCategorySnapshot> drafts){
  Map<String,Seen> latest=latest(drafts);int conflicts=0;for(Seen s:latest.values())if(s.ambiguous)conflicts++;
  return "Latest explicit quantity evidence: "+latest.size()+" candidate fields; "+conflicts+" ambiguous. Owned and Held are separate; not totals or verified current inventory.";
 }
 static String review(Collection<ProvisionalCategorySnapshot> drafts){
  StringBuilder out=new StringBuilder(summary(drafts));int n=0;for(Map.Entry<String,Seen> e:latest(drafts).entrySet()){
   if(n++>=100){out.append("\nMore candidates omitted from preview.");break;}
   Seen s=e.getValue();out.append("\n").append(e.getKey()).append(": ").append(s.ambiguous?"AMBIGUOUS":s.value).append(" (observed ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z",Locale.ROOT).format(new Date(s.at))).append(")");
  }return out.toString();
 }
}

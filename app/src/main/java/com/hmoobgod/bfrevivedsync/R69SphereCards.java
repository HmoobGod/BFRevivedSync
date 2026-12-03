package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
/** Only cards explicitly displayed on an accepted rated-unit detail. */
final class R69SphereCards {
 static Set<String> keys(){return new HashSet<>(Arrays.asList("sphere_layout_scope","sphere_displayed_slots","sphere_empty_slots"));}
 static void validate(String cat,String tab,List<Map<String,String>> rows)throws IOException{
  if(rows==null||!rows.stream().anyMatch(r->r!=null&&r.keySet().stream().anyMatch(keys()::contains)))return;
  if(!"UNIT_DETAILS".equals(cat)||tab==null||!tab.matches("Unit copy [0-9]{1,32}")||rows.size()!=1)throw new IOException("sphere card scope");
  Map<String,String> r=rows.get(0);
  if(!tab.equals("Unit copy "+r.get("detail_copy_id"))||!"Omni".equals(r.get("detail_rarity"))||!"RATED_UNIT_DISPLAYED_CARDS".equals(r.get("sphere_layout_scope"))||!r.keySet().containsAll(Arrays.asList("name","typing","hp","atk","def","rec","sp","sp_enhancements_picked","sp_unspent")))throw new IOException("sphere card identity");
  String slots=r.get("sphere_displayed_slots"),empty=r.get("sphere_empty_slots");
  if(slots==null||!slots.matches("[12]")||empty==null||!empty.matches("[012]"))throw new IOException("sphere card counts");
  int worn=Integer.parseInt(slots)-Integer.parseInt(empty);
  String names=r.get("equipped_sphere_names");
  if(worn<0||worn==0&&names!=null||worn>0&&names==null)throw new IOException("sphere card mismatch");
  if(names!=null){
   String[] parts=names.split("; ",-1);
   if(parts.length!=worn)throw new IOException("sphere card names");
   for(String s:parts)if(!s.equals(s.trim())||s.length()>120||!s.matches("(?s).*\\p{L}.*")||s.contains(";")||s.matches("(?i)^(?:SP spent|Skills|Spheres|Elgifs?|Empty slot|Power|See |What |Recommended|Equip|[0-9]).*"))throw new IOException("sphere card title");
  }
 }
}

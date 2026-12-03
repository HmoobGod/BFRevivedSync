package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;
/** Only the displayed subset of selected SP effects, never a complete build or option identity. */
final class R68SpEffects {
 static final String SCOPE="sp_effect_scope", VALUE="DISPLAYED_SQUAD_EFFECTS_ONLY";
 static final int LIMIT=16;
 private static final Pattern EFFECT=Pattern.compile("^.+ \\((?:[1-9][0-9]{0,2} SP|self only; SP option [0-9]{1,16} \\([1-9][0-9]{0,2} SP\\)); added to (?:BB|SBB|UBB|BB/SBB)\\)$");
 static String key(int n){return String.format(Locale.ROOT,"sp_effect_%02d",n);}
 static Set<String> keys(){Set<String> keys=new HashSet<>();keys.add(SCOPE);for(int n=1;n<=LIMIT;n++)keys.add(key(n));return keys;}
 static void validate(String cat,String tab,List<Map<String,String>> rows)throws IOException{
  boolean active=rows!=null&&rows.stream().anyMatch(r->r!=null&&r.keySet().stream().anyMatch(k->k!=null&&k.startsWith("sp_effect_")));
  if(!active)return;
  if(!"UNIT_DETAILS".equals(cat)||tab==null||!tab.matches("Unit copy [0-9]{1,32}")||rows.size()!=1)throw new IOException("SP effect scope");
  Map<String,String> r=rows.get(0);
  if(r==null||!tab.equals("Unit copy "+r.get("detail_copy_id"))||!VALUE.equals(r.get(SCOPE))||!"Omni".equals(r.get("detail_rarity"))||!r.keySet().containsAll(Arrays.asList("name","typing","hp","atk","def","rec","sp_unspent")))throw new IOException("SP effect ownership");
  String count=r.get("sp_enhancements_picked"),sp=r.get("sp");
  if(count==null||!count.matches("[0-9]{1,3}")||Integer.parseInt(count)==0||sp==null||!sp.matches("[0-9]{1,4}/[0-9]{1,4}")||Integer.parseInt(sp.split("/")[0])==0)throw new IOException("SP effect picks");
  Set<String> seen=new HashSet<>();boolean gap=false;
  for(int n=1;n<=LIMIT;n++){
   String k=key(n);
   if(!r.containsKey(k)){gap=true;continue;}
   String v=r.get(k);
   if(gap||v==null||!v.equals(v.trim())||v.length()>256||!EFFECT.matcher(v).matches()||!seen.add(v))throw new IOException("SP effect text");
  }
  if(seen.isEmpty()||r.keySet().stream().anyMatch(k->k!=null&&k.startsWith("sp_effect_")&&!keys().contains(k)))throw new IOException("SP effect fields");
 }
}

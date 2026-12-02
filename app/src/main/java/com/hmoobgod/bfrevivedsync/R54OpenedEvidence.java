package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;
import java.util.regex.*;
/** Route-bound, provisional observations from explicitly opened pages. */
final class R54OpenedEvidence {
 private static final Pattern S=Pattern.compile("https://bfrevive\\.net/my-summoner/squads/([1-9]|10)(?:\\?kind=(raid|summoner))?");
 private static final Pattern U=Pattern.compile("https://bfrevive\\.net/my-summoner/units/([0-9]{1,32})");
 static boolean allowed(String url){return url!=null&&(S.matcher(url).matches()||U.matcher(url).matches());}
 static boolean squad(String url){return url!=null&&S.matcher(url).matches();}
 static ProvisionalCategorySnapshot create(String url,String category,String tab,List<Map<String,String>> rows,long at)throws IOException{
  if(!allowed(url)||rows==null||rows.isEmpty()||rows.size()>12)throw new IOException("OPENED_SCOPE");
  Matcher s=S.matcher(url),u=U.matcher(url);
  if(s.matches()){
   String number=s.group(1),kind=s.group(2)==null?"normal":s.group(2),title=(kind.equals("normal")?"Squad ":kind.equals("raid")?"Raid squad ":"Summoner squad ")+number;
   if(!"SQUADS".equals(category)||!title.equals(tab))throw new IOException("SQUAD_SCOPE");
   Map<String,String> header=rows.get(0);if(!header.equals(map("name","Formation observation","formation_status","rendered_partial","squad_kind",kind,"squad_number",number)))throw new IOException("SQUAD_HEADER");
   Set<String> ids=new HashSet<>(),empty=new HashSet<>();int i=0,leaders=0,sixths=0;
   for(Map<String,String> row:rows.subList(1,rows.size())){
    if(row.containsKey("member_copy_id")){String role=row.get("member_role"),id=row.get("member_copy_id");if(!row.keySet().equals(map("name","","member_copy_id","","display_order","","member_role","").keySet())||id==null||!id.matches("[0-9]{1,32}")||!ids.add(id)||!Integer.toString(++i).equals(row.get("display_order"))||!Arrays.asList("leader","own_sixth","unknown").contains(role))throw new IOException("SQUAD_MEMBER");if("leader".equals(role))leaders++;if("own_sixth".equals(role))sixths++;}
    else {String slot=row.get("empty_slot");if(slot==null||!slot.matches("[1-5]")||!empty.add(slot)||!row.equals(map("name","Slot "+slot+" is empty","empty_slot",slot)))throw new IOException("SQUAD_EMPTY_SLOT");}
   }
   if(i>6||leaders>1||sixths>1||i+empty.size()>6||i==0&&empty.size()!=5)throw new IOException("SQUAD_COUNT");
  }else if(u.matches()){
   if(!"UNIT_DETAILS".equals(category)||!("Unit copy "+u.group(1)).equals(tab)||rows.size()!=1||!u.group(1).equals(rows.get(0).get("detail_copy_id"))||!rows.get(0).keySet().containsAll(Arrays.asList("name","typing","hp","atk","def","rec")))throw new IOException("DETAIL_SCOPE");
  }else throw new IOException("OPENED_SCOPE");
  return ProvisionalCategorySnapshot.createTab(category,tab,false,at,rows);
 }
 private static Map<String,String> map(String...pairs){Map<String,String> m=new TreeMap<>();for(int i=0;i<pairs.length;i+=2)m.put(pairs[i],pairs[i+1]);return m;}
}

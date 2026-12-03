package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;
/** Visible rows only. No owned identity, quantity inference, or authoritative membership. */
public final class ProvisionalCategorySnapshot {
 public final String category,tab; public final int records, visibleRows, identifiedRows, displayedTabCount; private final boolean structured; private final String viewKey; private String retainedKey; public final boolean noVisibleRows; private final List<List<String>> rows; private final byte[] payload;
 private static final String NUM="(?:[0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12})";
 private static final Map<String,Set<String>> KEYS=new HashMap<>();
 static {KEYS.put("SPHERES",set("name","quantity","rarity","sphere_category","rendered_entry_label","sphere_evidence","sphere_held_count","sphere_worn_count","sphere_free_count","wearer_copy_id"));KEYS.put("ITEMS",set("name","quantity","item_category","rendered_entry_label"));KEYS.put("SQUADS",set("name","leader","cost","members","rendered_entry_label","formation_status","squad_kind","squad_number","member_copy_id","display_order","member_role","empty_slot","roster_membership_label"));KEYS.put("UNIT_DETAILS",set("name","detail_copy_id","typing","detail_rarity","level","hp","atk","def","rec","hp_imp","atk_imp","def_imp","rec_imp","cost","bb_level","sbb_level","sp","equipped_sphere_names","sp_enhancements_picked","sp_unspent","sbb_unlock_status","level_status"));KEYS.get("UNIT_DETAILS").addAll(R68SpEffects.keys());KEYS.get("UNIT_DETAILS").addAll(R69SphereCards.keys());KEYS.put("ACCOUNT",set("level","raid_rank","energy","gems","zel","karma","unit_capacity","item_capacity","sphere_capacity","squad_cost_cap","hunter_rank","exp_to_next_level","friends_capacity","days_logged_in","login_streak","login_bonus_day","quest_battles","quest_wins","units_fused","units_evolved","best_sparks","merit_points","friend_points","hunter_orbs","guild_tokens","brave_medals","brave_insignia","brave_points","metal_keys","jewel_keys","imp_keys","arcanum_tokens","rift_tokens","spring_tokens","valiant_medals","burst_tokens"));}
 private static Set<String> set(String...s){return new HashSet<>(Arrays.asList(s));}
 private static boolean safe(String s){return s!=null&&!s.trim().isEmpty()&&s.length()<=256&&!s.matches("(?is).*(?:https?:|www\\.|/my-summoner|[\\w.+-]+@[\\w.-]+\\.[a-z]{2,}|\\b(?:password|access token|refresh token|session token|authorization code|api key|cookie)\\b|[\\p{Cntrl}]).*");}
 private static boolean valid(String cat,String key,String v){if(!KEYS.get(cat).contains(key)||!safe(v))return false;if(R58SphereEvidence.key(key))return "SPHERES".equals(cat)&&R58SphereEvidence.validField(key,v);if(key.equals("member_copy_id")||key.equals("detail_copy_id"))return v.matches("[0-9]{1,32}");if(key.equals("display_order"))return v.matches("[1-6]");if(key.equals("empty_slot"))return v.matches("[1-5]");if(key.equals("squad_number"))return v.matches("[1-9]|10");if(key.equals("squad_kind"))return v.matches("normal|raid|summoner");if(key.equals("formation_status"))return v.equals("rendered_partial");if(key.equals("member_role"))return v.matches("leader|own_sixth|unknown");if(key.equals("typing"))return v.matches("Lord|Anima|Breaker|Guardian|Oracle|Rex");if(key.equals("detail_rarity"))return v.equals("Omni");if(R64OwnedDetailFields.key(key))return "UNIT_DETAILS".equals(cat)&&R64OwnedDetailFields.validField(key,v);if(key.equals("sp"))return v.matches("[0-9]{1,4}/[0-9]{1,4}");if("UNIT_DETAILS".equals(cat)&&Arrays.asList("hp","atk","def","rec","hp_imp","atk_imp","def_imp","rec_imp","level","bb_level","sbb_level").contains(key))return v.matches("[0-9]{1,12}");if(key.equals("quantity")||key.equals("cost"))return v.matches(NUM);if(cat.equals("ACCOUNT"))return v.matches(NUM+((key.equals("energy")||key.equals("exp_to_next_level")||key.endsWith("_capacity"))?"(?:/[0-9]{1,12})?":""));return true;}
 private ProvisionalCategorySnapshot(String category,String tab,boolean noVisibleRows,int records,int visibleRows,int identifiedRows,int displayedTabCount,boolean structured,String viewKey,List<List<String>> rows,byte[] payload){this.category=category;this.tab=tab;this.noVisibleRows=noVisibleRows;this.records=records;this.visibleRows=visibleRows;this.identifiedRows=identifiedRows;this.displayedTabCount=displayedTabCount;this.structured=structured;this.viewKey=viewKey;this.rows=Collections.unmodifiableList(rows);this.payload=payload.clone();}
 public List<List<String>> rows(){return rows;}
 public static ProvisionalCategorySnapshot create(String cat,long at,List<Map<String,String>> records)throws IOException{
  return createTab(cat,null,false,at,records);
 }
 public static ProvisionalCategorySnapshot createTab(String cat,String tab,boolean noVisibleRows,long at,List<Map<String,String>> records)throws IOException{
  return createTileTab(cat,tab,noVisibleRows,at,records,-1);
 }
 /** V3 explicitly records observed row coverage and keeps partial drafts separate. */
 public static ProvisionalCategorySnapshot createTileTab(String cat,String tab,boolean noVisibleRows,long at,List<Map<String,String>> records,int visibleRows)throws IOException{
  return createObservedTab(cat,tab,noVisibleRows,at,records,visibleRows,false);
 }
 /** New observations only; old payload versions are never rewritten. */
 static ProvisionalCategorySnapshot createObservedTab(String cat,String tab,boolean noVisibleRows,long at,List<Map<String,String>> records,int visibleRows,boolean structured)throws IOException{
  return createObservedTab(cat,tab,noVisibleRows,at,records,visibleRows,structured,false);
 }
 private static ProvisionalCategorySnapshot createObservedTab(String cat,String tab,boolean noVisibleRows,long at,List<Map<String,String>> records,int visibleRows,boolean structured,boolean separateView)throws IOException{
  if(separateView&&(!structured||!PublicItemCatalog.item(cat)||tabCount(cat,tab)<0||noVisibleRows))throw new IOException("view scope");
  if(structured&&visibleRows<0)throw new IOException("structured scope");
  if(visibleRows < -1)throw new IOException("tile coverage");boolean v3=visibleRows>=0;boolean v4=structured||records!=null&&records.stream().anyMatch(r->r!=null&&r.keySet().stream().anyMatch(PublicItemCatalog::evidenceKey));if(v4&&!v3)throw new IOException("catalog scope");
  if(v3&&(tab==null||visibleRows>2500||records==null||visibleRows<records.size()||noVisibleRows!=(visibleRows==0)||records.isEmpty()&&!noVisibleRows))throw new IOException("tile coverage");
  if(!KEYS.containsKey(cat)||at<=0||records==null||records.size()>2500||cat.equals("ACCOUNT")&&records.size()!=1)throw new IOException("category shape");
  if(tab!=null&&(!safe(tab)||tab.length()>80||!tab.equals(tab.trim())))throw new IOException("tab label");
  if(noVisibleRows!=(records.isEmpty())||noVisibleRows&&tab==null)throw new IOException("empty tab shape");
  R58SphereEvidence.validate(cat,tab,records);
  R64OwnedDetailFields.validate(cat,tab,records);
  R67RosterMembership.validate(cat,tab,records);
  R68SpEffects.validate(cat,tab,records);
  R69SphereCards.validate(cat,tab,records);
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();List<Map<String,String>> canonical=new ArrayList<>();int chars=0;
  try(DataOutputStream out=new DataOutputStream(bytes)){out.writeUTF(separateView?"bf-provisional-category-v6":structured?"bf-provisional-category-v5":v4?"bf-provisional-category-v4":v3?"bf-provisional-category-v3":tab==null?"bf-provisional-category-v1":"bf-provisional-category-v2");out.writeUTF(cat);if(tab!=null){out.writeUTF(tab);out.writeBoolean(noVisibleRows);}if(v3)out.writeInt(visibleRows);out.writeLong(at);out.writeInt(records.size());for(Map<String,String> r:records){if(r==null||r.isEmpty()||r.size()>KEYS.get(cat).size()+(structured?9:v4?5:v3?2:0)||!cat.equals("ACCOUNT")&&!(r.containsKey("name")^r.containsKey("rendered_entry_label"))&&! (v4&&PublicItemCatalog.linkOnly(cat,r))||r.containsKey("rendered_entry_label")&&r.size()!=1&&!(v4&&PublicItemCatalog.validLabelRow(cat,r)))throw new IOException("row shape");if(v4&&!PublicItemCatalog.validRow(cat,r))throw new IOException("catalog evidence");Map<String,String> sorted=new TreeMap<>(r);out.writeInt(sorted.size());for(Map.Entry<String,String> e:sorted.entrySet()){if(!valid(cat,e.getKey(),e.getValue())&&!(structured&&validStructured(cat,r,e.getKey(),e.getValue()))&&!(v4&&PublicItemCatalog.validEvidence(cat,r,e.getKey(),e.getValue()))&&!(v3&&r.containsKey("name")&&((e.getKey().equals("name_source")&&"VISIBLE_ACCESSIBILITY_LABEL".equals(e.getValue()))||(e.getKey().equals("visible_numeric_text")&&e.getValue()!=null&&e.getValue().matches(NUM)))))throw new IOException("field");chars+=e.getValue().length();if(chars>250000)throw new IOException("text limit");out.writeUTF(e.getKey());out.writeUTF(e.getValue());}canonical.add(sorted);}}
  int identified=0;for(Map<String,String> r:canonical)if(r.containsKey("name")||r.containsKey("catalog_item_id"))identified++;
  int tabCount=tabCount(cat,tab);
  String viewKey=separateView?viewFingerprint(cat,tab,visibleRows,canonical):null;
  StringBuilder hash=new StringBuilder("provisional-");for(byte b:EvidenceStore.hash(bytes.toByteArray()))hash.append(String.format(Locale.ROOT,"%02x",b&255));String id=hash.toString(),time=Long.toString(at);List<List<String>> rows=new ArrayList<>();rows.add(row(id,cat,time,"","","","PROVISIONAL_SNAPSHOT"));if(tab!=null){rows.add(row(id,cat,time,"","rendered_tab_label",tab,"PROVISIONAL_TAB_LABEL"));if(noVisibleRows)rows.add(row(id,cat,time,"","visible_row_status","NO_VISIBLE_ROWS","PROVISIONAL_TAB_STATUS"));}if(v3){rows.add(row(id,cat,time,"","visible_rows_detected",Integer.toString(visibleRows),"PROVISIONAL_TAB_STATUS"));rows.add(row(id,cat,time,"","unresolved_visible_rows",Integer.toString(visibleRows-records.size()),"PROVISIONAL_TAB_STATUS"));}if(viewKey!=null)rows.add(row(id,cat,time,"","rendered_view_fingerprint",viewKey,"PROVISIONAL_TAB_STATUS"));if(structured){rows.add(row(id,cat,time,"","structured_identity_candidates",Integer.toString(identified),"PROVISIONAL_TAB_STATUS"));rows.add(row(id,cat,time,"","unidentified_readable_rows",Integer.toString(records.size()-identified),"PROVISIONAL_TAB_STATUS"));if(tabCount>=0)rows.add(row(id,cat,time,"","displayed_tab_count_hint",Integer.toString(tabCount),"PROVISIONAL_TAB_STATUS"));}int i=0;for(Map<String,String> fields:canonical){String rec="observation-"+(++i);rows.add(row(id,cat,time,rec,"","","PROVISIONAL_RECORD"));for(Map.Entry<String,String> f:fields.entrySet())rows.add(row(id,cat,time,rec,f.getKey(),f.getValue(),f.getKey().equals("rendered_entry_label")?"PROVISIONAL_LIST_LABEL":"PROVISIONAL_FIELD"));}return new ProvisionalCategorySnapshot(cat,tab,noVisibleRows,records.size(),visibleRows,identified,tabCount,structured,viewKey,rows,bytes.toByteArray());
 }
 /** One draft per explicitly identified tab and observation kind. Empty observation never replaces data. */
 public String draftKey(){if(retainedKey!=null)return category+" / retained observation "+retainedKey;if(viewKey!=null)return category+" / "+tab+" / observed view "+viewKey;return tab==null?category:category+" / "+tab+(structured?(noVisibleRows?" / structured empty":visibleRows>records||identifiedRows<records||displayedTabCount>visibleRows?" / structured partial rows":" / structured rows"):noVisibleRows?" / no visible rows":visibleRows>records?" / partial rows":" / rows");}
 boolean sameObservation(ProvisionalCategorySnapshot other){
  if(other==null||!draftKey().equals(other.draftKey())||rows.size()!=other.rows.size())return false;
  for(int i=0;i<rows.size();i++)for(int c:new int[]{2,4,5,7,8,10,11})if(!rows.get(i).get(c).equals(other.rows.get(i).get(c)))return false;
  return true;
 }
 /** Archive-only envelope: original observation rows, timestamps and snapshot IDs remain identical.
  * A fingerprint identifies content, not ownership. Distinct views never become inventory totals. */
 boolean retained(){return retainedKey!=null;}
 boolean openedEvidence(){return ("SPHERES".equals(category)&&R58SphereEvidence.scope(tab))||("UNIT_DETAILS".equals(category)&&tab!=null&&tab.matches("Unit copy [0-9]{1,32}"))||("SQUADS".equals(category)&&tab!=null&&rows.stream().anyMatch(r->"formation_status".equals(r.get(7))&&"rendered_partial".equals(r.get(8))));}
 boolean sameEvidence(ProvisionalCategorySnapshot other){
  if(other==null||!category.equals(other.category)||!Objects.equals(tab,other.tab)||rows.size()!=other.rows.size())return false;
  for(int i=0;i<rows.size();i++)for(int c:new int[]{2,4,5,7,8,10,11})if(!rows.get(i).get(c).equals(other.rows.get(i).get(c)))return false;
  return true;
 }
 ProvisionalCategorySnapshot retainDistinct()throws IOException{
  if(retained()||viewKey!=null)throw new IOException("already keyed");
  ByteArrayOutputStream key=new ByteArrayOutputStream();
  try(DataOutputStream out=new DataOutputStream(key)){out.writeUTF("bf-retained-evidence-v1");out.writeInt(rows.size());for(List<String> r:rows)for(int c:new int[]{2,4,5,7,8,10,11})out.writeUTF(r.get(c));}
  StringBuilder hex=new StringBuilder();for(byte b:EvidenceStore.hash(key.toByteArray()))hex.append(String.format(Locale.ROOT,"%02x",b&255));
  ByteArrayOutputStream envelope=new ByteArrayOutputStream();try(DataOutputStream out=new DataOutputStream(envelope)){out.writeUTF("bf-provisional-category-retained-v1");out.writeInt(payload.length);out.write(payload);}
  ProvisionalCategorySnapshot copy=new ProvisionalCategorySnapshot(category,tab,noVisibleRows,records,visibleRows,identifiedRows,displayedTabCount,structured,null,rows,envelope.toByteArray());copy.retainedKey=hex.toString();return copy;
 }
 /** Timestamp remains part of snapshot ID. Only for a recurring explicit account observation,
  * never for virtualized windows or owned-copy inference. Legacy archive envelopes unchanged. */
 ProvisionalCategorySnapshot retainAccountRecurrence()throws IOException{
  if(retained()||viewKey!=null||!"ACCOUNT".equals(category)||tab!=null)throw new IOException("recurrence scope");
  String key=rows.get(0).get(0).substring("provisional-".length());
  ByteArrayOutputStream envelope=new ByteArrayOutputStream();try(DataOutputStream out=new DataOutputStream(envelope)){out.writeUTF("bf-provisional-account-recurrence-v1");out.writeInt(payload.length);out.write(payload);}
  ProvisionalCategorySnapshot copy=new ProvisionalCategorySnapshot(category,tab,noVisibleRows,records,visibleRows,identifiedRows,displayedTabCount,structured,null,rows,envelope.toByteArray());copy.retainedKey=key;return copy;
 }
 /** Preserve a later return to a prior explicitly opened page state. */
 ProvisionalCategorySnapshot retainOpenedRecurrence()throws IOException{
  if(retained()||viewKey!=null||!openedEvidence())throw new IOException("opened recurrence scope");
  String key=rows.get(0).get(0).substring("provisional-".length());
  ByteArrayOutputStream envelope=new ByteArrayOutputStream();try(DataOutputStream out=new DataOutputStream(envelope)){out.writeUTF("bf-provisional-opened-recurrence-v1");out.writeInt(payload.length);out.write(payload);}
  ProvisionalCategorySnapshot copy=new ProvisionalCategorySnapshot(category,tab,noVisibleRows,records,visibleRows,identifiedRows,displayedTabCount,structured,viewKey,rows,envelope.toByteArray());copy.retainedKey=key;return copy;
 }
 /** Preserve an explicit recurring quantity observation without changing its rows or timestamp. */
 ProvisionalCategorySnapshot retainQuantityRecurrence()throws IOException{
  if(retained()||!PublicItemCatalog.item(category)||QuantityEvidence.window(this).values().stream().noneMatch(v->!v.ambiguous))throw new IOException("quantity recurrence scope");
  String key=rows.get(0).get(0).substring("provisional-".length());
  ByteArrayOutputStream envelope=new ByteArrayOutputStream();try(DataOutputStream out=new DataOutputStream(envelope)){out.writeUTF("bf-provisional-quantity-recurrence-v1");out.writeInt(payload.length);out.write(payload);}
  ProvisionalCategorySnapshot copy=new ProvisionalCategorySnapshot(category,tab,noVisibleRows,records,visibleRows,identifiedRows,displayedTabCount,structured,viewKey,rows,envelope.toByteArray());copy.retainedKey=key;return copy;
 }
 long observedAt(){return Long.parseLong(rows.get(0).get(3));}
 byte[] payload(){return payload.clone();}
 static ProvisionalCategorySnapshot decode(byte[] data)throws IOException{
  if(data==null||data.length<1||data.length>CategoryDraftArchive.LIMIT)throw new IOException("payload size");
  try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(data))){
   String version=in.readUTF();
   if("bf-provisional-opened-recurrence-v1".equals(version)||"bf-provisional-category-retained-v1".equals(version)||"bf-provisional-account-recurrence-v1".equals(version)||"bf-provisional-quantity-recurrence-v1".equals(version)){
    int len=in.readInt();if(len<1||len!=in.available())throw new IOException("retained length");byte[] inner=new byte[len];in.readFully(inner);
    try(DataInputStream head=new DataInputStream(new ByteArrayInputStream(inner))){String innerVersion=head.readUTF();if("bf-provisional-opened-recurrence-v1".equals(innerVersion)||"bf-provisional-category-retained-v1".equals(innerVersion)||"bf-provisional-account-recurrence-v1".equals(innerVersion)||"bf-provisional-quantity-recurrence-v1".equals(innerVersion))throw new IOException("nested envelope");}
    ProvisionalCategorySnapshot raw=decode(inner);ProvisionalCategorySnapshot snap="bf-provisional-opened-recurrence-v1".equals(version)?raw.retainOpenedRecurrence():"bf-provisional-account-recurrence-v1".equals(version)?raw.retainAccountRecurrence():"bf-provisional-quantity-recurrence-v1".equals(version)?raw.retainQuantityRecurrence():raw.retainDistinct();if(!Arrays.equals(data,snap.payload))throw new IOException("noncanonical retained payload");return snap;
   }
   boolean separateView="bf-provisional-category-v6".equals(version),structured=separateView||"bf-provisional-category-v5".equals(version),v4=structured||"bf-provisional-category-v4".equals(version),v3=v4||"bf-provisional-category-v3".equals(version),v2=v3||"bf-provisional-category-v2".equals(version);if(!v2&&!"bf-provisional-category-v1".equals(version))throw new IOException("payload version");
   String cat=in.readUTF(),tab=v2?in.readUTF():null;boolean empty=v2&&in.readBoolean();int visibleRows=v3?in.readInt():-1;long at=in.readLong();int n=in.readInt();if(!KEYS.containsKey(cat)||n<0||n>2500)throw new IOException("record count");
   List<Map<String,String>> records=new ArrayList<>();for(int i=0;i<n;i++){int count=in.readInt();if(count<1||count>KEYS.get(cat).size()+(structured?9:v4?5:v3?2:0))throw new IOException("field count");Map<String,String> r=new LinkedHashMap<>();for(int j=0;j<count;j++)if(r.put(in.readUTF(),in.readUTF())!=null)throw new IOException("duplicate field");records.add(r);}
   if(in.read()!=-1)throw new IOException("trailing data");ProvisionalCategorySnapshot snap=createObservedTab(cat,tab,empty,at,records,visibleRows,structured,separateView);if(!Arrays.equals(data,snap.payload))throw new IOException("noncanonical payload");return snap;
  }
 }
 /** Preserve distinct visible views independently; never combine overlapping rows into totals. */
 public boolean canPreserveView(){return structured&&PublicItemCatalog.item(category)&&displayedTabCount>=0&&!noVisibleRows;}
 public ProvisionalCategorySnapshot asObservedView()throws IOException{
  if(!canPreserveView())throw new IOException("not an inventory tab view");
  if(viewKey!=null)return this;
  List<Map<String,String>> data=new ArrayList<>();Map<String,String> current=null;
  for(List<String> r:rows){if(r.get(5).isEmpty())continue;if(r.get(7).isEmpty()){current=new LinkedHashMap<>();data.add(current);}else{if(current==null)throw new IOException("view rows");current.put(r.get(7),r.get(8));}}
  return createObservedTab(category,tab,false,Long.parseLong(rows.get(0).get(3)),data,visibleRows,true,true);
 }
 private static String viewFingerprint(String cat,String tab,int visible,List<Map<String,String>> records)throws IOException{
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();try(DataOutputStream out=new DataOutputStream(bytes)){
   out.writeUTF("bf-rendered-view-v1");out.writeUTF(cat);out.writeUTF(tab);out.writeInt(visible);out.writeInt(records.size());
   for(Map<String,String> r:records){out.writeInt(r.size());for(Map.Entry<String,String> e:new TreeMap<>(r).entrySet()){out.writeUTF(e.getKey());out.writeUTF(e.getValue());}}
  }
  StringBuilder hex=new StringBuilder();for(byte b:EvidenceStore.hash(bytes.toByteArray()))hex.append(String.format(Locale.ROOT,"%02x",b&255));return hex.toString();
 }
 /** Equivalent rendered evidence across V5/V6; old timestamps and IDs remain intact. */
 boolean sameRenderedView(ProvisionalCategorySnapshot other)throws IOException{
  return other!=null&&canPreserveView()&&other.canPreserveView()&&category.equals(other.category)&&tab.equals(other.tab)&&asObservedView().viewKey.equals(other.asObservedView().viewKey);
 }
 private static boolean validStructured(String cat,Map<String,String> r,String k,String v){
  if(!PublicItemCatalog.item(cat)||!r.containsKey("name")||!safe(v))return false;
  if(k.equals("quantity_source"))return "VISIBLE_OWNED_LABEL".equals(v)&&r.containsKey("quantity");
  if(k.equals("worn_quantity"))return v.matches(NUM)&&"VISIBLE_OWNED_LABEL".equals(r.get("quantity_source"))&&r.containsKey("quantity");
  if(!cat.equals("SPHERES"))return false;
  if(k.equals("held_quantity"))return v.matches(NUM)&&r.getOrDefault("rarity", "").matches("[1-8][★☆]");
  if(k.equals("sphere_effect"))return r.containsKey("held_quantity")&&v.startsWith("Boosts ");
  return k.equals("worn_status")&&r.containsKey("held_quantity")&&v.equals("NO_UNIT_WEARS_IT_DISPLAYED");
 }
 private static int tabCount(String cat,String tab){
  if(!PublicItemCatalog.item(cat)||tab==null)return -1;
  java.util.regex.Matcher m=java.util.regex.Pattern.compile("(?:Spheres|Usable|Materials|Evolution|Other) ([0-9]{1,6})").matcher(tab);
  return m.matches()?Integer.parseInt(m.group(1)):-1;
 }
 private static List<String> row(String id,String cat,String at,String rec,String key,String v,String status){return Collections.unmodifiableList(Arrays.asList(id,"UNVERIFIED",cat,at,"PROVISIONAL_PARTIAL",rec,rec.isEmpty()?"":at,key,v,key.isEmpty()?"":at,"MY_SUMMONER_RENDERED_PROVISIONAL",status));}
}

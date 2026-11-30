package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;
/** Visible rows only. No owned identity, quantity inference, or authoritative membership. */
public final class ProvisionalCategorySnapshot {
 public final String category; public final int records; private final List<List<String>> rows; private final byte[] payload;
 private static final String NUM="(?:[0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12})";
 private static final Map<String,Set<String>> KEYS=new HashMap<>();
 static {KEYS.put("SPHERES",set("name","quantity","rarity","sphere_category","rendered_entry_label"));KEYS.put("ITEMS",set("name","quantity","item_category","rendered_entry_label"));KEYS.put("SQUADS",set("name","leader","cost","members","rendered_entry_label"));KEYS.put("ACCOUNT",set("level","raid_rank","energy","gems","zel","karma","unit_capacity","item_capacity","sphere_capacity"));}
 private static Set<String> set(String...s){return new HashSet<>(Arrays.asList(s));}
 private static boolean safe(String s){return s!=null&&!s.trim().isEmpty()&&s.length()<=256&&!s.matches("(?is).*(?:https?:|www\\.|/my-summoner|[\\w.+-]+@[\\w.-]+\\.[a-z]{2,}|\\b(?:password|access token|refresh token|session token|authorization code|api key|cookie)\\b|[\\p{Cntrl}]).*");}
 private static boolean valid(String cat,String key,String v){if(!KEYS.get(cat).contains(key)||!safe(v))return false;if(key.equals("quantity")||key.equals("cost"))return v.matches(NUM);if(cat.equals("ACCOUNT"))return v.matches(NUM+((key.equals("energy")||key.endsWith("_capacity"))?"(?:/[0-9]{1,12})?":""));return true;}
 private ProvisionalCategorySnapshot(String category,int records,List<List<String>> rows,byte[] payload){this.category=category;this.records=records;this.rows=Collections.unmodifiableList(rows);this.payload=payload.clone();}
 public List<List<String>> rows(){return rows;}
 public static ProvisionalCategorySnapshot create(String cat,long at,List<Map<String,String>> records)throws IOException{
  if(!KEYS.containsKey(cat)||at<=0||records==null||records.isEmpty()||records.size()>2500||cat.equals("ACCOUNT")&&records.size()!=1)throw new IOException("category shape");
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();List<Map<String,String>> canonical=new ArrayList<>();int chars=0;
  try(DataOutputStream out=new DataOutputStream(bytes)){out.writeUTF("bf-provisional-category-v1");out.writeUTF(cat);out.writeLong(at);out.writeInt(records.size());for(Map<String,String> r:records){if(r==null||r.isEmpty()||r.size()>KEYS.get(cat).size()||!cat.equals("ACCOUNT")&&!(r.containsKey("name")^r.containsKey("rendered_entry_label"))||r.containsKey("rendered_entry_label")&&r.size()!=1)throw new IOException("row shape");Map<String,String> sorted=new TreeMap<>(r);out.writeInt(sorted.size());for(Map.Entry<String,String> e:sorted.entrySet()){if(!valid(cat,e.getKey(),e.getValue()))throw new IOException("field");chars+=e.getValue().length();if(chars>250000)throw new IOException("text limit");out.writeUTF(e.getKey());out.writeUTF(e.getValue());}canonical.add(sorted);}}
  StringBuilder hash=new StringBuilder("provisional-");for(byte b:EvidenceStore.hash(bytes.toByteArray()))hash.append(String.format(Locale.ROOT,"%02x",b&255));String id=hash.toString(),time=Long.toString(at);List<List<String>> rows=new ArrayList<>();rows.add(row(id,cat,time,"","","","PROVISIONAL_SNAPSHOT"));int i=0;for(Map<String,String> fields:canonical){String rec="observation-"+(++i);rows.add(row(id,cat,time,rec,"","","PROVISIONAL_RECORD"));for(Map.Entry<String,String> f:fields.entrySet())rows.add(row(id,cat,time,rec,f.getKey(),f.getValue(),f.getKey().equals("rendered_entry_label")?"PROVISIONAL_LIST_LABEL":"PROVISIONAL_FIELD"));}return new ProvisionalCategorySnapshot(cat,records.size(),rows,bytes.toByteArray());
 }
 byte[] payload(){return payload.clone();}
 static ProvisionalCategorySnapshot decode(byte[] data)throws IOException{
  if(data==null||data.length<1||data.length>CategoryDraftArchive.LIMIT)throw new IOException("payload size");
  try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(data))){
   if(!"bf-provisional-category-v1".equals(in.readUTF()))throw new IOException("payload version");
   String cat=in.readUTF();long at=in.readLong();int n=in.readInt();if(!KEYS.containsKey(cat)||n<1||n>2500)throw new IOException("record count");
   List<Map<String,String>> records=new ArrayList<>();for(int i=0;i<n;i++){int count=in.readInt();if(count<1||count>KEYS.get(cat).size())throw new IOException("field count");Map<String,String> r=new LinkedHashMap<>();for(int j=0;j<count;j++)if(r.put(in.readUTF(),in.readUTF())!=null)throw new IOException("duplicate field");records.add(r);}
   if(in.read()!=-1)throw new IOException("trailing data");ProvisionalCategorySnapshot snap=create(cat,at,records);if(!Arrays.equals(data,snap.payload))throw new IOException("noncanonical payload");return snap;
  }
 }
 private static List<String> row(String id,String cat,String at,String rec,String key,String v,String status){return Collections.unmodifiableList(Arrays.asList(id,"UNVERIFIED",cat,at,"PROVISIONAL_PARTIAL",rec,rec.isEmpty()?"":at,key,v,key.isEmpty()?"":at,"MY_SUMMONER_RENDERED_PROVISIONAL",status));}
}

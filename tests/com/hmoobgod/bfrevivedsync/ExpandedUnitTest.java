package com.hmoobgod.bfrevivedsync;
import java.io.*;import java.util.*;
public final class ExpandedUnitTest {
 static int n;static void check(boolean b){if(!b)throw new AssertionError("check "+n);n++;}
 static final String L="/my-summoner/fixture-list",A="/my-summoner/fixture-a",B="/my-summoner/fixture-b";
 static final List<String> paths=Arrays.asList(A,B),labels=Arrays.asList("Fixture A","Fixture B");
 static GuidedUnitCollection fresh(){return new GuidedUnitCollection(L,paths,labels);}
 static Map<String,String> core(){Map<String,String> f=new LinkedHashMap<>();for(String k:GuidedUnitCollection.CORE)f.put(k,"123");return f;}
 static Map<String,String> extras(){Map<String,String> f=core();String[] vals={"Anima","Omni+2","1,200","480","30","40","10","100","9","10","123456","Raid squad 2; Squad 1"};for(int i=0;i<vals.length;i++)f.put(GuidedUnitCollection.OPTIONAL.get(i),vals[i]);return f;}
 static int version(byte[] bytes)throws IOException{return new DataInputStream(new ByteArrayInputStream(bytes)).readInt();}
 static boolean has(ProvisionalUnitSnapshot s,String field,String value){for(List<String> row:s.rows())if(row.get(7).equals(field)&&row.get(8).equals(value)&&row.get(11).equals("PROVISIONAL_FIELD"))return true;return false;}
 public static void main(String[] args)throws Exception{
  GuidedUnitCollection old=fresh();check(old.accept(A,core()));byte[] v1=old.checkpoint();check(version(v1)==0x42465031);old.compare(L,paths,labels);ProvisionalUnitSnapshot prior=old.provisionalSnapshot();
  GuidedUnitCollection c=fresh();check(c.restore(v1)==1);check(Arrays.equals(c.checkpoint(),v1));c.compare(L,paths,labels);check(c.provisionalSnapshot().rows().equals(prior.rows()));check(c.accept(B,extras()));byte[] v2=c.checkpoint();check(version(v2)==0x42465032);check(!new String(v2,java.nio.charset.StandardCharsets.ISO_8859_1).contains(A));
  GuidedUnitCollection restored=fresh();check(restored.restore(v2)==2);check(Arrays.equals(restored.checkpoint(),v2));check(restored.preview().contains("catalog_unit_id: 123456"));check(restored.preview().contains("sp_capacity: 100"));check(restored.compare(L,paths,labels));ProvisionalUnitSnapshot s=restored.provisionalSnapshot();check(s.details==2);check(s.rows().size()==29);check(!s.id().equals(prior.id()));
  for(String k:GuidedUnitCollection.OPTIONAL.subList(0,12))check(has(s,k,extras().get(k)));check(s.rows().stream().allMatch(r->r.get(1).equals("UNVERIFIED")&&r.get(4).equals("PROVISIONAL_PARTIAL")));check(!s.rows().toString().contains(A));check(!s.rows().toString().contains(L));
  for(String k:Arrays.asList("type","rarity","sp_spent","sp_capacity")){Map<String,String> bad=extras();bad.remove(k);check(!fresh().accept(A,bad));}
  for(String k:GuidedUnitCollection.OPTIONAL.subList(0,12)){Map<String,String> bad=extras();bad.put(k,"https://private.test/secret");check(!fresh().accept(A,bad));}
  Map<String,String> bad=extras();bad.put("sp_spent","101");check(!fresh().accept(A,bad));bad=extras();bad.put("copy_id","12345");check(!fresh().accept(A,bad));bad=extras();bad.remove("hp");check(!fresh().accept(A,bad));
  List<String> p=new ArrayList<>(),l=new ArrayList<>();for(int i=0;i<1500;i++){p.add("/my-summoner/fixture-"+i);l.add("Fixture");}GuidedUnitCollection big=new GuidedUnitCollection(L,p,l);for(String path:p)if(!big.accept(path,extras()))throw new AssertionError("large accept");byte[] large=big.checkpoint();check(large.length<GuidedUnitCollection.MAX_CHECKPOINT);check(new GuidedUnitCollection(L,p,l).restore(large)==1500);big.compare(L,p,l);check(big.provisionalSnapshot().rows().size()==30001);
  System.out.println(n+"/"+n+" expanded unit checks PASS");
 }
}

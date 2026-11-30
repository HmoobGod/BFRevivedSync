package com.hmoobgod.bfrevivedsync;
import java.io.*;import java.util.*;
public class CategorySyncTest {
 static int n;static void check(boolean b){if(!b)throw new AssertionError(n);n++;}
 static Map<String,String> fields(String... pairs){Map<String,String> m=new LinkedHashMap<>();for(int i=0;i<pairs.length;i+=2)m.put(pairs[i],pairs[i+1]);return m;}
 static ProvisionalCategorySnapshot make(String cat,String... pairs)throws IOException{return ProvisionalCategorySnapshot.create(cat,100,Collections.singletonList(fields(pairs)));}
 static void reject(String cat,String... pairs){try{make(cat,pairs);throw new AssertionError(n);}catch(IOException e){n++;}}
 static class Fake implements SheetsWriter.Transport{List<List<String>> rows=new ArrayList<>();int writes;Fake(){rows.add(SheetsSnapshot.HEADER);}public List<List<String>> readOwnedTab(){return new ArrayList<>(rows);}public void appendRaw(List<List<String>> r)throws IOException{writes++;if(r.get(0).get(2).equals("ITEMS"))throw new IOException();rows.addAll(r);}}
 public static void main(String[]a)throws Exception{ProvisionalCategorySnapshot s=make("SPHERES","name","Fixture","quantity","2"),i=make("ITEMS","name","Fixture","quantity","10"),q=make("SQUADS","name","Squad 1","leader","Fixture"),p=make("ACCOUNT","level","120","energy","10/100");
 for(ProvisionalCategorySnapshot x:Arrays.asList(s,i,q,p)){check(x.records==1);check(x.rows().size()==4);check(x.rows().stream().allMatch(r->r.size()==12&&r.get(1).equals("UNVERIFIED")&&r.get(4).equals("PROVISIONAL_PARTIAL")&&r.get(11).startsWith("PROVISIONAL_")));}
 check(s.rows().equals(make("SPHERES","quantity","2","name","Fixture").rows()));check(!s.rows().equals(i.rows()));check(make("ITEMS","rendered_entry_label","Fixture x 2").rows().get(2).get(11).equals("PROVISIONAL_LIST_LABEL"));
 reject("UNITS","name","Fixture");reject("SPHERES","quantity","1");reject("ITEMS","name","Fixture","quantity","unknown");reject("ITEMS","name","https://private.test/secret");reject("ACCOUNT","account_id","12");reject("ACCOUNT","gems","1/2");reject("SQUADS","rendered_entry_label","Fixture","name","Fixture");reject("SQUADS","rendered_entry_label","Fixture","cost","2");reject("SPHERES","name","Fixture","copy_id","123");
 Fake f=new Fake();SyncCoordinator c=new SyncCoordinator((x,y)->{throw new AssertionError("verified store");},new SheetsWriter(f));Map<String,String> r=c.publishProvisionalCategories(Arrays.asList(s,i,q,p));check(r.get("SPHERES").equals("WRITTEN"));check(r.get("ITEMS").equals("FAILED"));check(r.get("ACCOUNT").equals("WRITTEN"));check(r.get("SQUADS").equals("WRITTEN"));check(f.writes==4);check(c.publishProvisionalCategories(Arrays.asList(s,q,p)).values().stream().allMatch(v->v.equals("ALREADY_PRESENT")));check(f.writes==4);try{c.publishProvisionalCategories(Arrays.asList(s,s));throw new AssertionError();}catch(IllegalArgumentException e){n++;}check(f.writes==4);
 List<Map<String,String>> many=new ArrayList<>();for(int k=0;k<1500;k++)many.add(fields("name","Fixture","quantity","1"));check(ProvisionalCategorySnapshot.create("ITEMS",1,many).rows().size()==4501);
 System.out.println(n+"/"+n+" category sync checks PASS");}
}

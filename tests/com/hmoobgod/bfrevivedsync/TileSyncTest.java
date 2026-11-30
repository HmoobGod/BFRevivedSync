package com.hmoobgod.bfrevivedsync;
import java.io.*;import java.util.*;
public final class TileSyncTest {
 static int n;static void check(boolean b){if(!b)throw new AssertionError(n);n++;}interface Work{void run()throws IOException;}static void reject(Work w){try{w.run();throw new AssertionError(n);}catch(IOException e){n++;}}
 static Map<String,String> fields(String... a){Map<String,String> m=new LinkedHashMap<>();for(int i=0;i<a.length;i+=2)m.put(a[i],a[i+1]);return m;}
 static ProvisionalCategorySnapshot make(int total,long at,List<Map<String,String>> rows)throws IOException{return ProvisionalCategorySnapshot.createTileTab("SPHERES","Spheres",total==0,at,rows,total);}
 static boolean has(ProvisionalCategorySnapshot s,String field,String value){return s.rows().stream().anyMatch(r->r.get(7).equals(field)&&r.get(8).equals(value));}
 public static void main(String[] args)throws Exception{
  List<Map<String,String>> rows=Arrays.asList(fields("name","Fixture","name_source","VISIBLE_ACCESSIBILITY_LABEL","visible_numeric_text","2"),fields("name","Fixture 2","name_source","VISIBLE_ACCESSIBILITY_LABEL","quantity","4"),fields("rendered_entry_label","Fixture 3"));
  ProvisionalCategorySnapshot s=make(24,123,rows),full=make(3,123,rows);check(s.records==3);check(s.visibleRows==24);check(has(s,"unresolved_visible_rows","21"));check(has(s,"visible_rows_detected","24"));check(has(s,"visible_numeric_text","2"));check(has(s,"quantity","4"));check(!has(s,"quantity","2"));check(s.draftKey().endsWith("partial rows"));check(!s.draftKey().equals(full.draftKey()));check(s.sameObservation(make(24,456,rows)));check(!s.sameObservation(make(23,123,rows)));check(s.rows().equals(ProvisionalCategorySnapshot.decode(s.payload()).rows()));
  byte[] archive=CategoryDraftArchive.encode(Arrays.asList(s,full));check(CategoryDraftArchive.decode(archive).size()==2);check(Arrays.equals(archive,CategoryDraftArchive.encode(CategoryDraftArchive.decode(archive).values())));check(make(0,123,Collections.emptyList()).noVisibleRows);
  reject(()->make(2,123,rows));reject(()->make(2501,123,rows));reject(()->make(24,123,Collections.emptyList()));reject(()->make(1,123,Collections.singletonList(fields("name","Fixture","visible_numeric_text","x"))));reject(()->make(1,123,Collections.singletonList(fields("name","Fixture","name_source","invented"))));reject(()->make(1,123,Collections.singletonList(fields("name","https://private.test"))));reject(()->make(1,123,Collections.singletonList(fields("rendered_entry_label","Fixture","visible_numeric_text","2"))));
  System.out.println(n+"/"+n+" tile snapshot checks PASS");
 }
}

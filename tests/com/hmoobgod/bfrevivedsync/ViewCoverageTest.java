package com.hmoobgod.bfrevivedsync;
import java.util.*;import java.io.*;
public final class ViewCoverageTest {
 static int n; static void check(boolean b){if(!b)throw new AssertionError(n);n++;}
 static Map<String,String> named(String name){Map<String,String> r=new LinkedHashMap<>();r.put("name",name);r.put("quantity","2");return r;}
 static ProvisionalCategorySnapshot view(long at,List<Map<String,String>> rows)throws IOException{return ProvisionalCategorySnapshot.createObservedTab("SPHERES","Spheres 32",false,at,rows,rows.size(),true);}
 static boolean has(ProvisionalCategorySnapshot s,String k){return s.rows().stream().anyMatch(r->r.get(7).equals(k));}
 public static void main(String[] args)throws Exception{
  Map<String,String> anonymous=Collections.singletonMap("rendered_entry_label","1 worn");
  List<Map<String,String>> a=Arrays.asList(named("A"),named("B"),anonymous,anonymous),b=Arrays.asList(named("B"),named("C"),anonymous);
  ProvisionalCategorySnapshot old=view(10,a),first=old.asObservedView(),second=view(11,b).asObservedView(),repeat=view(99,a).asObservedView();
  check(old.canPreserveView());check(first.records==4);check(first.identifiedRows==2);check(first.displayedTabCount==32);check(first.visibleRows==4);check(first.draftKey().contains("observed view"));check(has(first,"rendered_view_fingerprint"));check(first.rows().stream().allMatch(r->r.get(4).equals("PROVISIONAL_PARTIAL")));check(!first.draftKey().equals(second.draftKey()));check(first.draftKey().equals(repeat.draftKey()));check(first.sameObservation(repeat));check(first.sameRenderedView(old));check(!first.sameRenderedView(second));check(!old.draftKey().equals(first.draftKey()));check(!has(old,"rendered_view_fingerprint"));check(Arrays.equals(first.payload(),ProvisionalCategorySnapshot.decode(first.payload()).payload()));check(Arrays.equals(old.payload(),ProvisionalCategorySnapshot.decode(old.payload()).payload()));
  Map<String,ProvisionalCategorySnapshot> archive=CategoryDraftArchive.decode(CategoryDraftArchive.encode(Arrays.asList(old,first,second)));check(archive.size()==3);check(archive.get(first.draftKey()).rows().equals(first.rows()));check(archive.get(second.draftKey()).rows().equals(second.rows()));
  check(first.sameRenderedView(view(22,a)));check(!first.sameRenderedView(view(22,Arrays.asList(named("B"),named("A"),anonymous,anonymous))));
  ProvisionalCategorySnapshot detail=ProvisionalCategorySnapshot.createObservedTab("SPHERES","Detail ID 1",false,10,Collections.singletonList(named("A")),1,true);check(!detail.canPreserveView());try{detail.asObservedView();throw new AssertionError();}catch(IOException expected){n++;}
  Map<String,String> link=new LinkedHashMap<>(anonymous);link.put("catalog_item_id","123");link.put("catalog_match_source",PublicItemCatalog.LINK);ProvisionalCategorySnapshot linked=view(1,Collections.singletonList(link)).asObservedView();check(linked.identifiedRows==1);check(has(linked,"catalog_item_id"));check(!has(linked,"quantity"));check(has(linked,"rendered_entry_label"));
  check(CategoryDraftArchive.prepareDraft(view(50,a),Arrays.asList(old,second))==null);check(CategoryDraftArchive.prepareDraft(view(50,b),Arrays.asList(old,second))==null);check(CategoryDraftArchive.prepareDraft(view(50,b),Collections.singletonList(old)).draftKey().equals(second.draftKey()));check(CategoryDraftArchive.prepareDraft(detail,Arrays.asList(old,second))==detail);
  System.out.println(n+"/"+n+" preserved view checks PASS");
 }
}

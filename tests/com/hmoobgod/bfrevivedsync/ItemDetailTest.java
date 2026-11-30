package com.hmoobgod.bfrevivedsync;
import java.util.*;
public final class ItemDetailTest {
 static int n;static void check(boolean b){if(!b)throw new AssertionError(n);n++;}
 public static void main(String[] args)throws Exception{
  String list="/my-summoner/list",path="/my-summoner/detail";
  GuidedUnitCollection c=new GuidedUnitCollection(list,Collections.singletonList(path),Collections.singletonList("Fixture"));
  Map<String,String> f=new LinkedHashMap<>();for(String k:GuidedUnitCollection.CORE)f.put(k,"1");f.put("equipped_sphere_names","Fixture A; Fixture B");check(c.accept(path,f));byte[] bytes=c.checkpoint();GuidedUnitCollection r=new GuidedUnitCollection(list,Collections.singletonList(path),Collections.singletonList("Fixture"));check(r.restore(bytes)==1);check(Arrays.equals(bytes,r.checkpoint()));check(r.compare(list,Collections.singletonList(path),Collections.singletonList("Fixture")));check(r.provisionalSnapshot().rows().stream().anyMatch(row->row.get(7).equals("equipped_sphere_names")&&row.get(8).equals("Fixture A; Fixture B")));
  for(String bad:Arrays.asList("","1","A; B; C","https://private.test","A; ","A;B","A\nB","password"))check(!GuidedUnitCollection.validField("equipped_sphere_names",bad));check(GuidedUnitCollection.validField("equipped_sphere_names","Fixture; Fixture"));
  Map<String,String> item=new LinkedHashMap<>();item.put("name","Fixture");item.put("quantity","2");item.put("catalog_item_id","123");item.put("catalog_match_source",PublicItemCatalog.LINK);
  ProvisionalCategorySnapshot detail=ProvisionalCategorySnapshot.createTileTab("SPHERES","Detail 123",false,123,Collections.singletonList(item),1);check(detail.rows().stream().anyMatch(row->row.get(7).equals("quantity")&&row.get(8).equals("2")));check(detail.rows().equals(ProvisionalCategorySnapshot.decode(detail.payload()).rows()));ProvisionalCategorySnapshot grid=ProvisionalCategorySnapshot.createTileTab("SPHERES","Spheres",false,124,Collections.singletonList(item),1);check(!detail.draftKey().equals(grid.draftKey()));check(CategoryDraftArchive.decode(CategoryDraftArchive.encode(Arrays.asList(grid,detail))).size()==2);
  System.out.println(n+"/"+n+" item detail integration checks PASS");
 }
}

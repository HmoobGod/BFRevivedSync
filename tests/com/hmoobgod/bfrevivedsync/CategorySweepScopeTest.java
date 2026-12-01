package com.hmoobgod.bfrevivedsync;
import java.util.*;
public final class CategorySweepScopeTest {
 static int n;static void check(boolean ok){if(!ok)throw new AssertionError("check "+n);n++;}
 static ProvisionalCategorySnapshot snap(String cat,String tab,String label,long at)throws Exception{return ProvisionalCategorySnapshot.createTab(cat,tab,false,at,Collections.singletonList(Collections.singletonMap("rendered_entry_label",label)));}
 public static void main(String[] args)throws Exception{
  ProvisionalCategorySnapshot a=snap("ITEMS","Materials 55","A",1),b=snap("ITEMS","Materials 55","B",2);
  CategorySweepScope scope=CategorySweepScope.begin(a,"parser",false);check(scope!=null);check(scope.accepts(a,"parser",false));check(scope.accepts(b,"parser",false));check(!scope.accepts(b,"other",false));check(!scope.accepts(b,"parser",true));check(!scope.accepts(snap("SPHERES","Materials 55","B",2),"parser",false));check(!scope.accepts(snap("ITEMS","Materials 56","B",2),"parser",false));check(!scope.accepts(snap("ITEMS",null,"B",2),"parser",false));check(CategorySweepScope.begin(a,"parser",true)==null);check(CategorySweepScope.begin(a,"",false)==null);check(CategorySweepScope.begin(snap("ITEMS","Detail ID 1","B",2),"parser",false)==null);check(CategorySweepScope.begin(ProvisionalCategorySnapshot.createTab("ITEMS","Materials 55",true,1,Collections.emptyList()),"parser",false)==null);check(CategorySweepScope.begin(ProvisionalCategorySnapshot.create("ACCOUNT",1,Collections.singletonList(Collections.singletonMap("level","10"))),"parser",false)==null);
  check(CategorySweepScope.begin(snap("SQUADS",null,"Squad 1",1),"parser",false)!=null);
  Map<String,ProvisionalCategorySnapshot> prior=AutomaticCategoryCapture.stage(a,Collections.emptyMap());Map<String,ProvisionalCategorySnapshot> next=AutomaticCategoryCapture.stage(b,prior);check(prior.size()==1);check(next.size()==2);check(AutomaticCategoryCapture.stage(a,next).size()==2);check(CategoryDraftArchive.decode(CategoryDraftArchive.encode(next.values())).size()==2);
  check(next.values().stream().anyMatch(s->s.rows().equals(a.rows())));check(next.values().stream().anyMatch(s->s.rows().equals(b.rows())));
  System.out.println(n+"/"+n+" category sweep scope/archive checks PASS");
 }
}

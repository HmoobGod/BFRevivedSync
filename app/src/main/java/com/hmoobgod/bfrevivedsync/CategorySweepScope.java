package com.hmoobgod.bfrevivedsync;
import java.util.Objects;
import java.util.Set;
/** Exact parser + category/tab scope for one explicitly initiated foreground sweep.
 * Never a proof of ownership, completeness, or unique item membership. */
final class CategorySweepScope {
 final String category,tab,parser;
 private CategorySweepScope(ProvisionalCategorySnapshot s,String parser){category=s.category;tab=s.tab;this.parser=parser;}
 static CategorySweepScope begin(ProvisionalCategorySnapshot s,String parser,boolean ownerSelected){
  if(s==null||ownerSelected||s.noVisibleRows||s.records==0||parser==null||parser.isEmpty()||!("ITEMS".equals(s.category)||"SPHERES".equals(s.category)||"SQUADS".equals(s.category))||s.tab!=null&&s.tab.startsWith("Detail "))return null;
  return new CategorySweepScope(s,parser);
 }
 /** Bounded once-per-view automatic scroll admission for an explicitly enabled browse session.
  * The key never leaves memory. User-initiated Sync All can rescan a previously visited view. */
 boolean claimBrowseVisit(Set<String> visited){
  if(visited==null||visited.size()>=32)return false;
  return visited.add(category+"\n"+(tab==null?"":tab));
 }
 boolean accepts(ProvisionalCategorySnapshot s,String parser,boolean ownerSelected){
  return begin(s,parser,ownerSelected)!=null&&category.equals(s.category)&&Objects.equals(tab,s.tab)&&this.parser.equals(parser);
 }
}

package com.hmoobgod.bfrevivedsync;
import java.io.*;import java.util.*;
/** Per-tab visible name evidence, not server item identity. Never add across tabs or infer absent quantities. */
final class R52ItemSweep {
 static final class Frame {
  final String tab;final int expected;final double top,extent,viewport;final boolean bottom;final Map<String,Map<String,String>> rows;
  Frame(String tab,int expected,double top,double extent,double viewport,boolean bottom,List<Map<String,String>> records)throws IOException{
   if(tab==null||!tab.matches("(?:Usable|Materials|Spheres|Evolution|Other) [0-9]{1,4}")||expected!=Integer.parseInt(tab.substring(tab.lastIndexOf(' ')+1))||expected<0||expected>2500||!Double.isFinite(top)||!Double.isFinite(extent)||!Double.isFinite(viewport)||viewport<48||top<0||extent<0||extent>10000000||top>extent+2||bottom!=(top>=extent-2)||records.size()>expected||records.isEmpty()&&expected!=0)throw new IOException("INVALID_ITEM_WINDOW");
   this.tab=tab;this.expected=expected;this.top=top;this.extent=extent;this.viewport=viewport;this.bottom=bottom;
   Map<String,Map<String,String>> m=new LinkedHashMap<>();for(Map<String,String> r:records){String name=r.get("name"),q=r.get("quantity"),w=r.get("worn_quantity");if(!PublicItemCatalog.label(name)||q==null||!q.matches("[0-9]{1,12}")||w!=null&&!w.matches("[0-9]{1,12}")||r.size()!=(w==null?2:3)||m.containsKey(name))throw new IOException("AMBIGUOUS_ITEM_ROW");Map<String,String> row=new TreeMap<>(r);row.put("quantity_source","VISIBLE_OWNED_LABEL");m.put(name,Collections.unmodifiableMap(row));}rows=Collections.unmodifiableMap(m);
  }
  boolean same(Frame f){return f!=null&&tab.equals(f.tab)&&expected==f.expected&&Math.abs(top-f.top)<=.1&&Math.abs(extent-f.extent)<=.1&&Math.abs(viewport-f.viewport)<=.1&&bottom==f.bottom&&rows.equals(f.rows);}
 }
 private Frame last;private int steps;private boolean complete;private final Map<String,Map<String,String>> rows=new TreeMap<>();
 int count(){return rows.size();}
 boolean accept(Frame f)throws IOException{
  if(complete||steps>=300)throw new IOException("ITEM_SCAN_LIMIT");
  if(last==null&&f.top>2)throw new IOException("ITEM_NOT_AT_TOP");
  if(last!=null){if(!last.tab.equals(f.tab)||last.expected!=f.expected)throw new IOException("TAB_OR_COUNT_CHANGED");if(f.top<=last.top+.1||f.top-last.top>Math.floor(last.viewport*.35)+2)throw new IOException("ITEM_SCROLL_CHANGED");if(Collections.disjoint(last.rows.keySet(),f.rows.keySet()))throw new IOException("ITEM_OVERLAP_MISSING");}
  Map<String,Map<String,String>> next=new TreeMap<>(rows);for(Map.Entry<String,Map<String,String>> e:f.rows.entrySet()){Map<String,String> prev=next.putIfAbsent(e.getKey(),e.getValue());if(prev!=null&&!prev.equals(e.getValue()))throw new IOException("ITEM_QUANTITY_CHANGED");}
  if(next.size()>f.expected)throw new IOException("ITEM_COUNT_EXCEEDED");if(f.bottom&&next.size()!=f.expected)throw new IOException("ITEM_INCOMPLETE_AT_BOTTOM");
  rows.clear();rows.putAll(next);last=f;steps++;complete=f.bottom&&rows.size()==f.expected;return complete;
 }
 ProvisionalCategorySnapshot snapshot(long at)throws IOException{if(!complete)throw new IOException("ITEM_INCOMPLETE");String cat=last.tab.startsWith("Spheres ")?"SPHERES":"ITEMS";return ProvisionalCategorySnapshot.createObservedTab(cat,last.tab,rows.isEmpty(),at,new ArrayList<>(rows.values()),rows.size(),true);}
}

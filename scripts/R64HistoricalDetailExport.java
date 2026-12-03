package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
/** CLI for pinned private archive replay. Reuse exact native snapshot serialization; no network. */
public final class R64HistoricalDetailExport {
 private static final class Detail {final long at;final Map<String,String> fields=new TreeMap<>();Detail(long at){this.at=at;}}
 private static String quote(String s){StringBuilder b=new StringBuilder("\"");for(int i=0;i<s.length();i++){char c=s.charAt(i);if(c=='\\'||c=='\"')b.append('\\').append(c);else if(c<32)b.append(String.format(Locale.ROOT,"\\u%04x",(int)c));else b.append(c);}return b.append('"').toString();}
 public static void main(String[] args)throws Exception{
  if(args.length!=0)throw new IOException("Read validated replay TSV from stdin");
  Map<String,Detail> records=new TreeMap<>();int n=0;
  try(BufferedReader in=new BufferedReader(new InputStreamReader(System.in,StandardCharsets.UTF_8))){String l;while((l=in.readLine())!=null){if(++n>200||l.length()>1024)throw new IOException("Replay bounds");String[] f=l.split("\t",-1);if(f.length!=4||!f[0].matches("[0-9]{13}")||!f[1].matches("[0-9]{1,32}"))throw new IOException("Replay shape");long at=Long.parseLong(f[0]);if(at<1796083200000L||at>=1796169600000L)throw new IOException("Replay UTC date");Detail d=records.computeIfAbsent(f[1],k->new Detail(at));if(d.at!=at||d.fields.putIfAbsent(f[2],f[3])!=null)throw new IOException("Replay conflict");}}
  if(records.size()!=7)throw new IOException("Replay detail count");
  List<ProvisionalCategorySnapshot> drafts=new ArrayList<>();for(Map.Entry<String,Detail> e:records.entrySet()){String id=e.getKey();Detail d=e.getValue();if(!id.equals(d.fields.get("detail_copy_id")))throw new IOException("Replay copy ID");ProvisionalCategorySnapshot s=R54OpenedEvidence.create("https://bfrevive.net/my-summoner/units/"+id,"UNIT_DETAILS","Unit copy "+id,Collections.singletonList(d.fields),d.at);if(!ProvisionalCategorySnapshot.decode(s.payload()).rows().equals(s.rows()))throw new IOException("Replay canonical readback");drafts.add(s);}
  drafts.sort(Comparator.comparingLong(ProvisionalCategorySnapshot::observedAt));Map<String,ProvisionalCategorySnapshot> restored=CategoryDraftArchive.decode(CategoryDraftArchive.encode(drafts));if(restored.size()!=7)throw new IOException("Archive readback");
  StringBuilder out=new StringBuilder("{\"scope\":\"HISTORICAL_RENDERED_DETAIL_EVIDENCE_NOT_CURRENT\",\"archive_sha256\":\"62b735f13421302b574dfa689804413009b341036f1f1daa489805aff2d5d50b\",\"snapshots\":7,\"rows\":[");boolean first=true;
  for(ProvisionalCategorySnapshot s:drafts)for(List<String> r:s.rows()){if(!first)out.append(',');first=false;out.append('[');for(int i=0;i<r.size();i++){if(i>0)out.append(',');out.append(quote(r.get(i)));}out.append(']');}
  System.out.println(out.append("]}").toString());
 }
}

package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;
import java.security.MessageDigest;
/** Private provisional drafts. No verified account binding. Explicit same-account review required after restore. */
final class CategoryDraftArchive {
 static final int LIMIT=4*1024*1024;
 static final int MAX_DRAFTS=2048;
 /** New visible windows stay separate; identical existing observations retain their original IDs and times. */
 static ProvisionalCategorySnapshot prepareDraft(ProvisionalCategorySnapshot candidate,Collection<ProvisionalCategorySnapshot> existing)throws IOException{
  if(!candidate.canPreserveView())return candidate;
  ProvisionalCategorySnapshot view=candidate.asObservedView();
  for(ProvisionalCategorySnapshot prior:existing)if(view.sameRenderedView(prior))return null;
  return view;
 }
 static byte[] encode(Collection<ProvisionalCategorySnapshot> drafts)throws IOException{
  if(drafts==null||drafts.size()>MAX_DRAFTS)throw new IOException("draft count");
  TreeMap<String,ProvisionalCategorySnapshot> sorted=new TreeMap<>();
  for(ProvisionalCategorySnapshot s:drafts)if(s==null||sorted.put(s.draftKey(),s)!=null)throw new IOException("duplicate category");
  ByteArrayOutputStream b=new ByteArrayOutputStream();try(DataOutputStream out=new DataOutputStream(b)){out.writeInt(sorted.size()>32||sorted.values().stream().anyMatch(ProvisionalCategorySnapshot::retained)?0x42464333:sorted.values().stream().anyMatch(s->s.tab!=null)?0x42464332:0x42464331);out.writeInt(sorted.size());for(ProvisionalCategorySnapshot s:sorted.values()){byte[] p=s.payload();out.writeInt(p.length);out.write(p);if(b.size()>LIMIT-32)throw new IOException("draft limit");}}
  byte[] body=b.toByteArray();b.write(EvidenceStore.hash(body));return b.toByteArray();
 }
 static Map<String,ProvisionalCategorySnapshot> decode(byte[] data)throws IOException{
  if(data==null||data.length<40||data.length>LIMIT)throw new IOException("archive size");byte[] body=Arrays.copyOf(data,data.length-32);
  if(!MessageDigest.isEqual(EvidenceStore.hash(body),Arrays.copyOfRange(data,body.length,data.length)))throw new IOException("checksum");
  Map<String,ProvisionalCategorySnapshot> result=new LinkedHashMap<>();try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(body))){int version=in.readInt();if(version!=0x42464331&&version!=0x42464332&&version!=0x42464333)throw new IOException("version");int n=in.readInt();if(n<0||n>(version==0x42464331?4:version==0x42464332?32:MAX_DRAFTS))throw new IOException("count");for(int i=0;i<n;i++){int len=in.readInt();if(len<1||len>in.available())throw new IOException("length");byte[] payload=new byte[len];in.readFully(payload);ProvisionalCategorySnapshot s=ProvisionalCategorySnapshot.decode(payload);if(version==0x42464331&&s.tab!=null||result.put(s.draftKey(),s)!=null)throw new IOException("duplicate category");}if(in.read()!=-1)throw new IOException("trailing bytes");}return Collections.unmodifiableMap(result);
 }
}

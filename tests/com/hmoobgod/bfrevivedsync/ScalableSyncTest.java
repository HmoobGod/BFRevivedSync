package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;
public final class ScalableSyncTest {
 static int n;static void check(boolean b){if(!b)throw new AssertionError("check "+n);n++;}
 interface Work {void run()throws IOException;}
 static void reject(Work w){try{w.run();throw new AssertionError("expected reject");}catch(IOException|IllegalArgumentException e){n++;}}
 static ProvisionalCategorySnapshot draft(int i)throws IOException{return ProvisionalCategorySnapshot.createTileTab(i%2==0?"ITEMS":"SPHERES","Detail ID "+(i+1),false,123,Collections.singletonList(Collections.singletonMap("name","Fixture "+i)),1);}
 static List<ProvisionalCategorySnapshot> drafts(int count)throws IOException{List<ProvisionalCategorySnapshot> d=new ArrayList<>();for(int i=0;i<count;i++)d.add(draft(i));return d;}
 static class Fake implements SheetsWriter.Transport {
  final List<List<String>> rows=new ArrayList<>();int reads,writes;int failRead=-1,failWrite=-1;boolean commitOnFailure,partial;long largest;int largestIds;
  Fake(){rows.add(SheetsSnapshot.HEADER);}
  public List<List<String>> readOwnedTab(){throw new AssertionError("unfiltered read");}
  public List<List<String>> readForSnapshots(Set<String> ids)throws IOException{reads++;largestIds=Math.max(largestIds,ids.size());if(reads==failRead)throw new IOException("read");List<List<String>> r=new ArrayList<>();r.add(rows.get(0));for(int i=1;i<rows.size();i++)if(ids.contains(rows.get(i).get(0)))r.add(rows.get(i));return r;}
  public void appendRaw(List<List<String>> r)throws IOException{writes++;largest=Math.max(largest,SheetsWriter.estimatedJsonBytes(r));if(writes==failWrite){if(commitOnFailure)rows.addAll(partial?r.subList(0,1):r);throw new IOException("uncertain");}rows.addAll(r);}
 }
 static Map<String,String> sync(Fake f,List<ProvisionalCategorySnapshot> d){return new SyncCoordinator((a,c)->{throw new AssertionError("verified store");},new SheetsWriter(f)).publishCapturedGrouped(null,d);}
 static long count(Map<String,String> r,String status){return r.values().stream().filter(status::equals).count();}
 public static void main(String[] args)throws Exception{
  List<ProvisionalCategorySnapshot> d=drafts(1500);byte[] bytes=CategoryDraftArchive.encode(d);Map<String,ProvisionalCategorySnapshot> restored=CategoryDraftArchive.decode(bytes);
  check(restored.size()==1500);check(bytes.length<CategoryDraftArchive.LIMIT);check(Arrays.equals(bytes,CategoryDraftArchive.encode(restored.values())));check(restored.get(d.get(1499).draftKey()).rows().equals(d.get(1499).rows()));
  check(new DataInputStream(new ByteArrayInputStream(bytes)).readInt()==0x42464333);byte[] old=CategoryDraftArchive.encode(d.subList(0,32));check(new DataInputStream(new ByteArrayInputStream(old)).readInt()==0x42464332);check(Arrays.equals(old,CategoryDraftArchive.encode(CategoryDraftArchive.decode(old).values())));reject(()->CategoryDraftArchive.encode(drafts(2049)));byte[] corrupt=bytes.clone();corrupt[50]^=1;reject(()->CategoryDraftArchive.decode(corrupt));
  Fake f=new Fake();Map<String,String> r=sync(f,d);check(count(r,"WRITTEN")==1500);check(r.get("UNITS").equals("NOT_CAPTURED"));check(f.writes==12);check(f.reads==24);check(f.largestIds<=128);check(f.largest<=SheetsWriter.MAX_GROUP_BYTES);int length=f.rows.size();r=sync(f,d);check(count(r,"ALREADY_PRESENT")==1500);check(f.writes==12);check(f.reads==36);check(f.rows.size()==length);check(SyncCoordinator.capturedSummary(r).contains("ALREADY_PRESENT=1500"));
  List<ProvisionalCategorySnapshot> small=d.subList(0,130);Fake conflict=new Fake();conflict.rows.add(d.get(0).rows().get(0));r=sync(conflict,small);check(r.get(d.get(0).draftKey()).equals("CONFLICT"));check(count(r,"WRITTEN")==129);check(conflict.writes==2);
  Fake ambiguous=new Fake();ambiguous.failWrite=1;ambiguous.commitOnFailure=true;r=sync(ambiguous,small);check(count(r,"WRITTEN")==130);check(ambiguous.writes==2);
  Fake missing=new Fake();missing.failWrite=1;r=sync(missing,small);check(count(r,"UNCONFIRMED")==128);check(count(r,"NOT_ATTEMPTED")==2);check(missing.writes==1);r=sync(missing,small);check(count(r,"WRITTEN")==130);check(missing.writes==3);
  Fake partial=new Fake();partial.failWrite=1;partial.commitOnFailure=true;partial.partial=true;r=sync(partial,small);check(count(r,"CONFLICT")==1);check(count(r,"UNCONFIRMED")==127);check(count(r,"NOT_ATTEMPTED")==2);check(partial.writes==1);r=sync(partial,small);check(count(r,"CONFLICT")==1);check(count(r,"WRITTEN")==129);
  Fake unreadable=new Fake();unreadable.failRead=1;r=sync(unreadable,small);check(count(r,"READ_FAILED")==128);check(count(r,"NOT_ATTEMPTED")==2);check(unreadable.writes==0);
  Fake after=new Fake();after.failRead=2;r=sync(after,small);check(count(r,"UNCONFIRMED")==128);check(after.writes==1);r=sync(after,small);check(count(r,"ALREADY_PRESENT")==128);check(count(r,"WRITTEN")==2);check(after.writes==2);
  Fake invalid=new Fake();reject(()->sync(invalid,Arrays.asList(d.get(0),d.get(0))));check(invalid.reads==0&&invalid.writes==0);
  List<Map<String,String>> largeRows=new ArrayList<>();for(int i=0;i<2500;i++)largeRows.add(Collections.singletonMap("name","Fixture"));ProvisionalCategorySnapshot large=ProvisionalCategorySnapshot.createTileTab("ITEMS","Large",false,123,largeRows,2500);check(SheetsWriter.estimatedJsonBytes(large.rows())>SheetsWriter.MAX_GROUP_BYTES);Fake oversize=new Fake();r=sync(oversize,Arrays.asList(large,d.get(0)));check(r.get(large.draftKey()).equals("PAYLOAD_LIMIT"));check(r.get(d.get(0).draftKey()).equals("WRITTEN"));check(oversize.writes==1);
  System.out.println(n+"/"+n+" scalable sync checks PASS; 1500 drafts: 12 appends, 24 scan calls; retry: 0 new appends");
 }
}

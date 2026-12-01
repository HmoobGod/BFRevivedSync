package com.hmoobgod.bfrevivedsync;
import java.util.*;import java.io.*;
public final class RetainedCategoryTest {
 static int n;static void check(boolean ok){if(!ok)throw new AssertionError("check "+n);n++;}
 static ProvisionalCategorySnapshot account(long at,String level)throws IOException{return ProvisionalCategorySnapshot.create("ACCOUNT",at,Collections.singletonList(Collections.singletonMap("level",level)));}
 static Map<String,ProvisionalCategorySnapshot> add(Map<String,ProvisionalCategorySnapshot> m,ProvisionalCategorySnapshot s)throws IOException{return AutomaticCategoryCapture.stage(s,m);}
 public static void main(String[] args)throws Exception{
  ProvisionalCategorySnapshot a=account(100,"10"),b=account(200,"11"),c=account(300,"12");
  Map<String,ProvisionalCategorySnapshot> one=add(Collections.emptyMap(),a),two=add(one,b),three=add(two,c);
  check(one.size()==1&&two.size()==2&&three.size()==3);check(one.get("ACCOUNT")==a);check(three.get("ACCOUNT")==a);
  ProvisionalCategorySnapshot retained=two.values().stream().filter(ProvisionalCategorySnapshot::retained).findFirst().get();
  check(retained.rows().equals(b.rows()));check(retained.sameEvidence(b));check(!retained.sameEvidence(a));check(retained.draftKey().equals(account(999,"11").retainDistinct().draftKey()));
  check(add(three,account(400,"11")).equals(three));check(add(three,account(500,"10")).equals(three));
  byte[] bytes=CategoryDraftArchive.encode(three.values());check(java.nio.ByteBuffer.wrap(bytes).getInt()==0x42464333);
  Map<String,ProvisionalCategorySnapshot> restored=CategoryDraftArchive.decode(bytes);check(restored.size()==3);check(Arrays.equals(bytes,CategoryDraftArchive.encode(restored.values())));check(restored.get(retained.draftKey()).rows().equals(b.rows()));check(Arrays.equals(restored.get("ACCOUNT").payload(),a.payload()));check(add(restored,account(600,"12")).equals(restored));
  ProvisionalSyncTest.Fake remote=new ProvisionalSyncTest.Fake();SheetsWriter w=new SheetsWriter(remote);check(w.publishProvisionalGrouped(new ArrayList<>(one.values())).containsValue("WRITTEN"));int writes=remote.writes;Map<String,String> outcomes=w.publishProvisionalGrouped(new ArrayList<>(restored.values()));check(outcomes.containsValue("ALREADY_PRESENT")&&outcomes.containsValue("WRITTEN"));check(remote.writes==writes+1);check(w.publishProvisionalGrouped(new ArrayList<>(restored.values())).values().stream().allMatch("ALREADY_PRESENT"::equals));check(remote.writes==writes+1);
  Map<String,String> row=Collections.singletonMap("rendered_entry_label","Squad 1");Map<String,ProvisionalCategorySnapshot> squad=add(three,ProvisionalCategorySnapshot.createTab("SQUADS","Normal",false,500,Collections.singletonList(row)));check(squad.size()==4);
  squad=add(squad,ProvisionalCategorySnapshot.createTab("SQUADS","Normal",false,600,Arrays.asList(row,row)));check(squad.size()==5);check(squad.values().stream().anyMatch(s->s.retained()&&s.records==2));check(CategoryDraftArchive.decode(CategoryDraftArchive.encode(squad.values())).size()==5);
  try{retained.retainDistinct();throw new AssertionError();}catch(IOException expected){n++;}
  byte[] broken=bytes.clone();broken[20]^=1;try{CategoryDraftArchive.decode(broken);throw new AssertionError();}catch(IOException expected){n++;}
  System.out.println(n+"/"+n+" retained generic category checks PASS");
 }
}

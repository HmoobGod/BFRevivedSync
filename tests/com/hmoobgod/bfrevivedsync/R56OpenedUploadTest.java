package com.hmoobgod.bfrevivedsync;
import java.util.*;
public final class R56OpenedUploadTest {
 static int checks;
 static void check(boolean b){checks++;if(!b)throw new AssertionError("check "+checks);}
 static ProvisionalCategorySnapshot account(long t,String g)throws Exception{return ProvisionalCategorySnapshot.create("ACCOUNT",t,Collections.singletonList(Collections.singletonMap("gems",g)));}
 public static void main(String[] args)throws Exception{
  ProvisionalCategorySnapshot a=account(100,"10"),b=account(200,"20"),c=account(300,"10"),d=account(400,"10");
  check(R56OpenedUpload.select(c,Arrays.asList(a,b))==a);check(R56OpenedUpload.select(c,Arrays.asList(b))==null);check(R56OpenedUpload.select(c,Arrays.asList(a,b,c))==c);check(R56OpenedUpload.select(c,Arrays.asList(d))==null);check(R56OpenedUpload.select(null,Arrays.asList(a))==null);check(R56OpenedUpload.select(c,Collections.emptyList())==null);check(R56OpenedUpload.select(c,null)==null);
  Map<String,ProvisionalCategorySnapshot> staged=AutomaticCategoryCapture.stageCurrent(a,Collections.emptyMap());staged=AutomaticCategoryCapture.stageCurrent(b,staged);staged=AutomaticCategoryCapture.stageCurrent(c,staged);ProvisionalCategorySnapshot chosen=R56OpenedUpload.select(c,staged.values());check(chosen!=null&&chosen.observedAt()==300&&chosen.sameEvidence(c));
  staged=CategoryDraftArchive.decode(CategoryDraftArchive.encode(staged.values()));chosen=R56OpenedUpload.select(d,staged.values());check(chosen!=null&&chosen.observedAt()==300);check(!chosen.rows().get(0).get(0).equals(d.rows().get(0).get(0)));
  System.out.println("R56 exact durable selection: "+checks+"/"+checks+" PASS");
 }
}

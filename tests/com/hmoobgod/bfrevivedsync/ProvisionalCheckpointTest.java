package com.hmoobgod.bfrevivedsync;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
public class ProvisionalCheckpointTest {
    static int n;static void check(boolean b){if(!b)throw new AssertionError("check "+n);n++;}
    interface Work{void run()throws IOException;}static void reject(Work w){try{w.run();throw new AssertionError("accepted "+n);}catch(IOException ok){n++;}}
    static final String L="/my-summoner/list-private", A="/my-summoner/route-private-a", B="/my-summoner/route-private-b";
    static GuidedUnitCollection make(){return new GuidedUnitCollection(L,Arrays.asList(A,B),Arrays.asList("private fixture A","private fixture B"));}
    static Map<String,String> fields(){Map<String,String> m=new LinkedHashMap<>();for(String k:GuidedUnitCollection.CORE)m.put(k,k.equals("level")?"120":"1,234");return m;}
    public static void main(String[] args)throws Exception{
        GuidedUnitCollection original=make();check(original.accept(A,fields()));original.fail(B);byte[] bytes=original.checkpoint();
        check(bytes.length<GuidedUnitCollection.MAX_CHECKPOINT);String raw=new String(bytes,StandardCharsets.ISO_8859_1);check(!raw.contains(A));check(!raw.contains(L));check(!raw.contains("private fixture"));
        GuidedUnitCollection restored=make();check(restored.restore(bytes)==1);check(restored.restored()==1);check(restored.captured()==1);check(restored.needs(B));check(!restored.needs(A));check(restored.failed()==0);check(restored.preview().contains("Observed at:"));check(restored.preview().equals(original.preview().replace("retry opening","not captured")));check(!restored.summary().contains(A));check(restored.accept(B,fields()));check(make().restore(restored.checkpoint())==2);
        GuidedUnitCollection reorder=new GuidedUnitCollection(L,Arrays.asList(B,A),Arrays.asList("private fixture B","private fixture A"));check(reorder.restore(bytes)==1);check(!reorder.needs(A));
        GuidedUnitCollection wrongLabel=new GuidedUnitCollection(L,Arrays.asList(A,B),Arrays.asList("private fixture B","private fixture A"));reject(()->wrongLabel.restore(bytes));check(wrongLabel.captured()==0);
        reject(()->new GuidedUnitCollection(L,Arrays.asList(A,"/my-summoner/new"),Arrays.asList("private fixture A","private fixture B")).restore(bytes));reject(()->new GuidedUnitCollection("/my-summoner/other-list",Arrays.asList(A,B),Arrays.asList("private fixture A","private fixture B")).restore(bytes));
        byte[] corrupt=bytes.clone();corrupt[10]^=1;GuidedUnitCollection fresh=make();reject(()->fresh.restore(corrupt));check(fresh.captured()==0);reject(()->fresh.restore(Arrays.copyOf(bytes,bytes.length-1)));reject(()->fresh.restore(new byte[GuidedUnitCollection.MAX_CHECKPOINT+1]));reject(()->restored.restore(bytes));
        check(make().restore(make().checkpoint())==0);GuidedUnitCollection changed=make();check(!changed.compare(L,Arrays.asList(A,B),Arrays.asList("changed","private fixture B")));reject(changed::checkpoint);
        List<String> routes=new ArrayList<>(),labels=new ArrayList<>();for(int i=0;i<1500;i++){routes.add("/my-summoner/fixture-"+i);labels.add("Fixture");}GuidedUnitCollection big=new GuidedUnitCollection(L,routes,labels);for(String p:routes)if(!big.accept(p,fields()))throw new AssertionError("large accept");byte[] large=big.checkpoint();check(large.length<GuidedUnitCollection.MAX_CHECKPOINT);check(new GuidedUnitCollection(L,routes,labels).restore(large)==1500);
        System.out.println(n+"/"+n+" provisional checkpoint checks PASS");
    }
}

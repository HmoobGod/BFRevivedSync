package com.hmoobgod.bfrevivedsync;
import java.util.*;
public class GuidedUnitCollectionTest {
    static int n;static void check(boolean b){if(!b)throw new AssertionError("check "+n);n++;}static void rejects(Runnable r){try{r.run();throw new AssertionError("not rejected");}catch(IllegalArgumentException ok){n++;}}
    static final String LIST="/my-summoner/list-fixture", A="/my-summoner/detail-fixture-a", B="/my-summoner/detail-fixture-b";
    static List<String> paths=Arrays.asList(A,B),labels=Arrays.asList("Fixture","Fixture");
    static GuidedUnitCollection create(){return new GuidedUnitCollection(LIST,paths,labels);}
    static Map<String,String> fields(){Map<String,String> m=new LinkedHashMap<>();for(String k:GuidedUnitCollection.CORE)m.put(k,k.equals("level")?"120":"1,234");return m;}
    public static void main(String[] args){GuidedUnitCollection c=create();check(c.active());check(c.size()==2);check(c.needs(A));check(!c.needs(LIST));check(!c.needs("/my-summoner/other"));check(c.isList(LIST));check(c.captured()==0);
        check(!c.accept("/my-summoner/other",fields()));c.fail(A);check(c.failed()==1);check(c.accept(A,fields()));check(c.failed()==0);check(c.captured()==1);check(!c.accept(A,fields()));check(!c.needs(A));
        Map<String,String> bad=fields();bad.remove("hp");check(!c.accept(B,bad));bad=fields();bad.put("hp","secret");check(!c.accept(B,bad));bad=fields();bad.put("hp","1,23");check(!c.accept(B,bad));check(c.accept(B,fields()));check(c.captured()==2);check(c.preview().contains("hp: 1,234"));check(!c.preview().contains("detail-fixture"));check(!c.summary().contains("1,234"));check(!c.summary().contains("detail-fixture"));
        check(c.compare(LIST,Arrays.asList(B,A),labels));check(c.comparisons()==1);check(!c.compare(LIST,Arrays.asList(A,"/my-summoner/new"),labels));check(!c.active());check(c.changed());check(c.captured()==2);check(!c.accept(A,fields()));c.cancel();check(c.captured()==0);
        rejects(()->new GuidedUnitCollection(LIST,Arrays.asList(A,A),labels));rejects(()->new GuidedUnitCollection(LIST,Arrays.asList(A,LIST),labels));rejects(()->new GuidedUnitCollection(LIST,Arrays.asList(A,"/my-summoner/../other"),labels));rejects(()->new GuidedUnitCollection(LIST,Arrays.asList(A,"/my-summoner/x?token=secret"),labels));rejects(()->new GuidedUnitCollection(LIST,Arrays.asList(A,"https://other.test/"),labels));rejects(()->new GuidedUnitCollection(LIST,paths,Arrays.asList("","Fixture")));rejects(()->new GuidedUnitCollection(LIST,paths,Collections.singletonList("Fixture")));
        List<String> many=new ArrayList<>(),names=new ArrayList<>();for(int i=0;i<1500;i++){many.add("/my-summoner/fixture-"+i);names.add("Fixture");}check(new GuidedUnitCollection(LIST,many,names).size()==1500);
        System.out.println(n+"/"+n+" guided collection checks PASS");}
}

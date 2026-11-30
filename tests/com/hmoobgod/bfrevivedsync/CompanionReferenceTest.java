package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class CompanionReferenceTest {
    private static int checks;
    private static void ok(boolean b){if(!b)throw new AssertionError("check "+(checks+1));checks++;}
    private static List<String> row(String cat,String field,String value){return row(cat,field,value,"s1","observation-1");}
    private static List<String> row(String cat,String field,String value,String snap,String record){return Arrays.asList(snap,"UNVERIFIED",cat,"1","PROVISIONAL_PARTIAL",record,"1",field,value,"1","MY_SUMMONER_RENDERED_PROVISIONAL","PROVISIONAL_FIELD");}
    @SafeVarargs private static List<CompanionReference.Match> match(CompanionReference c,List<String>... rows){return c.matches(Arrays.asList(rows));}
    public static void main(String[] args)throws Exception{
        CompanionReference c=new CompanionReference();c.add("UNITS","1","Unit","Fire","8");c.add("SPHERES","2","One","Special","5");c.add("SPHERES","3","Twin","Special","5");c.add("SPHERES","4","Twin","Special","5");c.add("ITEMS","5"," One\u00a0","","0");
        ok(c.size()==5);ok(match(c,row("UNITS","catalog_unit_id","1")).get(0).status.equals("CATALOG_ID_CANDIDATE"));
        ok(match(c,row("SPHERES","name","One")).get(0).status.equals("UNIQUE_NAME_CANDIDATE"));
        ok(match(c,row("ITEMS","name","One")).get(0).reference.contains("#5"));
        ok(match(c,row("SPHERES","name","Twin")).get(0).status.equals("AMBIGUOUS_NAME"));
        ok(match(c,row("SPHERES","catalog_item_id","99"),row("SPHERES","name","One")).get(0).status.equals("UNMATCHED"));
        ok(match(c,row("SPHERES","catalog_item_id","2"),row("SPHERES","name","Twin")).get(0).status.equals("CONFLICT"));
        ok(match(c,row("SPHERES","catalog_item_id","2"),row("SPHERES","catalog_item_id","3")).get(0).status.equals("CONFLICT"));
        ok(match(c,row("SPHERES","catalog_item_id","2"),row("SPHERES","catalog_match_source","VISIBLE_PUBLIC_ITEM_LINK")).get(0).status.equals("CATALOG_ID_CANDIDATE"));
        ok(match(c,row("SPHERES","catalog_item_id","2"),row("SPHERES","catalog_match_source","EXACT_PUBLIC_CATALOG_LABEL")).get(0).status.equals("CATALOG_LABEL_ID_CANDIDATE"));
        ok(match(c,row("SPHERES","name","One"),row("SPHERES","name","One","s2","observation-1")).size()==2);
        ok(match(c,row("UNITS","catalog_unit_id","1"),row("UNITS","catalog_unit_id","1","s1","observation-2")).size()==2);
        ok(match(c,row("SPHERES","quantity","4")).isEmpty());ok(match(c,row("UNITS","name","Unit")).get(0).reference.isEmpty());
        List<String> invalid=row("SPHERES","name","One");invalid.set(11,"HISTORICAL_FIELD");ok(match(c,invalid).isEmpty());
        ok(match(c,row("SPHERES","name","https://example.org")).isEmpty());
        try{c.add("UNITS","1","Other","Fire","8");throw new AssertionError();}catch(IOException expected){ok(true);}
        File dir=Files.createTempDirectory("companion-test-").toFile();
        try{CompanionReference.load(new ByteArrayInputStream(new byte[3]),dir,(v,u,i)->{throw new AssertionError();});throw new AssertionError();}catch(IOException expected){ok(true);}
        ok(dir.list().length==0);
        if(args.length==2){try(InputStream in=new FileInputStream(args[0])){CompanionReference actual=CompanionReference.load(in,dir,(v,u,i)->{
            ok(new String(v,StandardCharsets.UTF_8).contains("5.6.110"));ok(u.length==307330);ok(i.length==1236984);
            CompanionReference x=new CompanionReference();for(String line:Files.readAllLines(Paths.get(args[1]),StandardCharsets.UTF_8)){String[] f=line.split("\t",-1);x.add(f[0],f[1],f[2],f[3],f[4]);}return x;
        });ok(actual.size("UNITS")==3394);ok(actual.size("SPHERES")==1037);ok(actual.size("ITEMS")==602);ok(match(actual,row("UNITS","catalog_unit_id","1")).get(0).reference.contains("Summoner"));ok(dir.list().length==0);}}
        if(!dir.delete())throw new IOException("test cleanup");System.out.println("CompanionReference checks passed: "+checks);
    }
}

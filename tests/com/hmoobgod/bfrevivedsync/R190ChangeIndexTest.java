package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class R190ChangeIndexTest {
    static int checks;
    static final String S=R80BulkIndexTest.scope(), T="fixture-tracker";
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);checks++;}
    static List<List<String>> capture(long at,String level,int count)throws IOException{
        ProvisionalUnitSnapshot s=R80BulkIndexTest.snapshot(at,level,count);
        List<List<String>> rows=new ArrayList<>(s.rows());rows.addAll(R86Membership.from(s).rows());return rows;
    }
    static R80BulkIndex index(List<List<String>> rows,long rev)throws IOException{
        R80BulkIndex i=new R80BulkIndex(S);for(List<String> row:rows)i.observe(row);i.version(rev);return i;
    }
    static String report(byte[] saved,List<List<String>> suffix,R80BulkIndex end)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();String sha=R190ChangeIndex.write(saved,T,S,suffix,end,out);
        check(sha.equals(AiStageJson.digest(out.toByteArray())),"output digest");return new String(out.toByteArray(),StandardCharsets.UTF_8);
    }
    static void reject(byte[] saved,List<List<String>> rows,R80BulkIndex end)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();try{R190ChangeIndex.write(saved,T,S,rows,end,out);throw new AssertionError("bad suffix admitted");}
        catch(IOException expected){check(out.size()==0,"no output on proof refusal");}
    }
    public static void main(String[] args)throws Exception{
        List<List<String>> base=capture(100,"150",2);R80BulkIndex start=index(base,10);byte[] saved=start.encodeCheckpoint(T);
        String empty=report(saved,Collections.emptyList(),start);check(empty.contains("\"event_count\",\"0\""),"unchanged no events");
        List<List<String>> suffix=capture(101,"151",3);suffix.addAll(capture(102,"152",2));
        List<List<String>> all=new ArrayList<>(base);all.addAll(suffix);R80BulkIndex end=index(all,12);
        String delta=report(saved,suffix,end);
        check(delta.contains("\"bulk-1\",\"level\",\"150\",\"151\""),"old/new exact");
        check(delta.contains("\"bulk-1\",\"level\",\"151\",\"152\""),"intermediate change retained");
        check(delta.contains("\"bulk-3\",\"membership\",\"ABSENT\",\"PRESENT\""),"new copy");
        check(delta.contains("\"bulk-3\",\"membership\",\"PRESENT\",\"ABSENT\""),"complete absence retained");
        check(delta.contains("\"membership_endpoint_overlap\",\"2\""),"unchanged membership counted");
        check(delta.contains("\"from_revision\",\"10\"")&&delta.contains("\"to_revision\",\"12\""),"revision window");
        check(delta.equals(report(saved,suffix,end)),"deterministic replay");
        List<List<String>> damaged=new ArrayList<>(suffix);List<String> row=new ArrayList<>(damaged.get(2));row.set(8,"999");damaged.set(2,row);
        reject(saved,damaged,end);reject(saved,suffix.subList(0,suffix.size()-1),end);
        List<List<String>> partial=new ArrayList<>(all);partial.addAll(capture(103,"153",1).subList(0,capture(103,"153",1).size()-1));
        reject(saved,partial.subList(base.size(),partial.size()),index(partial,13));
        List<List<String>> conflict=capture(100,"149",2);List<List<String>> conflictAll=new ArrayList<>(base);conflictAll.addAll(conflict);
        String conflictReport=report(saved,conflict,index(conflictAll,11));
        check(conflictReport.contains("\"LAST_RECORDED\",\"UNVERIFIED\""),"conflicting same-time observation unverified");
        reject(saved,suffix,index(all,10));
        check(start.lastRow()==base.size()+1&&start.version()==10,"baseline untouched");
        System.out.println("R190 delta index: "+checks+" assertions passed; suffix rows="+suffix.size()+", output bytes="+delta.getBytes(StandardCharsets.UTF_8).length);
    }
}

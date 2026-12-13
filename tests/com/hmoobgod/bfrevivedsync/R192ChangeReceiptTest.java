package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class R192ChangeReceiptTest {
    static int checks;
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);checks++;}
    static final String T=R191ChangeJournalTest.T,S=R191ChangeJournalTest.S;
    static byte[] export(byte[] receipt,byte[] journal,String tracker,String scope)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();R192ChangeReceipt.export(receipt,journal,tracker,scope,out);return out.toByteArray();
    }
    static void reject(byte[] receipt,byte[] journal,String tracker,String scope)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();try{R192ChangeReceipt.export(receipt,journal,tracker,scope,out);throw new AssertionError("invalid export accepted");}
        catch(IOException expected){check(out.size()==0,"proof rejection writes no output");}
    }
    public static void main(String[] args)throws Exception{
        R191ChangeJournalTest.Store store=new R191ChangeJournalTest.Store();R191ChangeJournalTest.Fake f=new R191ChangeJournalTest.Fake(2660,store);
        f.run(101,"151",2660);R80BulkIndex end=R190ChangeIndexTest.index(f.rows.subList(1,f.rows.size()),f.revision);
        String pointer= new String(AiStageJson.encode(new TreeMap<String,Object>(){{put("generation","fixture-1");put("source_revision",end.version());}}),StandardCharsets.UTF_8);
        byte[] journal=store.read();int scans=f.scans,posts=f.posts,reads=f.reads,writes=store.writes;
        long t=System.nanoTime();byte[] receipt=R192ChangeReceipt.bind(journal,T,S,end,pointer,end.version());byte[] report=export(receipt,journal,T,S);
        long ms=(System.nanoTime()-t)/1000000;
        String json=new String(report,StandardCharsets.UTF_8);
        R191ChangeJournal.Snapshot metadata=R191ChangeJournal.inspect(journal,T,S,false);
        check(metadata.reports.isEmpty()&&metadata.last==end.lastRow()&&metadata.hash.equals(end.historyDigestHex()),"binding validates without allocating report copies");
        check(json.contains("HISTORICAL_VERIFIED_PUBLICATION_NOT_CURRENT_FRESHNESS"),"freshness scope explicit");
        check(json.contains("NOT_ACKNOWLEDGED")&&json.contains("\"report_count\":1"),"review not implicitly acknowledged");
        check(json.contains(AiStageJson.digest(pointer.getBytes(StandardCharsets.UTF_8)))&&json.contains(end.historyDigestHex()),"exact pointer and endpoint digest");
        check(json.contains("\"150\",\"151\"")&&json.contains("\"captured_unchanged_field_count\",\"26600\""),"exact changed and unchanged evidence");
        check(Arrays.equals(report,export(receipt,journal,T,S)),"deterministic restart read");
        check(scans==f.scans&&posts==f.posts&&reads==f.reads&&writes==store.writes,"no remote calls or journal rewrite");
        reject(null,journal,T,S);reject(receipt,journal,T+"x",S);reject(receipt,journal,T,S+"x");
        byte[] bad=receipt.clone();bad[9]^=1;reject(bad,journal,T,S);bad=journal.clone();bad[9]^=1;reject(receipt,bad,T,S);
        f.run(102,"151",2660);check(Arrays.equals(journal,store.bytes),"unchanged run preserves report");
        byte[] rebind=R192ChangeReceipt.bind(journal,T,S,end,pointer,end.version()+1);
        check(new String(export(rebind,journal,T,S),StandardCharsets.UTF_8).contains("\"verified_revision\":"+(end.version()+1)),"new verified revision retains report");
        f.run(103,"152",2660);reject(receipt,store.read(),T,S);
        R80BulkIndex newer=R190ChangeIndexTest.index(f.rows.subList(1,f.rows.size()),f.revision);
        try{R192ChangeReceipt.bind(journal,T,S,newer,pointer,newer.version());throw new AssertionError("old journal bound to new ledger");}catch(IOException expected){check(true,"gap cannot bind");}
        try{R192ChangeReceipt.bind(journal,T,S,end,pointer,end.version()-1);throw new AssertionError("regressed proof");}catch(IOException expected){check(true,"regressed proof refused");}
        String nextPointer=pointer.replace("fixture-1","fixture-2");byte[] next=R192ChangeReceipt.bind(store.read(),T,S,newer,nextPointer,newer.version());
        String cumulative=new String(export(next,store.read(),T,S),StandardCharsets.UTF_8);
        check(cumulative.contains("\"report_count\":2")&&cumulative.contains("\"151\",\"152\""),"multi-sync report retained");
        if(args.length>0)try(OutputStream out=new FileOutputStream(args[0])){out.write(report);}
        System.out.println("R192 "+checks+" assertions PASS; 2660-copy fixture; receipt "+receipt.length+" bytes; export "+report.length+" bytes; bind/export "+ms+" ms host; zero additional simulated remote operations.");
    }
}

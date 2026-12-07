package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;
public final class R85HistoryAuditTest {
    static int checks;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
    interface Work{void run()throws IOException;}
    static void reject(Work w)throws IOException{try{w.run();throw new AssertionError("expected failure");}catch(IOException e){checks++;}}
    public static void main(String[] args)throws Exception{
        List<String> row=SheetsSnapshot.HEADER;
        List<List<String>> data=Collections.singletonList(row);
        check(R85HistoryRead.read(1,10,(a,b)->data,(a,b)->{throw new AssertionError("unneeded fallback");}).equals(data),"fast path");
        int[] calls={0};
        List<List<String>> fallback=R85HistoryRead.read(1,10001,(a,b)->{throw new SocketTimeoutException();},(a,b)->{
            calls[0]++;return a==1?Collections.nCopies(5000,row):a==5001?data:Collections.emptyList();
        });
        check(fallback.size()==5001&&calls[0]==3,"bounded fallback scans all ranges");
        reject(()->R85HistoryRead.read(1,10001,(a,b)->{throw new SocketTimeoutException();},(a,b)->a==1?data:a==10001?data:Collections.emptyList()));
        reject(()->R85HistoryRead.read(1,10,(a,b)->{throw new IOException("other");},(a,b)->{throw new AssertionError("not timeout");}));
        reject(()->R85HistoryRead.read(1,10,(a,b)->{throw new SocketTimeoutException();},(a,b)->{throw new SocketTimeoutException();}));
        check(new R81RawReadback.Range("A1:L5000",false,true).count()==5000,"raw history includes header");
        reject(()->new R81RawReadback.Range("A1:L5001",false,true));
        reject(()->new R81RawReadback.Range("A1:L5000"));
        String scope="bulk-"+new String(new char[64]).replace('\0','a');
        List<R73BulkData.Record> records=new ArrayList<>();
        for(int i=1;i<=4083;i++){
            Map<String,String> f=new TreeMap<>();f.put("unit_id","100");f.put("omni_boost",i<=4?"3":"0");
            records.add(new R73BulkData.Record("UNITS",Integer.toString(i),f));
        }
        ProvisionalUnitSnapshot snapshot=ProvisionalUnitSnapshot.createBulk(100,4083,scope,records);
        R80BulkIndex index=new R80BulkIndex(scope);
        reject(()->index.audit(snapshot));
        for(List<String> r:snapshot.rows())index.observe(r);
        check(index.audit(snapshot).equals("Ledger audit: 8166 captured fields matched; 4083 unique owned copies; 4083 Omni boost values."),"complete large inventory audit");
        Map<String,String> changed=new TreeMap<>();changed.put("unit_id","100");changed.put("omni_boost","2");
        records.set(0,new R73BulkData.Record("UNITS","1",changed));
        ProvisionalUnitSnapshot newer=ProvisionalUnitSnapshot.createBulk(101,4083,scope,records);
        reject(()->index.audit(newer));
        System.out.println(checks+" R85 history fallback and ledger audit assertions passed");
    }
}

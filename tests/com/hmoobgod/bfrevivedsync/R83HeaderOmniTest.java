package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;
public final class R83HeaderOmniTest {
    static int checks;
    static void check(boolean value,String name){if(!value)throw new AssertionError(name);checks++;}
    interface Work{void run()throws IOException;}
    static void rejects(Work w,String name)throws IOException{try{w.run();throw new AssertionError(name);}catch(IOException ok){checks++;}}
    public static void main(String[] args)throws IOException{
        List<List<String>> header=Collections.singletonList(SheetsSnapshot.HEADER);
        check(R83HeaderCheck.read(c->header,c->{throw new AssertionError("unexpected fallback");}).equals(SheetsSnapshot.HEADER),"literal header");
        check(R83HeaderCheck.read(c->{throw new SocketTimeoutException();},c->header).equals(SheetsSnapshot.HEADER),"timeout fallback");
        check(R83HeaderCheck.read(c->Collections.emptyList(),c->{throw new AssertionError("fallback on mismatch");}).isEmpty(),"missing header");
        rejects(()->R83HeaderCheck.read(c->{throw new IOException("invalid");},c->{throw new AssertionError("fallback on invalid");}),"invalid stops");
        rejects(()->R83HeaderCheck.read(c->{throw new SocketTimeoutException();},c->{throw new SocketTimeoutException();}),"two timeouts");
        check(new R81RawReadback.Range("A1:L1",true).count()==1,"header only");
        rejects(()->new R81RawReadback.Range("A1:L2",true),"header range bounded");
        rejects(()->new R81RawReadback.Receipt("A1:L1",new String(new char[64]).replace('\0','a')),"receipt excludes header");
        check(R79BulkUpload.failure(new SocketTimeoutException(),false).contains("no new write attempted"),"prewrite");
        check(R79BulkUpload.failure(new SocketTimeoutException(),true).contains("may have committed"),"postwrite");
        for(String value:Arrays.asList("0","1","2","3")){
            Map<String,String> f=new HashMap<>();f.put("unit_id","123");f.put("omni_boost",value);
            check(new R73BulkData.Record("UNITS","123",f).fields.get("omni_boost").equals(value),"valid boost");
        }
        for(String value:Arrays.asList("4","-1","03","true","1.5","")){
            Map<String,String> f=new HashMap<>();f.put("unit_id","123");f.put("omni_boost",value);
            rejects(()->new R73BulkData.Record("UNITS","123",f),"invalid boost");
        }
        String scope="bulk-"+new String(new char[64]).replace('\0','a'),tracker="approved-tracker-123";
        check(!R82SyncPolicy.permits(tracker+":"+scope,tracker,scope),"review new field schema");
        check(R82SyncPolicy.permits(R82SyncPolicy.consent(tracker,scope),tracker,scope),"new consent");
        System.out.println(checks+" R83 header, Omni and consent assertions passed");
    }
}

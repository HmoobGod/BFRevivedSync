package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class R191ChangeJournalTest {
    static int checks;
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;}
    static final String S=R80BulkIndexTest.scope(), T="fixture-tracker";
    static class Store implements R191ChangeJournal.Store {
        byte[] bytes;int writes;boolean fail;
        public byte[] read(){return bytes==null?null:bytes.clone();}
        public void write(byte[] b)throws IOException{if(fail)throw new IOException("simulated atomic replacement failure");bytes=b.clone();writes++;}
    }
    static class Fake extends R80BulkIndexTest.Fake {
        Store store;long revision=10;boolean record=true,proof=true;int saves;String status="";
        Fake(int count,Store store)throws IOException{this.store=store;rows.addAll(R190ChangeIndexTest.capture(100,"150",count));}
        @Override public R80BulkIndex readBulkIndex(String scope)throws IOException{R80BulkIndex i=super.readBulkIndex(scope);i.version(revision);return i;}
        @Override public boolean membershipEnabled(){return true;}
        @Override public void prepareChangeIndex(R80BulkIndex i){if(record)try{i.changeCapture=new R190ChangeIndex.Capture(i);}catch(IOException e){throw new AssertionError(e);}}
        @Override public void finishBulkIndex(R80BulkIndex i){
            R190ChangeIndex.Capture c=i.changeCapture;i.changeCapture=null;
            if(!proof)return;
            try{R80BulkIndex verified=R190ChangeIndexTest.index(rows.subList(1,rows.size()),revision);check(i.sameHistory(verified),"authoritative ledger proof");
                if(i.writes()>0)revision++;i.version(revision);i.resetWrites();
                if(c!=null){status=R191ChangeJournal.save(store,T,c,i);saves++;}
            }catch(IOException e){status="UNVERIFIED";}
        }
        void run(long at,String level,int n)throws IOException{new SheetsWriter(this).publishBulk(R80BulkIndexTest.snapshot(at,level,n),R80BulkIndexTest.progress());}
    }
    public static void main(String[] args)throws IOException{
        Store store=new Store();Fake f=new Fake(2660,store);Fake baseline=new Fake(2660,new Store());baseline.record=false;
        long start=System.nanoTime();baseline.run(101,"151",2660);long baselineMs=(System.nanoTime()-start)/1000000;
        start=System.nanoTime();f.run(101,"151",2660);long recordedMs=(System.nanoTime()-start)/1000000;
        check(f.rows.equals(baseline.rows)&&f.posts==baseline.posts&&f.reads==baseline.reads&&f.scans==baseline.scans,"recording preserves ledger and request counts");
        check(store.writes==1&&f.status.contains("2660 events; 26600 UNCHANGED"),"changed and unchanged captured fields exact");
        int firstSize=store.bytes.length;byte[] first=store.read();int posts=f.posts;
        f.run(102,"151",2660);check(store.writes==1&&Arrays.equals(first,store.bytes)&&f.posts==posts&&f.status.contains("UNCHANGED: 29260"),"unchanged preserves reports and no extra POST");
        f.run(103,"152",2660);check(store.writes==2&&f.status.contains("2 retained change reports"),"cumulative after restart");
        String saved=new String(store.bytes,StandardCharsets.UTF_8);check(saved.contains("\"150\",\"151\"")&&saved.contains("\"151\",\"152\""),"intermediate values retained");
        byte[] second=store.read();int count=store.writes;store.fail=true;f.run(104,"153",2660);check(store.writes==count&&Arrays.equals(second,store.bytes)&&f.status.equals("UNVERIFIED"),"failed replacement retains previous report");
        store.fail=false;f.run(105,"154",2660);check(store.writes==count&&f.status.equals("UNVERIFIED"),"gap after interrupted journal not silently skipped");
        Store corrupted=new Store();corrupted.bytes=first.clone();corrupted.bytes[10]^=1;Fake bad=new Fake(2,corrupted);bad.run(101,"151",2);check(corrupted.writes==0&&bad.status.equals("UNVERIFIED"),"checksum mismatch refused");
        Store partial=new Store();Fake p=new Fake(2660,partial);p.failWithoutCommit=2;
        try{p.run(101,"151",2660);throw new AssertionError("append failure expected");}catch(IOException expected){check(partial.writes==0,"partial append no report");}
        Store unproved=new Store();Fake u=new Fake(3,unproved);u.proof=false;u.run(101,"151",3);check(unproved.writes==0,"unproven endpoint not saved");
        Store membership=new Store();Fake m=new Fake(2,membership);m.run(101,"150",3);m.run(102,"150",2);
        String members=new String(membership.bytes,StandardCharsets.UTF_8);check(members.contains("\"membership\",\"ABSENT\",\"PRESENT\"")&&members.contains("\"membership\",\"PRESENT\",\"ABSENT\""),"complete membership additions and absence");
        System.out.println("R191 "+checks+" assertions PASS; 2660 copies, first journal "+firstSize+" bytes; synthetic baseline "+baselineMs+" ms, recorded "+recordedMs+" ms; scans/posts/readbacks identical ("+baseline.scans+"/"+baseline.posts+"/"+baseline.reads+").");
    }
}

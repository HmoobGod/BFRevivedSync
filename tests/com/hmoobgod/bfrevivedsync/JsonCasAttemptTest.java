package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/** Host-only checks for authorization, durable attempt reservation and redaction. */
public final class JsonCasAttemptTest {
    static int count;
    static final Collection<String> SCOPE=Collections.singleton(TrackerGrant.SCOPE);
    static class Store implements JsonCasAttempt.Store {
        boolean spent,fail;int reservations;String receipt;
        public boolean spent(){return spent;}
        public void reserve()throws IOException{if(fail)throw new IOException();spent=true;reservations++;}
        public void saveReceipt(String value){receipt=value;}
    }
    interface Checked {void run()throws Exception;}
    static void check(boolean b){if(!b)throw new AssertionError();}
    static void reject(Checked c)throws Exception{try{c.run();throw new AssertionError("Unexpected acceptance");}catch(IOException expected){}}
    static void pass(String label){count++;System.out.println("PASS "+label);}
    static void claim(JsonCasAttempt a,Store s)throws IOException{a.claim(s,JsonCasAttempt.CONFIRM,SCOPE,false,"synthetic-token",null);}
    public static void main(String[] args)throws Exception{
        Store s=new Store();JsonCasAttempt a=new JsonCasAttempt();
        reject(()->a.claim(s,"wrong",SCOPE,false,"synthetic-token",null));check(!s.spent);pass("confirmation exact");
        reject(()->a.claim(s,JsonCasAttempt.CONFIRM,Collections.emptyList(),false,"synthetic-token",null));check(!s.spent);pass("missing scope");
        reject(()->a.claim(s,JsonCasAttempt.CONFIRM,Arrays.asList(TrackerGrant.SCOPE,"extra"),false,"synthetic-token",null));check(!s.spent);pass("broader scope");
        reject(()->a.claim(s,JsonCasAttempt.CONFIRM,SCOPE,true,"synthetic-token",null));check(!s.spent);pass("unresolved grant");
        reject(()->a.claim(s,JsonCasAttempt.CONFIRM,SCOPE,false,"",null));check(!s.spent);pass("empty token");
        reject(()->a.claim(s,JsonCasAttempt.CONFIRM,SCOPE,false,"bad\r\nsecret",null));check(!s.spent);pass("invalid header token");
        reject(()->a.claim(s,JsonCasAttempt.CONFIRM,SCOPE,false,"synthetic-token","existing-file"));check(!s.spent);pass("unexpected Picker target");
        JsonCasAttempt canceled=new JsonCasAttempt();canceled.cancel();reject(()->claim(canceled,s));check(!s.spent);pass("canceled before reservation");
        s.fail=true;reject(()->claim(a,s));check(!s.spent);s.fail=false;pass("failed durable reservation");
        claim(a,s);check(s.spent&&s.reservations==1);pass("one durable reservation");
        reject(()->claim(a,s));reject(()->claim(new JsonCasAttempt(),s));check(s.reservations==1);pass("same attempt and restart refused");
        a.cancel();reject(a::check);check(s.spent);pass("cancel retains reservation");
        Store interrupted=new Store(){@Override public void reserve()throws IOException{super.reserve();canceledDuring.cancel();}};claimInterrupted(interrupted);pass("cancel immediately after reservation");
        Store concurrent=new Store();AtomicInteger accepts=new AtomicInteger();CountDownLatch start=new CountDownLatch(1);Runnable task=()->{try{start.await();claim(new JsonCasAttempt(),concurrent);accepts.incrementAndGet();}catch(Exception ignored){}};
        Thread x=new Thread(task),y=new Thread(task);x.start();y.start();start.countDown();x.join();y.join();check(accepts.get()==1&&concurrent.reservations==1);pass("concurrent instances reserve only once");
        JsonDisposableCas.Receipt r=new JsonDisposableCas.Receipt();r.fixtureId="PRIVATE-ID";r.fixtureName="PRIVATE-NAME";r.stage="PASS";r.passed=true;r.stale=412;r.requests=7;r.finalSha256=String.join("",Collections.nCopies(64,"a"));
        String report=JsonCasAttempt.receipt(r);check(report.contains("412")&&report.contains(r.finalSha256)&&!report.contains(r.fixtureId)&&!report.contains(r.fixtureName));pass("receipt redacted");
        r.finalSha256="bad-secret";check(!JsonCasAttempt.receipt(r).contains("bad-secret")&&JsonCasAttempt.receipt(null).contains("no acceptance"));pass("invalid receipt hash and interrupted outcome");
        System.out.println("TOTAL "+count+" PASS");
    }
    static final JsonCasAttempt canceledDuring=new JsonCasAttempt();
    static void claimInterrupted(Store s)throws Exception{reject(()->claim(canceledDuring,s));check(s.spent&&s.reservations==1);reject(()->claim(new JsonCasAttempt(),s));}
}

package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;
public final class R81RawReadbackTest {
    static int checks;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
    interface Work{void run()throws IOException;}
    static void rejects(Work w,String name)throws IOException{try{w.run();throw new AssertionError(name);}catch(IOException expected){checks++;}}
    static class Journal implements R81RawReadback.Journal {
        String value;int clears;
        public String load(){return value;}
        public void save(String v){value=v;}
        public void clear(){clears++;value=null;}
    }
    public static void main(String[] args)throws IOException{
        R81RawReadback.Range r=new R81RawReadback.Range("A85900:L85902");
        List<String> a=new ArrayList<>(Collections.nCopies(12,""));a.set(0,"snapshot");a.set(11,"PROVISIONAL_SNAPSHOT");
        List<String> b=new ArrayList<>(a);b.set(11,"PROVISIONAL_RECORD");
        List<String> c=new ArrayList<>(a);c.set(7,"energy_now");c.set(8,"63");c.set(11,"PROVISIONAL_FIELD");
        List<List<String>> rows=Arrays.asList(a,b,c);
        check(r.count()==3&&R81RawReadback.normalize(r,85899,0,rows).equals(rows),"exact raw grid");
        rejects(()->R81RawReadback.normalize(r,85900,0,rows),"wrong row offset");
        rejects(()->R81RawReadback.normalize(r,85899,1,rows),"wrong column offset");
        rejects(()->new R81RawReadback.Range("A2:L1202"),"oversized");
        rejects(()->new R81RawReadback.Range("A1:L1"),"header excluded");
        check(R81RawReadback.normalize(r,85899,0,Arrays.asList(a,b)).size()==2,"missing row not fabricated");
        check(R81RawReadback.normalize(r,85899,0,Arrays.asList(a,b,Collections.emptyList())).size()==2,"trailing blank not fabricated");
        rejects(()->R81RawReadback.alternate(Collections.singletonList(Collections.singletonList("=1+1"))),"fallback formula rejected");
        check(R81RawReadback.alternate(rows).equals(rows),"literal alternate");
        Journal j=new Journal();
        R81RawReadback.Receipt receipt=new R81RawReadback.Receipt("A85900:L85902",R81RawReadback.digest(rows));
        j.save(receipt.encode());check(R81RawReadback.Receipt.decode(j.value).matches(rows),"serialized digest matches");
        check(!receipt.matches(Arrays.asList(a,b)),"partial receipt");
        List<String> changed=new ArrayList<>(c);changed.set(8,"64");
        check(!receipt.matches(Arrays.asList(a,b,changed)),"changed receipt rejected");
        rejects(()->R81RawReadback.recover(j,cells->Arrays.asList(a,b,changed),cells->rows),"conflict retained");
        check(j.clears==0&&j.value!=null,"no clear on conflict");
        int[] calls={0};
        check(R81RawReadback.recover(j,cells->{calls[0]++;throw new SocketTimeoutException();},cells->{calls[0]++;return rows;}),"bounded alternate after timeout");
        check(calls[0]==2&&j.clears==1&&j.value==null,"verified recovery clears");
        j.save(receipt.encode());
        rejects(()->R81RawReadback.recover(j,cells->{throw new SocketTimeoutException();},cells->{throw new SocketTimeoutException();}),"two timeouts stop");
        check(j.value!=null,"durable receipt retained");
        check(R81RawReadback.RAW_TIMEOUT_MS==15000&&R81RawReadback.ALTERNATE_TIMEOUT_MS==20000,"bounded read timeout");
        System.out.println(checks+" R81 raw readback and durable receipt assertions passed");
    }
}

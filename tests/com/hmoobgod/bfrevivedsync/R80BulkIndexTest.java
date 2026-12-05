package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;

public final class R80BulkIndexTest {
    static int checks;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
    static String scope(){char[] c=new char[64];Arrays.fill(c,'a');return "bulk-"+new String(c);}
    static ProvisionalUnitSnapshot snapshot(long at,String level,int count)throws IOException{
        List<R73BulkData.Record> records=new ArrayList<>();
        for(int i=1;i<=count;i++){
            Map<String,String> m=new TreeMap<>();
            m.put("unit_id","1001");m.put("level",level);m.put("type","Anima");m.put("bb_level","10");
            m.put("sbb_level","10");m.put("imp_hp","0");m.put("imp_atk","0");m.put("imp_def","0");m.put("imp_rec","0");
            m.put("sphere_by_slot","empty");m.put("name","Synthetic Unit");
            records.add(new R73BulkData.Record("UNITS",Integer.toString(i),m));
        }
        return ProvisionalUnitSnapshot.createBulk(at,count,scope(),records);
    }
    static R79BulkUpload.Progress progress(){return new R79BulkUpload.Progress(s->{});}
    static class Fake implements SheetsWriter.Transport,R80BulkIndex.Backend,R80BulkIndex.AppendIO {
        final List<List<String>> rows=new ArrayList<>(Collections.singletonList(SheetsSnapshot.HEADER));
        int scans,legacyReads,posts,reads,limitAt=-1,loseAt=-1,timeoutReads,failWithoutCommit=-1,wrongReceipt=-1;
        long time;
        final SheetsRateLimit.Window quota=new SheetsRateLimit.Window(()->time,()->0);
        public List<List<String>> readOwnedTab(){legacyReads++;throw new AssertionError("legacy scan");}
        public void appendRaw(List<List<String>> r){throw new AssertionError("legacy append");}
        public R80BulkIndex readBulkIndex(String scope)throws IOException{
            scans++;R80BulkIndex index=new R80BulkIndex(scope);
            PagedSheetRead.visit(rows.size(),R80BulkIndex.PAGE,(a,b)->rows.subList(a-1,b),index::observe);
            return index;
        }
        public void beginIndexedWrites(R80BulkIndex index){}
        public void finishBulkIndex(R80BulkIndex index){}
        public void appendIndexed(R80BulkIndex index,List<List<String>> r)throws IOException{R80BulkIndex.appendConfirmed(index,r,this);}
        public String append(List<List<String>> r)throws IOException{
            quota.check();posts++;
            check(r.size()<=R79BulkUpload.MAX_ROWS,"row bound");
            check(ProvisionalUnitChunks.bytes(r)<=R79BulkUpload.MAX_BYTES,"byte bound");
            if(posts==failWithoutCommit)throw new SocketTimeoutException();
            int first=rows.size()+1;rows.addAll(r);
            if(posts==limitAt)throw quota.record("60");
            if(posts==loseAt)throw new SocketTimeoutException();
            if(posts==wrongReceipt)return "A2:L2";
            return "A"+first+":L"+rows.size();
        }
        public List<List<String>> read(String cells)throws IOException{
            quota.check();reads++;
            if(timeoutReads>0){timeoutReads--;throw new SocketTimeoutException();}
            String[] split=cells.substring(1).split(":L");
            int a=Integer.parseInt(split[0]),b=Integer.parseInt(split[1]);
            check(b-a+1<=R79BulkUpload.MAX_ROWS,"bounded readback");
            if(a>rows.size())return Collections.emptyList();
            return new ArrayList<>(rows.subList(a-1,Math.min(b,rows.size())));
        }
    }
    static void large()throws IOException{
        Fake f=new Fake();f.loseAt=4;f.timeoutReads=1;
        SheetsWriter writer=new SheetsWriter(f);
        check(writer.publishBulk(snapshot(100,"150",3500),progress())==SheetsWriter.Outcome.WRITTEN,"lost reply and timed out GET recovered");
        check(f.scans==1&&f.legacyReads==0,"one authoritative scan");
        int old=f.posts,size=f.rows.size();
        check(writer.publishBulk(snapshot(101,"150",3500),progress())==SheetsWriter.Outcome.ALREADY_PRESENT,"unchanged large inventory");
        check(f.posts==old&&f.rows.size()==size&&f.scans==2,"no repeat writes");
        check(writer.publishBulk(snapshot(102,"151",3500),progress())==SheetsWriter.Outcome.WRITTEN,"changed-only large inventory");
        int count=0;for(List<String> r:f.rows.subList(size,f.rows.size()))if("PROVISIONAL_FIELD".equals(r.get(11))){check("level".equals(r.get(7)),"only changed field");count++;}
        check(count==3500&&f.scans==3,"one scan for changed bulk");
    }
    static void interrupted()throws IOException{
        Fake f=new Fake();f.failWithoutCommit=3;SheetsWriter w=new SheetsWriter(f);
        try{w.publishBulk(snapshot(100,"150",3500),progress());throw new AssertionError("must stop");}
        catch(SocketTimeoutException expected){check(f.posts==3,"no blind POST repeat");}
        f.failWithoutCommit=-1;
        check(w.publishBulk(snapshot(101,"150",3500),progress())==SheetsWriter.Outcome.WRITTEN,"manual resume after unconfirmed append");
        Set<String> keys=new HashSet<>();for(List<String> r:f.rows)if("PROVISIONAL_FIELD".equals(r.get(11)))check(keys.add(r.get(5)+":"+r.get(7)),"no duplicate fields");
        check(keys.size()==3500*11,"complete");
        Fake q=new Fake();q.limitAt=2;
        try{new SheetsWriter(q).publishBulk(snapshot(100,"150",3500),progress());throw new AssertionError("must stop");}
        catch(SheetsRateLimit expected){check(q.posts==2&&q.reads==1,"429 suppresses immediate readback");}
        Fake bad=new Fake();bad.wrongReceipt=1;
        try{new SheetsWriter(bad).publishBulk(snapshot(100,"150",3500),progress());throw new AssertionError("must stop");}
        catch(IOException expected){check(bad.posts==1&&bad.reads==0,"unexpected position stops");}
    }
    static void parity()throws IOException{
        ProvisionalUnitSnapshot original=snapshot(100,"150",3),next=snapshot(101,"151",3);
        R80BulkIndex index=new R80BulkIndex(scope());R74BulkDelta old=new R74BulkDelta(next);
        for(List<String> r:original.rows()){index.observe(r);old.observe(r);}
        check(index.delta(next).rows().equals(old.finish().rows()),"R74 parity");
        check(index.matchesTail(Collections.singletonList(original.rows().get(original.rows().size()-1))),"tail equality");
        check(!index.matchesTail(Arrays.asList(index.tail(),index.tail())),"new tail rows invalidate");
        check(R80BulkIndex.accountsFor(10,10,0),"unchanged revision");
        check(R80BulkIndex.accountsFor(10,11,1),"one accounted revision");
        check(!R80BulkIndex.accountsFor(10,12,1)&&!R80BulkIndex.accountsFor(10,10,1)&&!R80BulkIndex.accountsFor(-1,11,1),"unaccounted revision invalidates");
    }
    public static void main(String[] args)throws IOException{
        large();interrupted();parity();System.out.println(checks+" R80 indexed publication and bounded recovery assertions passed");
    }
}

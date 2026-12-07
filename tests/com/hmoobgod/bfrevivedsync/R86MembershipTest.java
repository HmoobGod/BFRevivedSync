package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;
public final class R86MembershipTest {
    static int checks;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
    interface Work{void run()throws IOException;}
    static void rejects(Work w)throws IOException{try{w.run();throw new AssertionError("expected rejection");}catch(IOException expected){checks++;}}
    static final String SCOPE=R80BulkIndexTest.scope();
    static ProvisionalUnitSnapshot snapshot(long at,int start,int end)throws IOException{
        List<R73BulkData.Record> records=new ArrayList<>();
        for(int i=start;i<=end;i++){
            Map<String,String> f=new TreeMap<>();f.put("unit_id","123");f.put("name","Synthetic");f.put("omni_boost",i==1?"3":"0");
            records.add(new R73BulkData.Record("UNITS",Integer.toString(i),f));
        }
        return ProvisionalUnitSnapshot.createBulk(at,records.size(),SCOPE,records);
    }
    static class Fake extends R80BulkIndexTest.Fake{
        public boolean membershipEnabled(){return true;}
    }
    static R86Membership latest(Fake f)throws IOException{
        R86Membership.Reader reader=new R86Membership.Reader(SCOPE);
        for(List<String> row:f.rows.subList(1,f.rows.size()))reader.observe(row);
        return reader.latest;
    }
    public static void main(String[] args)throws Exception{
        ProvisionalUnitSnapshot first=snapshot(100,1,4083),next=snapshot(101,496,4083);
        R86Membership original=R86Membership.from(first),smaller=R86Membership.from(next);
        check(original.copies.size()==4083&&smaller.copies.size()==3588,"large membership");
        check(smaller.rows().size()==38&&ProvisionalUnitChunks.bytes(original.rows())<450000,"compact atomic payload");
        R86Membership.Reader reader=new R86Membership.Reader(SCOPE);
        for(List<String> row:original.rows())reader.observe(row);
        check(reader.summary(smaller).contains("495 absent"),"explicit complete-set difference");
        List<List<String>> parts=smaller.rows();
        for(List<String> row:parts.subList(0,parts.size()-1))reader.observe(row);
        check(reader.latest.hash.equals(original.hash),"interruption retains previous complete set");
        reader.observe(parts.get(parts.size()-1));
        check(reader.latest.hash.equals(smaller.hash),"completion commits verified set");
        rejects(()->reader.changed(original));
        R86Membership.Reader broken=new R86Membership.Reader(SCOPE);
        for(List<String> row:parts.subList(0,parts.size()-2))broken.observe(row);
        rejects(()->broken.observe(parts.get(parts.size()-1)));
        check(broken.latest==null,"missing chunk never admitted");
        R86Membership.Reader wrong=new R86Membership.Reader(SCOPE.replace('a','b'));
        for(List<String> row:original.rows())wrong.observe(row);
        check(wrong.latest==null,"scope isolated");
        check(R86Roster.rows(next).size()==3588&&R86Roster.rows(first).get(0).contains("Omni +3"),"current roster with boost");
        Fake f=new Fake();SheetsWriter writer=new SheetsWriter(f);
        check(writer.publishBulk(snapshot(200,1,3))==SheetsWriter.Outcome.WRITTEN,"first publish");
        check(latest(f).copies.size()==3,"atomic membership");
        int posts=f.posts,rows=f.rows.size();
        check(writer.publishBulk(snapshot(201,1,3))==SheetsWriter.Outcome.ALREADY_PRESENT&&f.posts==posts,"unchanged no write");
        check(writer.publishBulk(snapshot(202,2,3))==SheetsWriter.Outcome.WRITTEN&&f.posts==posts+1,"membership-only removal");
        check(latest(f).copies.size()==2&&f.rows.size()>rows,"history retained");
        check(writer.publishBulk(snapshot(203,1,3))==SheetsWriter.Outcome.WRITTEN&&latest(f).copies.size()==3,"reacquisition even if fields unchanged");
        f.failWithoutCommit=f.posts+1;
        rejects(()->writer.publishBulk(snapshot(204,2,3)));
        check(latest(f).copies.size()==3,"failed append retains prior membership");
        f.failWithoutCommit=-1;f.loseAt=f.posts+1;
        check(writer.publishBulk(snapshot(205,2,3))==SheetsWriter.Outcome.WRITTEN&&latest(f).copies.size()==2,"lost acknowledgment reconciled");
        Fake partial=new Fake();partial.failWithoutCommit=2;
        rejects(()->new SheetsWriter(partial).publishBulk(snapshot(300,1,3)));
        check(latest(partial)==null,"field append without manifest not complete");
        partial.failWithoutCommit=-1;
        check(new SheetsWriter(partial).publishBulk(snapshot(301,1,3))==SheetsWriter.Outcome.WRITTEN&&latest(partial).copies.size()==3,"resume without field duplication");
        List<R73BulkData.Record> max=new ArrayList<>();
        for(int i=0;i<5000;i++)max.add(new R73BulkData.Record("UNITS",String.format(Locale.ROOT,"1%031d",i),Collections.singletonMap("unit_id","123")));
        List<List<String>> biggest=R86Membership.from(ProvisionalUnitSnapshot.createBulk(400,5000,SCOPE,max)).rows();
        check(biggest.size()==52&&ProvisionalUnitChunks.bytes(biggest)<R79BulkUpload.MAX_BYTES,"maximum supported ID length and 5000 units bounded");
        System.out.println(checks+" R86 membership, interruption and current roster assertions passed");
    }
}

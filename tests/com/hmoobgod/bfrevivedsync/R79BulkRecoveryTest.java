package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;

public final class R79BulkRecoveryTest {
    static int checks;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
    static final class Sheet implements SheetsWriter.Transport {
        final List<List<String>> rows=new ArrayList<>(Collections.singletonList(SheetsSnapshot.HEADER));
        int attempts,failAt;
        boolean commitBeforeFailure,failRead,rateLimit;
        long time;
        final SheetsRateLimit.Window quota=new SheetsRateLimit.Window(()->time,()->0);
        public List<List<String>> readOwnedTab()throws IOException {
            quota.check();if(failRead)throw new SocketTimeoutException();return new ArrayList<>(rows);
        }
        public void appendRaw(List<List<String>> batch)throws IOException {
            quota.check();attempts++;
            check(batch.size()<=R79BulkUpload.MAX_ROWS,"row bound");
            check(ProvisionalUnitChunks.bytes(batch)<=R79BulkUpload.MAX_BYTES,"byte bound");
            if(attempts==failAt){
                if(commitBeforeFailure)rows.addAll(batch);
                if(rateLimit)throw quota.record("60");
                failRead=true;throw new SocketTimeoutException();
            }
            rows.addAll(batch);
        }
        public boolean appendRawAndVerifyRange(List<List<String>> batch)throws IOException{
            appendRaw(batch);return rows.subList(rows.size()-batch.size(),rows.size()).equals(batch);
        }
    }
    static ProvisionalUnitSnapshot snapshot(long at)throws IOException {
        char[] chars=new char[64];Arrays.fill(chars,'a');
        List<R73BulkData.Record> records=new ArrayList<>();
        for(int i=1;i<=3500;i++){
            Map<String,String> fields=new TreeMap<>();
            fields.put("unit_id","1001");fields.put("level","150");fields.put("type","Anima");
            fields.put("bb_level","10");fields.put("sbb_level","10");fields.put("imp_hp","0");
            fields.put("imp_atk","0");fields.put("imp_def","0");fields.put("imp_rec","0");
            fields.put("sphere_by_slot","empty");fields.put("name","Synthetic Unit");
            records.add(new R73BulkData.Record("UNITS",Integer.toString(i),fields));
        }
        return ProvisionalUnitSnapshot.createBulk(at,3500,"bulk-"+new String(chars),records);
    }
    static void run(boolean commit,boolean quota)throws IOException{
        Sheet sheet=new Sheet();sheet.failAt=4;sheet.commitBeforeFailure=commit;sheet.rateLimit=quota;
        List<String> updates=new ArrayList<>();
        R79BulkUpload.Progress progress=new R79BulkUpload.Progress(updates::add);
        try{new SheetsWriter(sheet).publishBulk(snapshot(100),progress);throw new AssertionError("interruption expected");}
        catch(IOException expected){check(sheet.attempts==4,"no blind append after interruption");}
        check(progress.summary().contains("3/"),"only three verified chunks");
        int old=sheet.rows.size();check(old>1,"committed prefix");
        sheet.failAt=-1;sheet.failRead=false;sheet.time+=60_000;
        check(new SheetsWriter(sheet).publishBulk(snapshot(101))==SheetsWriter.Outcome.WRITTEN,"resume after restart");
        check(sheet.rows.size()>old,"remaining fields appended");
        Set<String> keys=new HashSet<>();int fields=0;
        for(List<String> r:sheet.rows)if("PROVISIONAL_FIELD".equals(r.get(11))){
            check(keys.add(r.get(2)+":"+r.get(5)+":"+r.get(7)),"no duplicate field");fields++;
        }
        check(fields==3500*11,"all fields present");
        int count=sheet.rows.size(),attempts=sheet.attempts;
        check(new SheetsWriter(sheet).publishBulk(snapshot(102))==SheetsWriter.Outcome.ALREADY_PRESENT,"unchanged rerun");
        check(sheet.rows.size()==count&&sheet.attempts==attempts,"zero duplicate appends");
    }
    public static void main(String[] args)throws IOException{
        run(false,false);run(true,false);run(true,true);
        long[] clock={0};R79BulkUpload.Pacer p=new R79BulkUpload.Pacer(()->clock[0],ms->clock[0]+=ms);
        p.await();p.await();check(clock[0]==1100,"quota pacing");clock[0]+=5000;p.await();check(clock[0]==6100,"no unnecessary wait");
        check(R79BulkUpload.failure(new SocketTimeoutException("PRIVATE")).contains("timed out"),"safe timeout label");
        check(R79BulkUpload.failure(new IOException("Sheets request failed (HTTP 503)")).contains("503"),"safe HTTP code");
        check(!R79BulkUpload.failure(new IOException("PRIVATE")).contains("PRIVATE"),"no arbitrary exception data");
        System.out.println(checks+" R79 bounded bulk recovery checks passed");
    }
}

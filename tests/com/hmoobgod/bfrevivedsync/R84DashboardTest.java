package com.hmoobgod.bfrevivedsync;
import java.util.*;
public final class R84DashboardTest {
    static R73BulkData.Record record(String cat,String id,String... fields)throws Exception{
        Map<String,String> m=new TreeMap<>();for(int i=0;i<fields.length;i+=2)m.put(fields[i],fields[i+1]);
        return new R73BulkData.Record(cat,id,m);
    }
    public static void main(String[] args)throws Exception{
        String scope="bulk-"+new String(new char[64]).replace('\0','a');
        List<R73BulkData.Record> records=Arrays.asList(record("UNITS","1","unit_id","10","omni_boost","3"),
            record("UNITS","2","unit_id","10","omni_boost","0"),record("UNITS","3","unit_id","20"),
            record("ITEMS","4","type","1","owned","99"),record("SPHERES","5","type","3","owned","7"),
            record("SQUADS","0-1","deck_type","0","number","1"));
        ProvisionalUnitSnapshot snapshot=ProvisionalUnitSnapshot.createBulk(100,3,scope,records);
        String counts=R84Dashboard.counts(snapshot);
        if(!counts.equals("Units 3 · Sphere records 1\nItem records 1 · Squads 1\nOmni +3: 1 (2/3 boosts known)"))throw new AssertionError(counts);
        if(!R84Dashboard.counts(null).isEmpty())throw new AssertionError("null capture");
        if(!R84Dashboard.counts(snapshot.bulkSubset(snapshot.rows().subList(1,3))).isEmpty())throw new AssertionError("partial data not a complete count");
        System.out.println("3 R84 confirmed dashboard count assertions passed");
    }
}

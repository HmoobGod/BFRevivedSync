package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;

/** Fictional fields, actual owner-reported row and membership dimensions. */
final class R151PackedLedgerFixture {
    static final String SCOPE=R80BulkIndexTest.scope();
    static final int ROWS=162534, GRID_ROWS=163392, OLD_CURRENT=3345, OLD_TOTAL=5867, CURRENT=2267, TOTAL=6180;
    static final long CELLS=9388334L, OLD_REVISION=294, REVISION=334;
    static final long AT=1796710000000L;
    private static ProvisionalUnitSnapshot snapshot(int first,int last,long at,boolean dense,boolean flag)throws IOException{
        List<R73BulkData.Record> records=new ArrayList<>();
        for(int i=first;i<=last;i++){
            Map<String,String> fields=new TreeMap<>();fields.put("unit_id","123");fields.put("level",dense?"149":"150");if(dense){fields.put("name","Synthetic Unit "+(i%250));fields.put("omni_boost","3");}
            if(dense){for(String key:new String[]{"max_level","rarity","cost","bb_level","sbb_level","exp","sphere_slots","imp_hp","imp_atk","imp_def","imp_rec","sp_spent","sp_available","sp_max","sp_selected_count"})fields.put(key,"1");fields.put("type","Anima");fields.put("element","Fire");}
            if(flag)fields.put("dual_bb",i%2==0?"true":"false");
            records.add(new R73BulkData.Record("UNITS",Integer.toString(i),fields));
        }
        return ProvisionalUnitSnapshot.createBulk(at,last-first+1,SCOPE,records);
    }
    private static void add(List<List<String>> rows,ProvisionalUnitSnapshot snapshot)throws IOException{rows.addAll(snapshot.rows());rows.addAll(R86Membership.from(snapshot).rows());}
    static List<List<String>> tail()throws IOException{
        List<List<String>> rows=new ArrayList<>();add(rows,snapshot(OLD_TOTAL+1,TOTAL,AT+3000,true,false));add(rows,snapshot(TOTAL-CURRENT+1,TOTAL,AT+4000,false,true));return rows;
    }
    static List<List<String>> prior(int tailRows)throws IOException{
        List<List<String>> rows=new ArrayList<>(ROWS-tailRows);rows.add(SheetsSnapshot.HEADER);add(rows,snapshot(1,5000,AT,true,false));add(rows,snapshot(5001,OLD_TOTAL,AT+1000,true,false));
        List<List<String>> end=new ArrayList<>();add(end,snapshot(OLD_TOTAL-OLD_CURRENT+1,OLD_TOTAL,AT+2000,false,false));
        List<String> legacy=new ArrayList<>(rows.get(2));legacy.set(0,"synthetic-legacy");legacy.set(1,"legacy-scope");legacy=Collections.unmodifiableList(legacy);
        while(rows.size()+end.size()<ROWS-tailRows)rows.add(legacy);rows.addAll(end);if(rows.size()!=ROWS-tailRows)throw new IOException("packed fixture row budget");return rows;
    }
    static R80BulkIndex index(List<List<String>> rows,boolean target)throws IOException{
        R80BulkIndex index=new R80BulkIndex(SCOPE);PagedSheetRead.visit(GRID_ROWS,R85HistoryRead.RAW_PAGE,(a,b)->a>rows.size()?Collections.emptyList():rows.subList(a-1,Math.min(b,rows.size())),index::observe);
        index.version(target?REVISION:OLD_REVISION);List<List<String>> projection=index.projection();index.projectionProof(R88Projection.digest(projection));
        if(!projection.get(0).get(3).equals(Integer.toString(target?CURRENT:OLD_CURRENT))||!projection.get(0).get(6).equals(Integer.toString(target?TOTAL:OLD_TOTAL)))throw new IOException("packed fixture membership");return index;
    }
    public static void main(String[] args)throws Exception{
        List<List<String>> tail=tail(),rows=prior(tail.size());R80BulkIndex old=index(rows,false);System.out.println("R151 prior rows="+rows.size()+" fields="+old.fieldCount()+" current="+OLD_CURRENT+" total="+OLD_TOTAL);old=null;
        rows.addAll(tail);R80BulkIndex next=index(rows,true);Map<String,List<List<String>>> tables=AiInventorySnapshot.verifiedTables(next);if(rows.size()!=ROWS||tables.size()!=8||tables.get("Unit details").size()!=175308)throw new AssertionError("packed fixture dimensions");
        System.out.println("R151 source fixture rows="+rows.size()+" fields="+next.fieldCount()+" current="+CURRENT+" historical="+(TOTAL-CURRENT)+" logical="+tables.get("Unit details").size()+" PASS");
    }
}

package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;

/** Dense, deterministic production-shaped history. No private data or game requests. */
final class R103LedgerFixture {
    static final int ROWS=133588, GRID_ROWS=134443, FIELDS=104667;
    static final String SCOPE=R80BulkIndexTest.scope();
    private static final long OLD=1796710000000L, CURRENT=OLD+1000;

    private static ProvisionalUnitSnapshot snapshot(boolean dense,long at,String level)throws IOException{
        return snapshot(dense,at,level,false);
    }
    private static ProvisionalUnitSnapshot snapshot(boolean dense,long at,String level,boolean oneChange)throws IOException{
        int first=dense?1:1039, last=dense?5000:5117;
        List<R73BulkData.Record> records=new ArrayList<>();
        for(int i=first;i<=last;i++){
            Map<String,String> m=new TreeMap<>();
            m.put("unit_id","123");m.put("name","Synthetic Unit "+(i%250));m.put("level",oneChange&&i!=first?"150":level);m.put("omni_boost","3");
            if(dense){
                for(String key:new String[]{"max_level","rarity","cost","bb_level","sbb_level","exp","sphere_slots","imp_hp","imp_atk","imp_def","imp_rec","sp_spent","sp_available","sp_max","sp_selected_count"})m.put(key,"1");
                m.put("type","Anima");
            }else{
                m.put("element","Fire");if(i<first+120)m.put("locked","true");
            }
            records.add(new R73BulkData.Record("UNITS",Integer.toString(i),m));
        }
        return ProvisionalUnitSnapshot.createBulk(at,last-first+1,SCOPE,records);
    }
    static ProvisionalUnitSnapshot nextSnapshot()throws IOException{
        return snapshot(false,CURRENT+2000,"151",true);
    }
    static List<List<String>> rows()throws IOException{
        List<List<String>> rows=new ArrayList<>(ROWS);
        rows.add(SheetsSnapshot.HEADER);
        ProvisionalUnitSnapshot old=snapshot(true,OLD,"149");
        rows.addAll(old.rows());rows.addAll(R86Membership.from(old).rows());
        ProvisionalUnitSnapshot current=snapshot(false,CURRENT,"150");
        List<List<String>> end=new ArrayList<>(current.rows());end.addAll(R86Membership.from(current).rows());
        // Opaque legacy-scope rows are dense literal records, not latest fields for this scope.
        List<String> legacy=new ArrayList<>(old.rows().get(2));legacy.set(0,"synthetic-legacy");legacy.set(1,"legacy-scope");
        legacy=Collections.unmodifiableList(legacy);
        while(rows.size()+end.size()<ROWS)rows.add(legacy);
        rows.addAll(end);
        if(rows.size()!=ROWS)throw new AssertionError("production-shaped ledger size");
        return rows;
    }
    static void checkIndex(R80BulkIndex index)throws IOException{
        List<String> manifest=index.projection().get(0);
        if(index.lastRow()!=ROWS||index.fieldCount()!=FIELDS||!index.completeMembershipAvailable()
            ||!"4079".equals(manifest.get(3))||!"5117".equals(manifest.get(6)))throw new AssertionError("dense ledger parity");
        if(index.unchangedAudit(snapshot(false,CURRENT+1000,"150"))==null)throw new AssertionError("unchanged capture mismatch");
        if(index.delta(snapshot(false,CURRENT+2000,"151"))==null)throw new AssertionError("natural delta not detected");
    }
    public static void main(String[] args)throws Exception{
        R80BulkIndex index=new R80BulkIndex(SCOPE);
        List<List<String>> rows=rows();
        PagedSheetRead.visit(GRID_ROWS,R85HistoryRead.RAW_PAGE,(a,b)->a>rows.size()?Collections.emptyList():rows.subList(a-1,Math.min(b,rows.size())),index::observe);
        checkIndex(index);
        ProvisionalUnitSnapshot next=nextSnapshot();
        if(index.delta(next).rows().size()!=3)throw new AssertionError("combined fixture must append exactly three rows");
        index.version(234);
        List<List<String>> roster=index.projection();
        Map<String,List<List<String>>> tables=AiBuildView.build(index,roster,new AiTables.Proof(null,AiTables.Stage.compare(index,roster,234,234)),true);
        if(tables.size()!=8||tables.get("Current roster").size()!=4080||tables.get("Unit builds").size()!=4080
            ||!tables.get("Metadata").contains(Arrays.asList("historical_copy_count","1038")))throw new AssertionError("combined fixture table shape");
        System.out.println("Combined fixture baseline PASS: eight tables, 4079 current, 1038 historical, next delta three rows");
        System.out.println("R103 dense ledger fixture PASS: "+index.lastRow()+" rows, "+index.fieldCount()+" fields, 4079 current, 1038 historical, unchanged and natural delta");
    }
}

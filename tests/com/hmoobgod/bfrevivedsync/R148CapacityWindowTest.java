package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;

/** Synthetic production-scale ledger and physical capacity regressions. */
public final class R148CapacityWindowTest {
    static final int ROWS=162534, GRID=163500, CURRENT=2300, TOTAL=6200;
    static final String SCOPE=R80BulkIndexTest.scope();
    static int checks;
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;}
    interface Work{void run()throws IOException;}
    static void reject(Work work,String reason)throws IOException{
        try{work.run();throw new AssertionError("expected refusal");}
        catch(IOException e){check(e.getMessage().contains(reason),"wrong refusal: "+e.getMessage());}
    }
    static ProvisionalUnitSnapshot capture(int first,int last,long time,boolean dense)throws IOException{
        List<R73BulkData.Record> records=new ArrayList<>();
        for(int i=first;i<=last;i++){
            Map<String,String> m=new TreeMap<>();m.put("unit_id","123");m.put("name","Synthetic Unit "+(i%250));m.put("level",dense?"149":"150");m.put("omni_boost","3");
            if(dense){for(String field:new String[]{"max_level","rarity","cost","bb_level","sbb_level","exp","sphere_slots","imp_hp","imp_atk","imp_def","imp_rec","sp_spent","sp_available","sp_max","sp_selected_count"})m.put(field,"1");m.put("type","Anima");m.put("element","Fire");}
            records.add(new R73BulkData.Record("UNITS",Integer.toString(i),m));
        }
        return ProvisionalUnitSnapshot.createBulk(time,last-first+1,SCOPE,records);
    }
    static List<List<String>> ledger()throws IOException{
        List<List<String>> rows=new ArrayList<>(ROWS);rows.add(SheetsSnapshot.HEADER);
        ProvisionalUnitSnapshot old=capture(1,5000,1796710000000L,true);
        ProvisionalUnitSnapshot current=capture(TOTAL-CURRENT+1,TOTAL,1796710001000L,false);
        rows.addAll(old.rows());rows.addAll(R86Membership.from(old).rows());
        ProvisionalUnitSnapshot later=capture(5001,TOTAL,1796710000500L,true);
        rows.addAll(later.rows());rows.addAll(R86Membership.from(later).rows());
        List<List<String>> tail=new ArrayList<>(current.rows());tail.addAll(R86Membership.from(current).rows());
        List<String> legacy=new ArrayList<>(old.rows().get(2));legacy.set(0,"synthetic-legacy");legacy.set(1,"legacy-scope");
        while(rows.size()+tail.size()<ROWS)rows.add(legacy);
        rows.addAll(tail);check(rows.size()==ROWS,"production row count");return rows;
    }
    public static void main(String[] args)throws Exception{
        String sheet="https://sheets.googleapis.com/v4/spreadsheets/fixture";
        String fields=sheet+"?fields=spreadsheetId%2Csheets&ranges=A1%3AL5000";
        check(R89ReadBatch.compactSheetGet("GET",sheet,fields).equals(fields+"&prettyPrint=false"),"compact literal read preserves field mask and range");
        check(R89ReadBatch.compactSheetGet("GET",sheet,sheet).equals(sheet+"?prettyPrint=false"),"compact bare spreadsheet read");
        String values=sheet+"/values/A1%3AL5000?valueRenderOption=FORMULA";
        check(R89ReadBatch.compactSheetGet("GET",sheet,values).equals(values+"&prettyPrint=false"),"compact values read preserves render option");
        String drive="https://www.googleapis.com/drive/v3/files/fixture?fields=version";
        check(R89ReadBatch.compactSheetGet("GET",sheet,drive).equals(drive),"Drive revision URL unchanged");
        String write=sheet+":batchUpdate";
        check(R89ReadBatch.compactSheetGet("POST",sheet,write).equals(write),"write URL unchanged");
        check(R89ReadBatch.compactSheetGet("GET",sheet,sheet+"2?fields=sheets").equals(sheet+"2?fields=sheets"),"unrelated spreadsheet URL unchanged");
        List<Integer> rangeIds=new ArrayList<>();for(int i=0;i<122;i++)rangeIds.add(i);
        java.util.function.ToIntFunction<Integer> cells=id->id%3==0?20000:7200;
        List<List<Integer>> packed=R89ReadBatch.packReadGroups(rangeIds,cells,8,90000);
        List<Integer> all=new ArrayList<>();for(List<Integer> group:packed){
            check(group.size()<=8&&group.stream().mapToInt(cells).sum()<=90000,"read-only group bounds");all.addAll(group);
        }
        Collections.sort(all);check(all.equals(rangeIds),"every range exactly once");
        int oldGroups=0,used=0,chunkCount=0;for(int id:rangeIds){int size=cells.applyAsInt(id);if(chunkCount==4||used+size>45000){oldGroups++;used=0;chunkCount=0;}used+=size;chunkCount++;}if(chunkCount>0)oldGroups++;
        check(packed.size()<oldGroups,"read-only groups beat write batches");
        check(R89ReadBatch.packReadGroups(Collections.<Integer>emptyList(),cells,8,90000).isEmpty(),"empty proof stays empty");
        try{R89ReadBatch.packReadGroups(Arrays.asList(90001),id->id,8,90000);throw new AssertionError("oversized range accepted");}catch(IllegalArgumentException expected){check(true,"oversized range rejected");}
        System.out.println("R189 read-only group fixture: "+packed.size()+" vs "+oldGroups+" write-limited groups, 122 exact ranges.");
        List<List<String>> rows=ledger();
        PagedSheetRead.Reader reader=(a,b)->a>rows.size()?Collections.emptyList():rows.subList(a-1,Math.min(b,rows.size()));
        R80BulkIndex expected=new R80BulkIndex(SCOPE);
        PagedSheetRead.visit(GRID,5000,reader,expected::observe);expected.version(350);
        check(expected.lastRow()==ROWS&&expected.projection().get(0).get(3).equals("2300")&&expected.projection().get(0).get(6).equals("6200"),"membership and history shape");
        check(expected.delta(capture(TOTAL-CURRENT+1,TOTAL,1796710002000L,false))==null,"unchanged capture has no writes");
        Map<String,List<List<String>>> tables=AiBuildView.build(expected,expected.projection(),new AiTables.Proof(null,AiTables.Stage.compare(expected,expected.projection(),350,350)),true);
        long details=(long)tables.get("Unit details").size()*6;
        check(tables.size()==8&&details==(1L+TOTAL*AiTables.UNIT_FIELDS.length)*6,"eight tables and minimum detail allocation");
        long occupied=9_400_000L;
        reject(()->AiWorkbookCapacity.require(occupied,details),"Workbook cell limit");
        AiWorkbookCapacity.require(occupied,10_000_000-occupied);
        reject(()->AiWorkbookCapacity.require(occupied,10_000_001-occupied),"Workbook cell limit");
        reject(()->AiWorkbookCapacity.addGrid(Long.MAX_VALUE,1,1),"Invalid workbook capacity metadata");
        check(AiWorkbookCapacity.addGrid(10,3,4)==22,"physical capacity sum");
        tables=null;
        PagedSheetRead.AdaptiveWindow window=new PagedSheetRead.AdaptiveWindow(5000);
        int[] grouped={0},single={0};
        // Model an 8 MiB envelope exceeded by 10k dense rows but not 7.5k.
        PagedSheetRead.GroupReader capped=ranges->{
            grouped[0]++;int count=0;for(R89ReadBatch.Range r:ranges)count+=r.size();
            if((long)count*1000>R89ReadBatch.HISTORY_GROUP_BYTES)throw new PagedSheetRead.TooLarge();
            List<List<List<String>>> result=new ArrayList<>();for(R89ReadBatch.Range r:ranges)result.add(reader.read(r.first,r.last));return result;
        };
        PagedSheetRead.Reader singles=(a,b)->{single[0]++;return reader.read(a,b);};
        R80BulkIndex.HistoryProof proof=new R80BulkIndex.HistoryProof();
        PagedSheetRead.visitAdaptiveGrouped(GRID,5000,singles,capped,()->true,window,proof::observe);
        check(proof.matches(expected)&&window.page()==3750&&window.reductions()==1,"oversize retried at same row; exact digest");
        int firstCalls=grouped[0]+single[0];check(firstCalls<33,"adaptive request count beats single fallback");
        grouped[0]=single[0]=0;R80BulkIndex.HistoryProof repeat=new R80BulkIndex.HistoryProof();
        PagedSheetRead.visitAdaptiveGrouped(GRID,5000,singles,capped,()->true,window,repeat::observe);
        check(repeat.matches(expected)&&window.reductions()==1&&grouped[0]+single[0]==firstCalls-1,"learned size reused across exact scans");
        int repeatCalls=grouped[0]+single[0];
        grouped[0]=single[0]=0;R80BulkIndex.HistoryProof low=new R80BulkIndex.HistoryProof();
        PagedSheetRead.visitAdaptiveGrouped(GRID,5000,singles,capped,()->false,window,low::observe);
        check(low.matches(expected)&&grouped[0]==0&&single[0]==33,"low heap uses exact single pages");
        PagedSheetRead.AdaptiveWindow hard=new PagedSheetRead.AdaptiveWindow(5000);R80BulkIndex.HistoryProof hardProof=new R80BulkIndex.HistoryProof();
        PagedSheetRead.visitAdaptiveGrouped(GRID,5000,reader,r->{throw new SocketTimeoutException();},()->true,hard,hardProof::observe);
        check(hard.singles()&&hard.reductions()==3&&hardProof.matches(expected),"bounded repeated timeout falls back exactly");
        reject(()->PagedSheetRead.visitAdaptiveGrouped(GRID,5000,reader,r->Collections.emptyList(),()->true,new PagedSheetRead.AdaptiveWindow(5000),x->{}),"Invalid grouped range response");
        System.out.println(checks+" R148 assertions passed; "+ROWS+" ledger rows, "+expected.fieldCount()+" synthetic fields; minimum detail cells "+details+"; adaptive requests "+firstCalls+" / "+repeatCalls+" vs 33 single reads per scan.");
    }
}

package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.*;

/** Production-shaped synthetic ledger, not the owner's actual account. */
public final class R99ObservedScanTest {
    static int checks;
    static final String SCOPE=R80BulkIndexTest.scope();
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;}
    interface Action {void run()throws IOException;}
    static void reject(Action a,String message)throws IOException{
        try{a.run();throw new AssertionError("expected refusal");}
        catch(IOException e){check(message.equals(e.getMessage()),"failure category: "+e.getMessage());}
    }
    static ProvisionalUnitSnapshot snap(long at,int first,int last,String level)throws IOException{
        List<R73BulkData.Record> records=new ArrayList<>();
        for(int i=first;i<=last;i++){
            Map<String,String> m=new TreeMap<>();m.put("unit_id","123");m.put("name","Fixture");m.put("level",level);m.put("omni_boost","3");
            records.add(new R73BulkData.Record("UNITS",Integer.toString(i),m));
        }
        return ProvisionalUnitSnapshot.createBulk(at,last-first+1,SCOPE,records);
    }
    static R80BulkIndex scan(List<List<String>> rows)throws IOException{
        R80BulkIndex index=new R80BulkIndex(SCOPE);
        PagedSheetRead.visit(rows.size()+855,R85HistoryRead.RAW_PAGE,(a,b)->a>rows.size()?Collections.emptyList():rows.subList(a-1,Math.min(b,rows.size())),index::observe);
        return index;
    }
    public static void main(String[] args)throws Exception{
        List<List<String>> rows=new ArrayList<>(Collections.singletonList(SheetsSnapshot.HEADER));
        // Two complete memberships, with 1,038 earlier copies absent in the latest.
        ProvisionalUnitSnapshot old=snap(100,1,5000,"149");
        rows.addAll(old.rows());rows.addAll(R86Membership.from(old).rows());
        // Preserve distinct historical observations for the remaining 117 copies.
        ProvisionalUnitSnapshot historical=snap(102,1039,5117,"149");
        rows.addAll(historical.rows());rows.addAll(R86Membership.from(historical).rows());
        ProvisionalUnitSnapshot current=snap(103,1039,5117,"150");
        // Older opaque records simulate unrelated legacy history without altering latest fields.
        List<List<String>> end=new ArrayList<>(current.rows());end.addAll(R86Membership.from(current).rows());
        List<String> opaque=new ArrayList<>(Collections.nCopies(12,""));opaque.set(0,"synthetic-legacy");opaque.set(1,"legacy-scope");
        while(rows.size()+end.size()<133588)rows.add(opaque);
        rows.addAll(end);
        check(rows.size()==133588,"production ledger row count");
        R80BulkIndex expected=scan(rows);
        check(expected.projection().get(0).get(3).equals("4079")&&expected.projection().get(0).get(6).equals("5117"),"current and historical membership");
        R80BulkIndex.HistoryProof literal=new R80BulkIndex.HistoryProof();
        PagedSheetRead.Reader all=(a,b)->a>rows.size()?Collections.emptyList():rows.subList(a-1,Math.min(b,rows.size()));
        PagedSheetRead.visit(rows.size()+855,R85HistoryRead.RAW_PAGE,all,literal::observe);
        check(literal.matches(expected),"digest-only full ledger parity");
        expected.version(234);
        byte[] checkpoint=expected.encodeCheckpoint("fixture");
        check(literal.matches(R80BulkIndex.decodeLocalCheckpoint(checkpoint,"fixture",SCOPE)),"digest-only checkpoint parity");
        byte[] corrupt=checkpoint.clone();
        corrupt[16]^=1;
        reject(()->R80BulkIndex.decodeLocalCheckpoint(corrupt,"fixture",SCOPE),"index checkpoint checksum");
        int payloadLength=checkpoint.length-32;
        byte[] trailing=Arrays.copyOf(checkpoint,checkpoint.length+1);
        trailing[payloadLength]=0;
        byte[] checksum=EvidenceStore.hash(Arrays.copyOf(trailing,payloadLength+1));
        System.arraycopy(checksum,0,trailing,payloadLength+1,checksum.length);
        reject(()->R80BulkIndex.decodeLocalCheckpoint(trailing,"fixture",SCOPE),"index checkpoint trailing data");
        R80BulkIndex.HistoryProof groupedProof=new R80BulkIndex.HistoryProof();
        PagedSheetRead.visitGrouped(rows.size()+855,R85HistoryRead.RAW_PAGE,all,ranges->{
            List<List<List<String>>> pages=new ArrayList<>();for(R89ReadBatch.Range range:ranges)pages.add(all.read(range.first,range.last));return pages;
        },groupedProof::observe);
        check(groupedProof.matches(expected),"digest-only grouped parity");
        R80BulkIndex.HistoryProof edited=new R80BulkIndex.HistoryProof(),shorter=new R80BulkIndex.HistoryProof(),swapped=new R80BulkIndex.HistoryProof();
        int legacy=rows.indexOf(opaque);
        for(int i=1;i<rows.size();i++){
            List<String> row=rows.get(i);
            if(i==legacy){List<String> changed=new ArrayList<>(row);changed.set(8,"foreign scope edit");edited.observe(changed);}else edited.observe(row);
            if(i<rows.size()-1)shorter.observe(row);
            swapped.observe(rows.get(i==1?2:i==2?1:i));
        }
        check(!edited.matches(expected),"digest-only detects unrelated scope edit");
        check(!shorter.matches(expected),"digest-only detects truncation");
        check(!swapped.matches(expected),"digest-only detects reordering");
        literal.observe(opaque);check(!literal.matches(expected),"digest-only detects extra row");
        reject(()->new R80BulkIndex.HistoryProof().observe(Collections.singletonList("bad")),"Unexpected managed row shape or gap");

        R80BulkIndex grouped=new R80BulkIndex(SCOPE);
        int[] requests={0},fallbacks={0};
        PagedSheetRead.Reader reader=(a,b)->a>rows.size()?Collections.emptyList():rows.subList(a-1,Math.min(b,rows.size()));
        PagedSheetRead.visitGrouped(rows.size()+855,R85HistoryRead.RAW_PAGE,
            (a,b)->{fallbacks[0]++;return reader.read(a,b);},ranges->{
                requests[0]++;List<List<List<String>>> pages=new ArrayList<>();
                for(R89ReadBatch.Range range:ranges)pages.add(reader.read(range.first,range.last));
                return pages;
            },grouped::observe);
        check(expected.sameHistory(grouped)&&expected.projection().equals(grouped.projection()),"grouped exact literal history parity");
        check(requests[0]==14&&fallbacks[0]==0,"27 logical pages in 14 bounded groups");
        R80BulkIndex fallback=new R80BulkIndex(SCOPE);
        requests[0]=0;
        PagedSheetRead.visitGrouped(rows.size()+855,R85HistoryRead.RAW_PAGE,
            (a,b)->{fallbacks[0]++;return reader.read(a,b);},ranges->{requests[0]++;throw new PagedSheetRead.TooLarge();},fallback::observe);
        check(expected.sameHistory(fallback)&&fallbacks[0]==27&&requests[0]==14,"oversize falls back to complete single pages");
        long mib=1024L*1024;
        check(!R89ReadBatch.canGroupHistory(192*mib,192*mib),"no grouping with no headroom");
        check(!R89ReadBatch.canGroupHistory(191*mib,0),"below heap floor uses singles");
        check(!R89ReadBatch.canGroupHistory(192*mib,96*mib+1),"below small heap reserve uses singles");
        check(R89ReadBatch.canGroupHistory(192*mib,96*mib),"small heap reserve boundary permits grouping");
        check(R89ReadBatch.canGroupHistory(256*mib,96*mib),"larger heap and sufficient reserve permit grouping");
        check(!R89ReadBatch.canGroupHistory(256*mib,96*mib+1),"larger heap below existing reserve uses singles");
        check(!R89ReadBatch.canGroupHistory(512*mib,-1)&&!R89ReadBatch.canGroupHistory(512*mib,513*mib),"invalid samples refuse grouping");
        R80BulkIndex low=new R80BulkIndex(SCOPE);requests[0]=0;fallbacks[0]=0;
        PagedSheetRead.visitGrouped(rows.size()+855,R85HistoryRead.RAW_PAGE,
            (a,b)->{fallbacks[0]++;return reader.read(a,b);},ranges->{
                requests[0]++;List<List<List<String>>> pages=new ArrayList<>();
                for(R89ReadBatch.Range range:ranges)pages.add(reader.read(range.first,range.last));
                return pages;
            },()->false,low::observe);
        check(expected.sameHistory(low)&&expected.projection().equals(low.projection()),"low headroom literal parity");
        check(requests[0]==1&&fallbacks[0]==26,"low headroom avoids two-page requests");
        long[] revisions={230,230};int[] reads={0},scans={0};
        R80BulkIndex recovered=R94Reconcile.readObservedIndex(229,()->revisions[reads[0]++],()->{scans[0]++;return scan(rows);});
        check(scans[0]==2&&recovered.version()==230&&expected.sameHistory(recovered),"discard moved scan; retain only complete stable scan");
        check(recovered.delta(snap(104,1039,5117,"150"))==null,"unchanged capture no append");
        check(recovered.delta(snap(105,1039,5117,"151"))!=null,"natural changed capture retained");
        reject(()->recovered.delta(snap(102,1039,5117,"150")),"newer or conflicting bulk history");
        reject(()->recovered.delta(snap(103,1039,5117,"151")),"newer or conflicting bulk history");
        int[] attempts={0};long[] moving={230};
        reject(()->R94Reconcile.readObservedIndex(229,()->moving[0]++,()->{attempts[0]++;return new R80BulkIndex(SCOPE);}),"Tracker revision did not settle during history scan");
        check(attempts[0]==3,"bounded attempts");
        reject(()->R94Reconcile.readObservedIndex(229,()->228,()->new R80BulkIndex(SCOPE)),"Ledger revision unavailable or regressed during scan");
        reject(()->R94Reconcile.readObservedIndex(-1,()->229,()->{throw new AssertionError("no scan");}),"Ledger revision unavailable before scan");
        SheetsRateLimit.Window quota=new SheetsRateLimit.Window(()->0,()->0);attempts[0]=0;
        try{R94Reconcile.readObservedIndex(229,()->{throw new AssertionError("no further revision read");},()->{attempts[0]++;throw quota.record("60");});throw new AssertionError("expected rate limit");}catch(SheetsRateLimit e){check(attempts[0]==1,"no retry on quota");}
        check(R79BulkUpload.failure(new IOException("newer or conflicting bulk history")).startsWith("Captured field timestamp"),"specific safe field conflict label");
        check(R79BulkUpload.failure(new IOException("Tracker changed during history scan")).startsWith("Tracker revision changed during ledger scan"),"specific safe revision label");
        check(R94Reconcile.canVerifySavedReceipt(234,234),"same revision candidate");
        check(R94Reconcile.canVerifySavedReceipt(234,235),"late revision candidate, full proof required");
        check(!R94Reconcile.canVerifySavedReceipt(234,233),"regressed revision rejected");
        check(!R94Reconcile.canVerifySavedReceipt(-1,235),"missing saved revision rejected");
        check(!R94Reconcile.canVerifySavedReceipt(234,-1),"missing observed revision rejected");
        System.out.println(checks+" R99 observed ledger scan assertions passed; 133588 rows, 4079 current, 1038 historical");
    }
}

package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.*;

/** Fictional fields, actual owner-reported row and membership dimensions. */
final class R223CurrentLedgerFixture {
    static final String SCOPE=R80BulkIndexTest.scope();
    static final int ROWS=229661, GRID_ROWS=250000, OLD_CURRENT=3729, OLD_TOTAL=9132, CURRENT=3729, TOTAL=9133;
    static final long CELLS=7500000L, OLD_REVISION=470, REVISION=480;
    static final long AT=1796710000000L;
    private static void add(List<List<String>> rows,ProvisionalUnitSnapshot snapshot)throws IOException{rows.addAll(snapshot.rows());rows.addAll(R86Membership.from(snapshot).rows());}
    static List<List<String>> tail()throws IOException{
        List<List<String>> rows=new ArrayList<>();add(rows,R151PackedLedgerFixture.snapshot(OLD_TOTAL+1,TOTAL,AT+3000,true,false));add(rows,R151PackedLedgerFixture.snapshot(TOTAL-CURRENT+1,TOTAL,AT+4000,false,true));return rows;
    }
    static List<List<String>> secondTail()throws IOException{
        List<List<String>> rows=new ArrayList<>();add(rows,R151PackedLedgerFixture.snapshot(TOTAL-CURRENT,TOTAL-1,AT+5000,false,false));return rows;
    }
    static List<List<String>> prior(int tailRows)throws IOException{
        List<List<String>> rows=new ArrayList<>(ROWS-tailRows);rows.add(SheetsSnapshot.HEADER);add(rows,R151PackedLedgerFixture.snapshot(1,5000,AT,true,false));add(rows,R151PackedLedgerFixture.snapshot(5001,OLD_TOTAL,AT+1000,true,false));
        List<List<String>> end=new ArrayList<>();add(end,R151PackedLedgerFixture.snapshot(OLD_TOTAL-OLD_CURRENT+1,OLD_TOTAL,AT+2000,false,false));
        List<String> legacy=new ArrayList<>(rows.get(2));legacy.set(0,"synthetic-legacy");legacy.set(1,"legacy-scope");legacy=Collections.unmodifiableList(legacy);
        while(rows.size()+end.size()<ROWS-tailRows)rows.add(legacy);rows.addAll(end);if(rows.size()!=ROWS-tailRows)throw new IOException("packed fixture row budget");return rows;
    }
    static R80BulkIndex index(List<List<String>> rows,long revision)throws IOException{
        R80BulkIndex index=new R80BulkIndex(SCOPE);PagedSheetRead.visit(GRID_ROWS,R85HistoryRead.RAW_PAGE,(a,b)->a>rows.size()?Collections.emptyList():rows.subList(a-1,Math.min(b,rows.size())),index::observe);
        index.version(revision);List<List<String>> projection=index.projection();index.projectionProof(R88Projection.digest(projection));
        if(!projection.get(0).get(3).equals(Integer.toString(revision==OLD_REVISION?OLD_CURRENT:CURRENT))||!projection.get(0).get(6).equals(Integer.toString(revision==OLD_REVISION?OLD_TOTAL:TOTAL)))throw new IOException("packed fixture membership");return index;
    }
    private static final String[] GOLDEN={
        "03d51f9b4af6c60522efd3a92758b549010287b02aa7839f71267b5239f70671",
        "5684f818df8eb7c1a6fad830d14278df66845ed2c3b82e7d003c2404af101d3b",
        "24195c1dc57770763824cfda37f05acd8885530e825b4c2e2188f1d9a8572ba2",
        "43d3323d81c20f312d69a4930756d9af5d09cb819d72bacbbc8e4458cacac6d8",
        "369b3bb460794b4f8e66ffda9515fb7c8eafd7973517b33c7b4dd1a38dd6369b",
        "cd3af8e0ac37db76426eaea561519c3dd973357374ca6d09627498fe5ecd99ed",
        "ef4f5888002ebada90360e094ba70bb383f2889b8e7b1819b6398974597691cc",
        "6e4bbccdb6a3acbda55e058f6a434e89055008ef5b770dcacd5402cea019c2a2",
        "03b3bda24cd149edfa3e75728695ae653946117450dcd1fa2641b7808a927ff8",
        "010073e9cc68d931adf261c46582a88fedc1b592f82537ce9963d33d2b55621b",
        "0510735ed8aa540be1f0e2b17834d4cba8c65ad80d3120faf684389163c6ec2c",
        "3c4a272469748901fd91c60e1011533f019e030d54a69925a69a3e6bd9ca9e0e",
        "369b3bb460794b4f8e66ffda9515fb7c8eafd7973517b33c7b4dd1a38dd6369b",
        "cd3af8e0ac37db76426eaea561519c3dd973357374ca6d09627498fe5ecd99ed",
        "b1b3ab0340f04e313bc9aeb7eead19f79851578cb93fcd88fb6e5f4efe03a04b",
        "6e4bbccdb6a3acbda55e058f6a434e89055008ef5b770dcacd5402cea019c2a2",
        "372299e7491792653a7af02331f42a1df3400426b6a3cc42ddfb689c3cbacb00",
        "62eec51e3a86990a00acef360eb5b555bb9559b4fe97753e8bb1a86cebb9bbbf",
        "82bff62d4caa7616092502509d9160f41b69277cbfbf99fe5b12a4a94d189696",
        "43d3323d81c20f312d69a4930756d9af5d09cb819d72bacbbc8e4458cacac6d8",
        "369b3bb460794b4f8e66ffda9515fb7c8eafd7973517b33c7b4dd1a38dd6369b",
        "cd3af8e0ac37db76426eaea561519c3dd973357374ca6d09627498fe5ecd99ed",
        "91c62b2fa70d42dda53864225a2095764881d4d616c9edd91eff124f7f998f8d",
        "6e4bbccdb6a3acbda55e058f6a434e89055008ef5b770dcacd5402cea019c2a2"
    };
    static void report(R80BulkIndex index)throws IOException{
        Map<String,List<List<String>>> tables=AiInventorySnapshot.foregroundTables(index);long cells=0;int pos=index.version()==OLD_REVISION?0:index.version()==REVISION?8:16;
        for(Map.Entry<String,List<List<String>>> e:tables.entrySet()){List<List<String>> t=e.getValue();cells+=(long)t.size()*t.get(0).size();String hash=AiStagePlan.tableDigest(t);if(!GOLDEN[pos++].equals(hash))throw new AssertionError("wide join parity "+e.getKey());System.out.println(e.getKey()+" "+t.size()+" "+hash);}
        if(cells>AiCompactDetails.MAX_CELLS||tables.get("Unit details").size()<250000)throw new AssertionError("current scale dimensions");
        System.out.println("R223 revision="+index.version()+" rows="+index.lastRow()+" fields="+index.fieldCount()+" logical_cells="+cells+" PASS");
    }
    public static void main(String[] args)throws Exception{
        List<List<String>> tail=tail(),rows=prior(tail.size());report(index(rows,OLD_REVISION));
        rows.addAll(tail);if(rows.size()!=ROWS)throw new AssertionError("first row count");report(index(rows,REVISION));
        rows.addAll(secondTail());if(rows.size()>GRID_ROWS)throw new AssertionError("second row count");report(index(rows,490));
    }
}

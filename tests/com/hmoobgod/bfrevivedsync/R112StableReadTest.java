package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
final class R112StableReadTest {
    static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError();checks++;}
    public static void main(String[] args)throws Exception{
        long[] values={265,266,266,266};int[] reads={0},calls={0};
        String result=R112StableRead.prove(265,()->values[reads[0]++],at->{calls[0]++;return "r"+at;});
        check(result.equals("r266")&&calls[0]==2);
        long[] next={265,266,266};reads[0]=0;calls[0]=0;
        check(R112StableRead.prove(265,()->next[reads[0]++],at->{if(++calls[0]==1)throw new R110SourceProof.Moved("move",266);return at;})==266);
        for(String message:new String[]{"Literal source ledger mismatch","Literal source roster mismatch","AI allocation base changed","literal readback mismatch"}){
            IOException conflict=new IOException(message);calls[0]=0;
            try{R112StableRead.prove(265,()->265,at->{calls[0]++;throw conflict;});throw new AssertionError();}
            catch(IOException refused){check(refused==conflict&&calls[0]==1);}
        }
        long[] moving={265};calls[0]=0;
        try{R112StableRead.prove(265,()->moving[0]++,at->{calls[0]++;return true;});throw new AssertionError();}
        catch(IOException refused){check(calls[0]==3&&refused.getMessage().equals("Read-only revision proof did not settle"));}
        try{R112StableRead.prove(265,()->264,at->{throw new AssertionError();});throw new AssertionError();}
        catch(IOException refused){check(refused.getMessage().contains("regressed"));}
        try{R112StableRead.prove(265,()->265,at->{throw new R110SourceProof.Moved("move",266);});throw new AssertionError();}
        catch(IOException refused){check(refused.getMessage().contains("regressed"));}
        R112StableRead.sameRevision(266,266);check(true);
        try{R112StableRead.sameRevision(266,267);throw new AssertionError();}
        catch(R110SourceProof.Moved moved){check(moved.observed==267);}
        try{R112StableRead.sameRevision(266,265);throw new AssertionError();}
        catch(IOException refused){check(!(refused instanceof R110SourceProof.Moved));}
        R80BulkIndex index=new R80BulkIndex(R88ProjectionTest.SCOPE);
        java.util.List<java.util.List<String>> roster=R88ProjectionTest.projection(index,R86MembershipTest.snapshot(100,1,12));
        R88ProjectionTest.Memory io=new R88ProjectionTest.Memory(){
            boolean move=true;
            @Override public java.util.List<java.util.List<String>> read(int a,int b){
                if(move){move=false;version++;}return super.read(a,b);
            }
            @Override public void verifyLedger(long at)throws IOException{check(at==version);}
        };
        io.replace(-1,roster);long before=io.version;
        check(R88Projection.publish(R88ProjectionTest.SCOPE,roster,io,before,true).contains("unchanged")&&io.writes==1);
        R91ProjectionReceiptTest.Journal receipt=new R91ProjectionReceiptTest.Journal();
        receipt.save(R91ProjectionReceipt.create(R91ProjectionReceiptTest.TRACKER,R88ProjectionTest.SCOPE,roster.size(),roster).encode());
        check(R91ProjectionReceipt.recover(receipt,R91ProjectionReceiptTest.TRACKER,R88ProjectionTest.SCOPE,io,io.version)&&io.writes==1&&receipt.bytes==null);
        System.out.println(checks+" R112 stable read assertions passed");
    }
}

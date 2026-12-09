package com.hmoobgod.bfrevivedsync;

import java.io.IOException;

final class R110SourceProofTest {
    static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError();checks++;}
    public static void main(String[] args)throws Exception{
        int[] scans={0},reads={0};long[] revisions={262,263};
        long result=R110SourceProof.prove(262,()->revisions[reads[0]++],at->{
            if(++scans[0]==1)throw new R110SourceProof.Moved("late revision",263);
            check(at==263);
        });
        check(result==263&&scans[0]==2&&reads[0]==2);
        scans[0]=0;
        for(IOException failure:new IOException[]{new IOException("Literal source ledger mismatch"),new IOException("Literal source roster mismatch"),new java.net.SocketTimeoutException(),new IOException("quota")}){
            try{R110SourceProof.prove(262,()->262,at->{scans[0]++;throw failure;});throw new AssertionError();}
            catch(IOException refused){check(refused==failure);}
        }
        check(scans[0]==4);
        scans[0]=0;long[] moving={262};
        try{R110SourceProof.prove(262,()->moving[0]++,at->{scans[0]++;throw new R110SourceProof.Moved("moving",at+1);});throw new AssertionError();}
        catch(IOException refused){check(refused.getMessage().equals("Source revision did not settle after roster verification"));}
        check(scans[0]==3);
        for(long invalid:new long[]{-1,261}){
            try{R110SourceProof.prove(262,()->invalid,at->{throw new AssertionError("no proof");});throw new AssertionError();}
            catch(IOException refused){check(refused.getMessage().equals("Source revision unavailable or regressed"));}
        }
        try{R110SourceProof.prove(262,()->262,at->{throw new R110SourceProof.Moved("late revision",263);});throw new AssertionError();}
        catch(IOException refused){check(refused.getMessage().equals("Source revision unavailable or regressed"));}
        System.out.println(checks+" R110 source proof assertions passed");
    }
}

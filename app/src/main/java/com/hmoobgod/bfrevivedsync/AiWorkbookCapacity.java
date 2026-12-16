package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.math.BigInteger;

/** Count physical allocated cells, including inactive generations and manual grids. */
final class AiWorkbookCapacity {
    static final long LIMIT=10_000_000L;
    static long addGrid(long count,int rows,int cols)throws IOException{
        if(count<0||rows<=0||cols<=0)throw new IOException("Invalid workbook capacity metadata");
        long cells=(long)rows*cols;
        if(count>Long.MAX_VALUE-cells)throw new IOException("Invalid workbook capacity metadata");
        return count+cells;
    }
    static void require(long allocated,long additional)throws IOException{
        if(allocated<0||additional<0)throw new IOException("Invalid workbook capacity metadata");
        if(allocated>LIMIT||additional>LIMIT-allocated)throw new Exceeded(allocated,additional);
    }
    /** Diagnostic only. Candidates are not certified safe to retire. The unchanged
     * admission gate still charges every physical cell, even inactive grids. */
    static void requireWithInactive(long allocated,long additional,long inactive,int grids)throws IOException{
        if(inactive<0||inactive>allocated||grids<0||(grids==0)!=(inactive==0)||inactive<grids)
            throw new IOException("Invalid inactive capacity metadata");
        try{require(allocated,additional);}catch(Exceeded blocked){
            BigInteger limit=BigInteger.valueOf(LIMIT);
            BigInteger deficit=BigInteger.valueOf(allocated).add(BigInteger.valueOf(additional)).subtract(limit);
            BigInteger hypothetical=deficit.subtract(BigInteger.valueOf(inactive));
            String detail=" Minimum capacity relief: "+deficit+" cells. Inactive stage grids: "+grids+
                " ("+inactive+" cells; review candidates only). Hypothetical after verified retirement of all candidates: "+
                (hypothetical.signum()>0?hypothetical+" cells still needed.":hypothetical.negate()+" cells free after publication.")+
                " No retirement authorized; fresh archive, dependency and pending-state verification required.";
            throw new Exceeded(allocated,additional,detail);
        }
    }
    static final class Exceeded extends IOException {
        final long allocated,additional;
        private Exceeded(long allocated,long additional){this(allocated,additional,"");}
        private Exceeded(long allocated,long additional,String detail){
            super("Workbook cell limit: "+allocated+" allocated, "+additional+" additional needed, limit "+LIMIT+
                ". Existing AI pointer and grids retained; capacity review required before retry."+detail);
            this.allocated=allocated;this.additional=additional;
        }
    }
}

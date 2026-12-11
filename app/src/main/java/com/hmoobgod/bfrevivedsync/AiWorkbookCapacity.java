package com.hmoobgod.bfrevivedsync;

import java.io.IOException;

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
    static final class Exceeded extends IOException {
        final long allocated,additional;
        private Exceeded(long allocated,long additional){
            super("Workbook cell limit: "+allocated+" allocated, "+additional+" additional needed, limit "+LIMIT+
                ". Existing AI pointer and grids retained; capacity review required before retry.");
            this.allocated=allocated;this.additional=additional;
        }
    }
}

package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.List;

/** Read-only verification after a single attempted projection publication.
 * A late version can invalidate a read, never authorize a repeated POST. */
final class R93ProjectionReadback {
    static long verify(R88Projection.IO io,String scope,List<List<String>> expected,int capacity)throws IOException{
        for(int attempt=0;attempt<2;attempt++){
            long before=io.revision();
            if(before<=0)throw new IOException("projection revision unavailable");
            int actual=io.capacity();
            if(actual!=capacity||!R88Projection.validate(R88Projection.readAll(io,actual),scope).equals(expected))
                throw new IOException("projection readback mismatch");
            long after=io.revision();
            if(after==before)return before;
            if(after<=0)throw new IOException("projection revision unavailable");
            if(after<before)break;
        }
        throw new IOException("projection concurrent edit");
    }
    static boolean canRetain(long before,long verified,int confirmedProjectionWrites){
        return confirmedProjectionWrites>=1&&confirmedProjectionWrites<=2&&R80BulkIndex.accountsFor(before,verified,confirmedProjectionWrites);
    }
}

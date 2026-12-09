package com.hmoobgod.bfrevivedsync;

import java.io.IOException;

/** Repeat only read-only proofs across a monotonic observed revision movement. */
final class R112StableRead {
    interface Check<T> { T read(long revision)throws IOException; }
    static <T> T prove(long minimum,R92Revision.Version versions,Check<T> check)throws IOException{
        if(minimum<=0)throw new IOException("Source revision unavailable or regressed");
        for(int attempt=0;attempt<3;attempt++){
            long before=versions.read();
            if(before<minimum)throw new IOException("Source revision unavailable or regressed");
            T value;
            try{value=check.read(before);}
            catch(R110SourceProof.Moved moved){
                if(moved.observed>=0&&moved.observed<=before)throw new IOException("Source revision unavailable or regressed");
                minimum=Math.max(before,moved.observed);continue;
            }
            long after=versions.read();
            if(after<before)throw new IOException("Source revision unavailable or regressed");
            if(after==before)return value;
            minimum=after;
        }
        throw new IOException("Read-only revision proof did not settle");
    }
    static void sameRevision(long expected,long actual)throws IOException{
        if(actual<expected)throw new IOException("Source revision unavailable or regressed");
        if(actual>expected)throw new R110SourceProof.Moved("Read-only revision moved",actual);
    }
}

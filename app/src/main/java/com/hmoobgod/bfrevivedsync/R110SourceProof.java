package com.hmoobgod.bfrevivedsync;

import java.io.IOException;

/** Bounded read-only source proof after a confirmed roster write. */
final class R110SourceProof {
    static class Moved extends IOException {
        final long observed;
        Moved(String message,long observed){super(message);this.observed=observed;}
    }
    interface Proof { void check(long revision)throws IOException; }
    static long prove(long minimum,R92Revision.Version versions,Proof proof)throws IOException{
        if(minimum<=0)throw new IOException("Source revision unavailable or regressed");
        for(int attempt=0;attempt<3;attempt++){
            long candidate=versions.read();
            if(candidate<minimum)throw new IOException("Source revision unavailable or regressed");
            try{proof.check(candidate);return candidate;}
            catch(Moved moved){minimum=Math.max(candidate,moved.observed);}
        }
        throw new IOException("Source revision did not settle after roster verification");
    }
}

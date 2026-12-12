package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Uses the same process-local storage fence as foreground and background writes.
 * Never steals or releases another operation's lock. */
final class R164ArchiveLease {
    interface Work<T> { T run() throws IOException; }
    static <T> T run(AtomicBoolean shared,Work<T> work)throws IOException {
        if(!shared.compareAndSet(false,true))throw new IOException("Another tracker operation is in progress");
        try{return work.run();}finally{shared.set(false);}
    }
}

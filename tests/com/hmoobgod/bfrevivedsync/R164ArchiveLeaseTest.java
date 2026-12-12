package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
final class R164ArchiveLeaseTest {
    static int n;
    static void yes(boolean v){if(!v)throw new AssertionError("assertion "+n);n++;}
    public static void main(String[] args)throws Exception{
        AtomicBoolean shared=new AtomicBoolean(true);AtomicBoolean called=new AtomicBoolean(false);
        try{R164ArchiveLease.run(shared,()->{called.set(true);return 1;});throw new AssertionError("accepted busy");}catch(IOException expected){n++;}
        yes(shared.get());yes(!called.get());shared.set(false);
        yes(R164ArchiveLease.run(shared,()->{yes(shared.get());try{R164ArchiveLease.run(shared,()->0);throw new AssertionError("reentrant");}catch(IOException expected){n++;}yes(shared.get());return 164;})==164);
        yes(!shared.get());
        try{R164ArchiveLease.run(shared,()->{throw new IOException("scan failed");});throw new AssertionError("accepted failure");}catch(IOException expected){n++;}yes(!shared.get());
        try{R164ArchiveLease.run(shared,()->{throw new IllegalStateException("cancel");});throw new AssertionError("accepted failure");}catch(IllegalStateException expected){n++;}yes(!shared.get());
        System.out.println("R164 archive lease: "+n+" assertions PASS");
    }
}

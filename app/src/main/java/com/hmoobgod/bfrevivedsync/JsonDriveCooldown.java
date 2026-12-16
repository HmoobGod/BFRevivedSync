package com.hmoobgod.bfrevivedsync;

import java.io.IOException;

/** Conservative restart recovery: replay a persisted pause in full on process start.
 * A huge Retry-After is an indefinite block, not a truncated pause. No wall-clock
 * change can shorten a recorded pause. Single application process/store owner only.
 */
final class JsonDriveCooldown implements JsonDriveReadTransport.Quota {
    interface Store { long load() throws IOException; void save(long seconds) throws IOException; }
    private static final long MAX_SECONDS=7*24*60*60L;
    private final Store store;
    private final SheetsRateLimit.Clock elapsed;
    private final SheetsRateLimit.Window parser;
    private long deadline, saved;
    private boolean poisoned;
    JsonDriveCooldown(Store store,SheetsRateLimit.Clock elapsed,SheetsRateLimit.Clock wall)throws IOException {
        if(store==null||elapsed==null||wall==null)throw new IOException("Cooldown store/clock required");
        this.store=store;this.elapsed=elapsed;parser=new SheetsRateLimit.Window(elapsed,wall);
        saved=store.load();
        if(saved<0 || (saved>MAX_SECONDS&&saved!=Long.MAX_VALUE))throw new IOException("Invalid persisted Drive cooldown");
        deadline=deadline(saved);
    }
    private long deadline(long seconds)throws IOException {
        long now=elapsed.millis();if(now<0)throw new IOException("Invalid elapsed clock");
        return seconds==Long.MAX_VALUE?Long.MAX_VALUE:now+Math.min(seconds*1000,Long.MAX_VALUE-now);
    }
    private void persist(long seconds)throws IOException {
        try{store.save(seconds);saved=seconds;}catch(IOException|RuntimeException e){poisoned=true;throw new IOException("Drive cooldown persistence failed");}
    }
    public synchronized void check()throws IOException {
        if(poisoned||saved==Long.MAX_VALUE||elapsed.millis()<0||elapsed.millis()<deadline)throw new IOException("Drive retry window active or unavailable");
        if(saved!=0)persist(0);
    }
    public synchronized void record(String retry)throws IOException {
        if(poisoned)throw new IOException("Drive cooldown unavailable");
        long seconds=parser.record(retry).remainingSeconds;
        if(seconds>MAX_SECONDS||saved==Long.MAX_VALUE)seconds=Long.MAX_VALUE;
        long next=deadline(seconds); if(next<deadline)return;
        // Update in-memory block before persistence, so an I/O failure stops the process.
        deadline=next;persist(seconds);
    }
}

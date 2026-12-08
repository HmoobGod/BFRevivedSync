package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded publication and sanitized progress. Remote field history is the durable
 * recovery ledger; no private account data or tokens are persisted by this class. */
final class R79BulkUpload {
    static final long MAX_BYTES=450_000;
    static final int MAX_ROWS=1200;
    static final long REQUEST_SPACING_MS=1100;

    interface Clock { long now(); }
    interface Sleeper { void sleep(long millis)throws InterruptedException; }
    static final class Pacer {
        enum Lane { SHEETS_READ, SHEETS_WRITE, DRIVE_REVISION }
        private final Clock clock;
        private final Sleeper sleeper;
        private final long[] next = new long[Lane.values().length];
        Pacer(Clock clock,Sleeper sleeper){this.clock=clock;this.sleeper=sleeper;}
        void await()throws IOException { await(Lane.SHEETS_READ); }
        synchronized void await(Lane lane)throws IOException {
            int slot=lane.ordinal();
            long remaining=next[slot]-clock.now();
            try{while(remaining>0){sleeper.sleep(remaining);remaining=next[slot]-clock.now();}}
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException("Sheets pacing interrupted");}
            next[slot]=clock.now()+(lane==Lane.DRIVE_REVISION?250:REQUEST_SPACING_MS);
        }
    }

    static final class Progress {
        private final Consumer<String> sink;
        private int parts,confirmed;
        private final long start=System.nanoTime();
        private long reconciled;
        private long rows,confirmedRows;
        private String stage="Checking tracker",audit="";
        Progress(Consumer<String> sink){this.sink=sink;}
        void reconcile(){stage="Reconciling prior bulk observations";emit();}
        void plan(List<List<List<String>>> plan){
            reconciled=System.nanoTime();
            parts=plan.size();rows=0;confirmed=0;confirmedRows=0;
            for(List<List<String>> part:plan)rows+=part.size();
            stage="Publishing changed bulk observations";emit();
        }
        void confirm(int count){confirmed++;confirmedRows+=count;emit();}
        void unchanged(){reconciled=System.nanoTime();stage="All observed fields already present";emit();}
        void audit(String value){audit=value;}
        void projecting(){stage="Verifying spreadsheet roster projection";emit();}
        String timing(){
            long end=System.nanoTime(),split=reconciled==0?end:reconciled;
            return "History/plan "+((split-start)/1000000)+" ms; publish/finalize "+((end-split)/1000000)+" ms; total "+((end-start)/1000000)+" ms."+(audit.isEmpty()?"":"\n"+audit);
        }
        String summary(){return stage+(parts==0?".":": "+confirmed+"/"+parts+" chunks, "+confirmedRows+"/"+rows+" planned rows verified.");}
        private void emit(){sink.accept(summary());}
    }

    private static final Pattern HTTP=Pattern.compile("Sheets request failed \\(HTTP ([1-5][0-9]{2})\\)");
    static String failure(Throwable error){return failure(error,true);}
    static String failure(Throwable error,boolean attemptedWrite){
        // Only fixed labels and validated HTTP status codes reach the UI.
        for(Throwable e=error;e!=null;e=e.getCause()){
            if(e instanceof SocketTimeoutException)return attemptedWrite?"Google Sheets request timed out; the last append may have committed.":"Google Sheets read timed out before publication; no new write attempted.";
            if(e instanceof PagedSheetRead.TooLarge)return "Google Sheets read response exceeded the bounded response limit.";
            String m=e.getMessage();
            if(m==null)continue;
            Matcher http=HTTP.matcher(m);
            if(http.matches())return "Google Sheets returned HTTP "+http.group(1)+".";
            if(m.equals("Invalid membership manifest")||m.equals("Conflicting membership history"))return "Current membership could not be verified. Last complete inventory and history retained.";
            if(m.equals("Captured field audit mismatch"))return "Captured fields could not all be reconciled with the verified ledger.";
            if(m.equals("Pending append receipt not confirmed"))return "Previous append receipt is not independently confirmed; no new writes sent.";
            if(m.equals("Pending receipt storage failed"))return "Local append receipt storage could not be confirmed.";
            if(m.startsWith("Invalid raw ")||m.equals("Unexpected nonliteral raw cell"))return "Raw verification did not match the expected literal cell structure.";
            if(m.equals("Sheets append not confirmed by readback"))return "Google Sheets append could not be verified.";
            if(m.equals("Tracker changed during history scan")||m.equals("Tracker revision did not settle during history scan"))
                return "Tracker revision changed during ledger scan; no new ledger append planned.";
            if(m.equals("Ledger revision unavailable before scan")||m.equals("Ledger revision unavailable or regressed during scan"))
                return "Tracker revision unavailable or regressed during ledger scan; no new ledger append planned.";
            if(m.equals("Tracker changed before publication"))return "Tracker revision changed after planning; no new ledger append sent.";
            if(m.equals("newer or conflicting bulk history"))return "Captured field timestamp conflicts with verified ledger history; no blind overwrite.";
            if(m.equals("bulk snapshot ID conflict"))return "Snapshot identifier already exists in verified ledger history; no blind overwrite.";
            if(m.equals("bulk append range conflict")||m.equals("bulk append position changed")||
               m.equals("unit part conflict")||m.equals("legacy snapshot conflict")||m.equals("legacy snapshot and part conflict")||
               m.equals("Snapshot conflict or incomplete prior append; no write"))
                return "Conflicting or newer tracker observations; no blind overwrite.";
            if(m.equals("Unexpected managed row shape or gap")||m.equals("Managed header mismatch")||m.equals("Unexpected non-text cell in owned tab"))
                return "Managed tracker structure did not match the expected schema.";
            if(m.equals("Google authorization required"))return "Google authorization is required.";
            if(m.equals("Workbook is not configured for AI publication")||m.equals("Managed AI pointer is missing")||
                m.equals("Invalid AI publication pointer"))return "The workbook needs its AI publication marker and managed pointer.";
            if(m.equals("Private acceptance workbook changed during the preflight"))return "The acceptance workbook changed during verification.";
        }
        return "Bulk upload interrupted or unconfirmed; exact remote error unavailable.";
    }
}

package com.hmoobgod.bfrevivedsync;
import java.io.*;
import java.util.*;

/** Single writer for one explicitly authorized tracker. Transport owns Google OAuth.
 * Never creates, clears, deletes or updates existing cells. RAW append only.
 * A dedicated tab with the exact header must already exist. */
public final class SheetsWriter {
    public interface Transport {
        List<List<String>> readOwnedTab() throws IOException;
        void appendRaw(List<List<String>> rows) throws IOException;
    }
    public enum Outcome { WRITTEN, ALREADY_PRESENT }
    private final Transport transport;
    public SheetsWriter(Transport transport){this.transport=Objects.requireNonNull(transport);}
    public synchronized Outcome publish(EvidenceStore.State state)throws IOException {
        List<List<String>> expected=SheetsSnapshot.rows(state);
        if(contains(transport.readOwnedTab(),expected))return Outcome.ALREADY_PRESENT;
        try {transport.appendRaw(expected);} catch(IOException uncertain) {
            // No blind retry: the server may already have committed the append.
            try {if(contains(transport.readOwnedTab(),expected))return Outcome.WRITTEN;}
            catch(IOException readFailure){uncertain.addSuppressed(readFailure);}
            throw uncertain;
        }
        if(!contains(transport.readOwnedTab(),expected))throw new IOException("Sheets append not confirmed by readback");
        return Outcome.WRITTEN;
    }
    private static boolean contains(List<List<String>> actual,List<List<String>> expected)throws IOException {
        if(actual==null||actual.isEmpty()||!SheetsSnapshot.HEADER.equals(actual.get(0)))throw new IOException("Owned tab missing or header mismatch");
        String id=expected.get(0).get(0); List<List<String>> matching=new ArrayList<>();
        for(int i=1;i<actual.size();i++){
            List<String> row=actual.get(i); if(row==null||row.size()!=SheetsSnapshot.HEADER.size())throw new IOException("Unexpected row shape; no write");
            if(id.equals(row.get(0)))matching.add(row);
        }
        if(matching.isEmpty())return false;
        if(!matching.equals(expected))throw new IOException("Snapshot conflict or incomplete prior append; no write");
        return true;
    }
}

package com.hmoobgod.bfrevivedsync;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
/** Hash-only write intent. Unresolved results never permit another projection write. */
final class R91ProjectionReceipt {
    static final int LIMIT=1024;
    final String tracker,scope,proof;
    final int capacity;
    R91ProjectionReceipt(String tracker,String scope,int capacity,String proof)throws IOException{
        if(!TrackerTarget.isId(tracker)||!R74BulkDelta.validScope(scope)||capacity<3||capacity>R88Projection.MAX_ROWS||proof==null||!proof.matches("[0-9a-f]{64}"))throw new IOException("projection receipt invalid");
        this.tracker=tracker;this.scope=scope;this.capacity=capacity;this.proof=proof;
    }
    static R91ProjectionReceipt create(String tracker,String scope,int capacity,List<List<String>> rows)throws IOException{
        R88Projection.validate(rows,scope);
        if(capacity<rows.size())throw new IOException("projection receipt capacity");
        return new R91ProjectionReceipt(tracker,scope,capacity,R88Projection.digest(rows));
    }
    byte[] encode(){
        String body="R91|"+tracker+"|"+scope+"|"+capacity+"|"+proof;
        return (body+"|"+R90Fast.hex(EvidenceStore.hash(body.getBytes(StandardCharsets.UTF_8)))).getBytes(StandardCharsets.UTF_8);
    }
    static R91ProjectionReceipt decode(byte[] bytes)throws IOException{
        if(bytes==null||bytes.length>LIMIT)throw new IOException("projection receipt invalid");
        String text=new String(bytes,StandardCharsets.UTF_8);int last=text.lastIndexOf('|');
        if(last<0||!R90Fast.hex(EvidenceStore.hash(text.substring(0,last).getBytes(StandardCharsets.UTF_8))).equals(text.substring(last+1)))throw new IOException("projection receipt invalid");
        String[] p=text.substring(0,last).split("\\|",-1);
        if(p.length!=5||!"R91".equals(p[0]))throw new IOException("projection receipt invalid");
        try{return new R91ProjectionReceipt(p[1],p[2],Integer.parseInt(p[3]),p[4]);}catch(NumberFormatException e){throw new IOException("projection receipt invalid");}
    }
    boolean matches(String tracker,String scope,int actual,List<List<String>> table)throws IOException{
        if(!this.tracker.equals(tracker)||!this.scope.equals(scope)||capacity!=actual||table.size()!=actual)return false;
        return proof.equals(R88Projection.digest(R88Projection.validate(table,scope)));
    }
    interface Journal{byte[] load()throws IOException;void save(byte[] bytes)throws IOException;void clear()throws IOException;}
    static boolean recover(Journal journal,String tracker,String scope,R88Projection.IO io)throws IOException{
        return recover(journal,tracker,scope,io,0);
    }
    static boolean recover(Journal journal,String tracker,String scope,R88Projection.IO io,long minimum)throws IOException{
        byte[] bytes=journal.load();if(bytes==null)return false;
        R91ProjectionReceipt receipt=decode(bytes);
        if(!receipt.tracker.equals(tracker)||!receipt.scope.equals(scope))throw new IOException("projection receipt scope");
        if(minimum>0){
            R112StableRead.prove(minimum,io::revision,at->{
                int actual=io.capacity();
                if(actual!=receipt.capacity||!receipt.matches(tracker,scope,actual,R88Projection.readAll(io,actual)))throw new IOException("projection receipt pending");
                return true;
            });
            journal.clear();return true;
        }
        long before=io.revision();if(before<=0)throw new IOException("projection revision unavailable");
        int actual=io.capacity();
        if(actual!=receipt.capacity||!receipt.matches(tracker,scope,actual,R88Projection.readAll(io,actual))||io.revision()!=before)throw new IOException("projection receipt pending");
        journal.clear();return true;
    }
    static String reason(Throwable error){
        if(error instanceof SheetsRateLimit)return "RATE_LIMITED";
        if(error instanceof java.net.SocketTimeoutException)return "REQUEST_TIMEOUT";
        String m=error.getMessage();
        if(m==null)return "UNEXPECTED_FAILURE";
        switch(m){
            case "projection payload limit":return "PAYLOAD_LIMIT";
            case "projection raw payload limit":return "RAW_PAYLOAD_LIMIT";
            case "projection concurrent edit":return "REVISION_CHANGED";
            case "projection revision unavailable":return "REVISION_UNAVAILABLE";
            case "projection newer or conflicting membership":return "NEWER_OR_CONFLICTING_MEMBERSHIP";
            case "projection edited":case "projection manual data":case "projection literal":return "EXISTING_CONTENT_NOT_OWNED";
            case "projection ownership":case "projection tracker":case "projection width":return "OWNERSHIP_OR_SCHEMA";
            case "projection receipt invalid":case "projection receipt scope":return "RECEIPT_INVALID_OR_WRONG_SCOPE";
            case "projection receipt pending":return "PENDING_WRITE_UNCONFIRMED";
            case "projection receipt unavailable":return "RECEIPT_STORAGE_UNAVAILABLE";
            case "projection expansion unconfirmed":return "GRID_EXPANSION_UNCONFIRMED";
            case "projection readback mismatch":return "READBACK_MISMATCH";
            case "projection membership":case "projection unit identity":case "projection field":case "projection copy":return "INVALID_PROJECTION_DATA";
            default:return "PROJECTION_OPERATION_FAILED";
        }
    }
}

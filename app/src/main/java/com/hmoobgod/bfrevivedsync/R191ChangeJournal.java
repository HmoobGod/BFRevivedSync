package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.security.MessageDigest;
import java.util.*;

/** Private cumulative ledger-only reports. Not an AI publication or review acknowledgement.
 * The caller must supply a fresh independently proven end index. The enclosing AtomicFile
 * is the only mutable store; failure leaves an older report historical, not fresh. */
final class R191ChangeJournal {
    static final int REPORT_LIMIT=2*1024*1024, LIMIT=4*1024*1024;
    interface Store {byte[] read()throws IOException;void write(byte[] bytes)throws IOException;}
    private static final String MAGIC="BF-R191-DELTA-1";
    private R191ChangeJournal(){}
    static String save(Store store,String tracker,R190ChangeIndex.Capture change,R80BulkIndex end)throws IOException {
        if(change==null||end==null||!change.scope.equals(end.scope)||end.version()<change.startRevision||end.writes()!=0||
            end.lastRow()<change.first||!end.completeMembershipAvailable())throw new IOException("delta endpoint not proven");
        change.validate(end);
        if(!change.auditedCapture()||(end.lastRow()>change.first&&end.version()==change.startRevision))throw new IOException("delta capture or revision unavailable");
        byte[] previous=store.read();
        List<byte[]> reports=new ArrayList<>();
        int origin=change.first;String originHash=change.startHash;
        if(previous!=null){
            if(previous.length>LIMIT||previous.length<32)throw new IOException("delta journal size");
            byte[] body=Arrays.copyOf(previous,previous.length-32);
            if(!MessageDigest.isEqual(EvidenceStore.hash(body),Arrays.copyOfRange(previous,previous.length-32,previous.length)))throw new IOException("delta journal checksum");
            try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(body))){
                if(!MAGIC.equals(in.readUTF())||!tracker.equals(in.readUTF())||!end.scope.equals(in.readUTF()))throw new IOException("delta journal scope");
                origin=in.readInt();originHash=in.readUTF();
                int last=in.readInt();String hash=in.readUTF();long revision=in.readLong();int n=in.readInt();
                if(last!=change.first||!hash.equals(change.startHash)||revision>change.startRevision||origin<1||origin>last||n<1||n>10000)
                    throw new IOException("delta journal gap; reconciliation required");
                for(int i=0;i<n;i++){
                    int size=in.readInt();if(size<1||size>REPORT_LIMIT||size>in.available())throw new IOException("delta report size");
                    byte[] report=new byte[size];in.readFully(report);reports.add(report);
                }
                if(in.available()!=0)throw new IOException("delta journal trailing bytes");
            }
        }
        if(end.lastRow()==change.first){
            if(!change.startHash.equals(end.historyDigestHex())||change.eventCount()!=0)throw new IOException("delta unchanged mismatch");
            return "UNCHANGED: "+change.unchangedFields()+" captured fields; prior change reports retained.";
        }
        ByteArrayOutputStream report=new ByteArrayOutputStream();change.write(end,report);reports.add(report.toByteArray());
        long size=256;for(byte[] bytes:reports)size+=4L+bytes.length;
        if(size>LIMIT-32)throw new IOException("delta journal full; review/export required");
        ByteArrayOutputStream body=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(body)){
            out.writeUTF(MAGIC);out.writeUTF(tracker);out.writeUTF(end.scope);out.writeInt(origin);out.writeUTF(originHash);
            out.writeInt(end.lastRow());out.writeUTF(end.historyDigestHex());out.writeLong(end.version());out.writeInt(reports.size());
            for(byte[] bytes:reports){out.writeInt(bytes.length);out.write(bytes);}out.flush();
        }
        byte[] bytes=body.toByteArray();if(bytes.length>LIMIT-32)throw new IOException("delta journal full");
        body.write(EvidenceStore.hash(bytes));store.write(body.toByteArray());
        return change.eventCount()+" events; "+change.unchangedFields()+" UNCHANGED captured fields; "+reports.size()+" retained change reports (ledger proof only).";
    }
}

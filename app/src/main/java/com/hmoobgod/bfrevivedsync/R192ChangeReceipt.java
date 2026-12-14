package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Local receipt over an already proven foreground publication. Not a remote
 * freshness claim or a new spreadsheet writer. Caller owns the storage lock. */
final class R192ChangeReceipt {
    static final int LIMIT=32768;
    private static final String MAGIC="BF-R192-CHANGE-RECEIPT-1";
    private R192ChangeReceipt(){}
    static byte[] bind(byte[] journal,String tracker,String scope,R80BulkIndex index,String pointer,long verifiedRevision)throws IOException{
        R191ChangeJournal.Snapshot s=R191ChangeJournal.inspect(journal,tracker,scope,false);
        if(index==null||!scope.equals(index.scope)||index.writes()!=0||!index.completeMembershipAvailable()||
           verifiedRevision<index.version()||index.version()<s.revision||s.last!=index.lastRow()||!s.hash.equals(index.historyDigestHex())||
           !AiStageJson.literal(pointer)||pointer.isEmpty())throw new IOException("delta publication endpoint mismatch");
        ByteArrayOutputStream body=new ByteArrayOutputStream();try(DataOutputStream out=new DataOutputStream(body)){
            out.writeUTF(MAGIC);out.writeUTF(tracker);out.writeUTF(scope);out.writeLong(verifiedRevision);
            out.writeInt(s.last);out.writeUTF(s.hash);out.writeUTF(AiStageJson.digest(journal));
            byte[] value=pointer.getBytes(StandardCharsets.UTF_8);out.writeInt(value.length);out.write(value);out.flush();
        }
        byte[] bytes=body.toByteArray();if(bytes.length>LIMIT-32)throw new IOException("delta receipt limit");
        body.write(EvidenceStore.hash(bytes));return body.toByteArray();
    }
    /** Called only after the segmented publisher's independent source, logical
     * table and pointer proof. This is a local binding, not a verifier or a
     * freshness shortcut. Legacy saved segmented plans remain readable. */
    static byte[] bindSegmented(byte[] journal,String tracker,String scope,R80BulkIndex index,
            String pointer,Map<?,?> verifiedManifest,long verifiedRevision)throws IOException{
        if(index==null||verifiedManifest==null||!"bf-ai-stage-v5-segmented".equals(verifiedManifest.get("schema"))||
           !"FOREGROUND_CONFIRMED_LEDGER".equals(verifiedManifest.get("proof_scope"))||
           !AiStageJson.literal(pointer)||!pointer.equals(new String(AiStageJson.encode(verifiedManifest),StandardCharsets.UTF_8))||
           !index.completeMembershipAvailable()||!index.changeMembership().hash.equals(verifiedManifest.get("membership_sha256"))||
           !AiStageJson.validHash(index.projectionProof())||!index.projectionProof().equals(verifiedManifest.get("roster_sha256"))||
           !(verifiedManifest.get("source_sha256") instanceof String)||!AiStageJson.validHash((String)verifiedManifest.get("source_sha256")))
            throw new IOException("segmented delta manifest binding");
        Object source=verifiedManifest.get("source_revision");
        if(!(source instanceof Integer||source instanceof Long)||((Number)source).longValue()<=0||
           ((Number)source).longValue()>index.version())throw new IOException("segmented delta source revision");
        return bind(journal,tracker,scope,index,pointer,verifiedRevision);
    }
    static void export(byte[] receipt,byte[] journal,String tracker,String scope,OutputStream out)throws IOException{
        R191ChangeJournal.Snapshot s=R191ChangeJournal.inspect(journal,tracker,scope);
        if(receipt==null||receipt.length<32||receipt.length>LIMIT)throw new IOException("delta publication receipt unavailable");
        byte[] body=Arrays.copyOf(receipt,receipt.length-32);
        if(!MessageDigest.isEqual(EvidenceStore.hash(body),Arrays.copyOfRange(receipt,receipt.length-32,receipt.length)))throw new IOException("delta receipt checksum");
        long revision;String pointer;
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(body))){
            if(!MAGIC.equals(in.readUTF())||!tracker.equals(in.readUTF())||!scope.equals(in.readUTF()))throw new IOException("delta receipt scope");
            revision=in.readLong();if(revision<s.revision||in.readInt()!=s.last||!s.hash.equals(in.readUTF())||!AiStageJson.digest(journal).equals(in.readUTF()))throw new IOException("delta receipt endpoint mismatch");
            int size=in.readInt();if(size<1||size!=in.available())throw new IOException("delta pointer shape");
            byte[] value=new byte[size];in.readFully(value);pointer=new String(value,StandardCharsets.UTF_8);
            if(!AiStageJson.literal(pointer)||!Arrays.equals(value,pointer.getBytes(StandardCharsets.UTF_8)))throw new IOException("delta pointer literal");
        }
        Map<String,Object> header=new TreeMap<>();header.put("schema","bf-verified-change-export-v1");
        header.put("status","HISTORICAL_VERIFIED_PUBLICATION_NOT_CURRENT_FRESHNESS");
        header.put("verified_revision",revision);header.put("pointer",pointer);header.put("pointer_sha256",AiStageJson.digest(pointer.getBytes(StandardCharsets.UTF_8)));
        header.put("from_row",s.origin);header.put("from_history_sha256",s.originHash);header.put("to_row",s.last);header.put("to_history_sha256",s.hash);
        header.put("report_count",s.reports.size());header.put("review_status","NOT_ACKNOWLEDGED");
        byte[] prefix=AiStageJson.encode(header);out.write(prefix,0,prefix.length-1);out.write(",\"reports\":[".getBytes(StandardCharsets.US_ASCII));
        boolean first=true;for(byte[] report:s.reports){if(!first)out.write(',');first=false;out.write(report);}
        out.write("]}\n".getBytes(StandardCharsets.US_ASCII));out.flush();
    }
}

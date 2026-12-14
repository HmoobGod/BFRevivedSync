package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.util.*;
import java.security.MessageDigest;

/** Exact source identity across a same-revision receipt refresh. The index
 * encoding predates a canonical HashMap ordering; either ordering is valid. */
final class R162StableReceiptTest {
    static final String TRACKER="BFRevivedAcceptanceFixture",SCOPE=R151PackedLedgerFixture.SCOPE;
    static int checks;
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);checks++;}
    interface Work{void run()throws IOException;}
    static void refuse(Work w)throws IOException{try{w.run();throw new AssertionError("expected refusal");}catch(IOException expected){checks++;}}
    // Swap two encoded IDs without changing the logical index, then recompute
    // its local checksum. This creates a valid alternate byte representation.
    static byte[] reorderIds(byte[] bytes)throws IOException{
        ByteArrayInputStream raw=new ByteArrayInputStream(bytes,0,bytes.length-32);DataInputStream in=new DataInputStream(raw);
        in.readInt();in.readUTF();in.readUTF();in.readLong();in.readInt();in.readUTF();byte[] sha=new byte[32];in.readFully(sha);
        for(int i=0;i<12;i++)in.readUTF();if(in.readBoolean())for(int i=0;i<12;i++)in.readUTF();
        if(in.readInt()<2)throw new IOException("fixture needs two IDs");
        int a=bytes.length-32-raw.available();in.readUTF();int b=bytes.length-32-raw.available();in.readUTF();int c=bytes.length-32-raw.available();
        byte[] result=bytes.clone();System.arraycopy(bytes,b,result,a,c-b);System.arraycopy(bytes,a,result,a+c-b,b-a);
        MessageDigest digest=AiStageJson.sha256();digest.update(result,0,result.length-32);System.arraycopy(digest.digest(),0,result,result.length-32,32);return result;
    }
    static int revisionOffset(byte[] bytes)throws IOException{
        ByteArrayInputStream raw=new ByteArrayInputStream(bytes,0,bytes.length-32);DataInputStream in=new DataInputStream(raw);
        in.readInt();in.readUTF();in.readUTF();return bytes.length-32-raw.available();
    }
    static void exactRevisionPatch(byte[] old,byte[] next,long revision)throws IOException{
        int at=revisionOffset(old);check(old.length==next.length,"revision patch size");
        check(java.nio.ByteBuffer.wrap(next).getLong(at)==revision,"revision patch value");
        check(Arrays.equals(Arrays.copyOfRange(old,0,at),Arrays.copyOfRange(next,0,at)),"unchanged header prefix");
        check(Arrays.equals(Arrays.copyOfRange(old,at+8,old.length-32),Arrays.copyOfRange(next,at+8,next.length-32)),"unchanged complete payload after version");
    }
    public static void main(String[] args)throws Exception{
        List<List<String>> tail=R151PackedLedgerFixture.tail(),rows=R151PackedLedgerFixture.prior(tail.size());rows.addAll(tail);
        R80BulkIndex original=R151PackedLedgerFixture.index(rows,true);byte[] one=original.encodeCheckpoint(TRACKER);byte[] two=reorderIds(one);
        long rev=original.version();check(!Arrays.equals(one,two),"alternate literal serialization");
        String history=original.historyDigestHex(),projection=original.projectionProof();int count=original.lastRow(),fields=original.fieldCount();original=null;rows=null;tail=null;
        R80BulkIndex.LocalCheckpoint a=new R80BulkIndex.LocalCheckpoint(one,TRACKER,SCOPE),b=new R80BulkIndex.LocalCheckpoint(two,TRACKER,SCOPE);
        check(a.index.sameHistory(b.index)&&a.index.fieldCount()==fields&&b.index.fieldCount()==fields,"same ordered history and fields");
        check(a.index.projection().equals(b.index.projection()),"same exact roster");
        boolean roundtripDrift=!Arrays.equals(one,a.index.encodeCheckpoint(TRACKER))||!Arrays.equals(two,b.index.encodeCheckpoint(TRACKER));
        check(roundtripDrift,"decode/re-encode is not guaranteed byte identity");
        check(Arrays.equals(one,a.retain(rev)),"retain first source bytes");check(Arrays.equals(two,b.retain(rev)),"retain alternate source bytes");
        check(AiStageJson.digest(two).equals(AiStageJson.digest(b.retain(rev))),"same source SHA across refresh");
        refuse(()->b.retain(rev-1));refuse(()->new R80BulkIndex.LocalCheckpoint(one,"different-tracker",SCOPE));refuse(()->new R80BulkIndex.LocalCheckpoint(one,TRACKER,"bulk-"+AiStageJson.digest(new byte[]{1})));
        byte[] changed=two.clone();R80BulkIndex.LocalCheckpoint tampered=new R80BulkIndex.LocalCheckpoint(changed,TRACKER,SCOPE);changed[0]^=1;refuse(()->tampered.retain(rev));
        byte[] advanced=a.retain(rev+1);R80BulkIndex moved=R80BulkIndex.decodeCheckpoint(advanced,TRACKER,SCOPE,rev+1);
        check(moved.lastRow()==count&&moved.fieldCount()==fields&&moved.historyDigestHex().equals(history)&&moved.projectionProof().equals(projection),"advanced revision preserves source proof");
        check(!Arrays.equals(advanced,one)&&moved.projection().equals(b.index.projection()),"advanced receipt changes SHA but not roster");
        exactRevisionPatch(one,advanced,rev+1);
        check(java.nio.ByteBuffer.wrap(one).getLong(revisionOffset(one))==rev,"original bytes unchanged");
        byte[] alternate=b.retain(rev+1);exactRevisionPatch(two,alternate,rev+1);
        check(!Arrays.equals(advanced,alternate),"alternate field ordering preserved across revision");
        check(a.index.version()==rev+1&&b.index.version()==rev+1,"remembered index revision matches saved receipt");
        check(R80BulkIndex.decodeCheckpoint(alternate,TRACKER,SCOPE,rev+1).sameHistory(moved),"alternate revision proof decodes");
        refuse(()->a.retain(rev+1));
        refuse(()->b.retain(rev+2));
        // Reject an edit to the original receipt bytes before advancing too.
        byte[] edited=one.clone();R80BulkIndex.LocalCheckpoint corrupt=new R80BulkIndex.LocalCheckpoint(edited,TRACKER,SCOPE);edited[edited.length-33]^=1;
        refuse(()->corrupt.retain(rev+1));
        System.out.println("R206 receipt patch: "+advanced.length+" bytes; only version and checksum changed; one full-size output clone, no field serialization");
        System.out.println("R162 stable checkpoint receipt: "+checks+" assertions PASS; rows="+count+" fields="+fields+" exact same-revision digest preserved, alternate serialization reproduced");
    }
}

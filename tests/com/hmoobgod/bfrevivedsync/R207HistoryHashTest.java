package com.hmoobgod.bfrevivedsync;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Independent original encoding reference, not a comparison of two callers
 * of the new hasher. Includes fixture ledger and UTF-8 boundary cases. */
public final class R207HistoryHashTest {
    static int checks;
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;}
    static byte[] reference(MessageDigest sha,byte[] prior,List<String> row){
        sha.update(prior);
        for(String cell:row){
            byte[] bytes=cell.getBytes(StandardCharsets.UTF_8);int n=bytes.length;
            sha.update((byte)(n>>>24));sha.update((byte)(n>>>16));
            sha.update((byte)(n>>>8));sha.update((byte)n);sha.update(bytes);
        }
        return sha.digest();
    }
    static String repeat(char c,int n){char[] chars=new char[n];Arrays.fill(chars,c);return new String(chars);}
    static List<String> edge(String a,String b,String c){
        List<String> row=new ArrayList<>(Collections.nCopies(12,""));row.set(0,"edge-id");row.set(1,"unrelated-scope");
        row.set(7,a);row.set(8,b);row.set(9,c);return row;
    }
    public static void main(String[] args)throws Exception{
        MessageDigest sha=MessageDigest.getInstance("SHA-256");byte[] prior=new byte[32];
        R80BulkIndex.HistoryProof proof=new R80BulkIndex.HistoryProof();
        R80BulkIndex index=new R80BulkIndex(R151PackedLedgerFixture.SCOPE);
        List<List<String>> edges=Arrays.asList(edge("","",""),edge("\u0000\u007f","ASCII","end"),
            edge("A\u00e9B","\u6c34\ud83d\ude00","tail"),edge("\ud800","\udc00","after"),
            edge(repeat('x',4090),"\u00e9",repeat('y',4096)),edge(repeat('z',5000),"short",""),
            edge(repeat('q',4000),repeat('w',120),"tail"),edge("ascii after long/unicode","", ""));
        for(List<String> row:edges){prior=reference(sha,prior,row);proof.observe(row);index.observe(row);
            check(proof.digestHex().equals(R90Fast.hex(prior)),"independent edge digest");
            check(proof.matches(index),"index/proof edge parity");}
        List<List<String>> tail=R151PackedLedgerFixture.tail(),rows=R151PackedLedgerFixture.prior(tail.size());rows.addAll(tail);
        proof=new R80BulkIndex.HistoryProof();prior=new byte[32];
        for(int i=1;i<rows.size();i++){List<String> row=rows.get(i);prior=reference(sha,prior,row);proof.observe(row);}
        check(proof.rows()==rows.size()&&proof.digestHex().equals(R90Fast.hex(prior)),"independent production-shaped digest");
        check(proof.matches(R151PackedLedgerFixture.index(rows,true)),"production-shaped index parity");
        System.out.println("R207 ordered history hash: "+checks+" assertions PASS; rows="+proof.rows()+" SHA256="+proof.digestHex());
    }
}

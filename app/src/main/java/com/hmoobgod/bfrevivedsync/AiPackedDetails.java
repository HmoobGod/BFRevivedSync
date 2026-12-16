package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.hmoobgod.bfrevivedsync.AiStageJson.*;
import static com.hmoobgod.bfrevivedsync.AiCompactDetails.*;

/** R149 experimental packed detail codec. No production transport or migration.
 * Literal logical rows and their exact digest are unchanged. */
final class AiPackedDetails {
    static final int PART_BYTES=8000;
    static final List<String> PHYSICAL_HEADER=Collections.unmodifiableList(Arrays.asList("copy_id","part","payload"));
    interface Decoder { List<List<String>> group(String json)throws IOException; }
    static final class Packed {
        final List<List<String>> rows;final int logicalRows;final String logicalSha,physicalSha;
        Packed(List<List<String>> rows,int n,String hash)throws IOException{this.rows=Collections.unmodifiableList(rows);logicalRows=n;logicalSha=hash;physicalSha=physicalHash(rows);}
    }
    private static String physicalHash(List<List<String>> rows)throws IOException{
        java.security.MessageDigest hash=sha256();hash.update((byte)'[');long bytes=2;int i=0;
        for(List<String> row:rows){require(row!=null&&row.size()==3,"packed physical width");for(Object cell:row)require(literal(cell),"packed physical literal");byte[] encoded=encode(row);bytes+=encoded.length+(i==0?0:1);require(bytes<=MAX_BYTES,"packed physical bytes");if(i++!=0)hash.update((byte)',');hash.update(encoded);}
        hash.update((byte)']');return R90Fast.hex(hash.digest());
    }
    private static String key(List<String> row,boolean first)throws IOException{
        require(row!=null&&row.size()==6,"packed detail width");for(Object cell:row)require(literal(cell),"packed detail literal");
        if(first){require(row.equals(HEADER),"packed detail header");return "HEADER";}
        require(R90Fast.id(row.get(0)),"packed copy identity");return row.get(0);
    }
    /** Hold only the current canonical group. Reuse the exact row bytes
     * already committed to the logical digest instead of encoding rows twice. */
    private static final class GroupBuffer extends ByteArrayOutputStream {
        private int rows;
        void add(byte[] raw)throws IOException{
            long size=(long)count+raw.length+2; // next delimiter and closing bracket
            require(rows<MAX_GROUP_ROWS&&size<=MAX_GROUP_BYTES,"packed group bound");
            write(rows++==0?'[':',');write(raw,0,raw.length);
        }
        void flushTo(List<List<String>> out,String key)throws IOException{
            if(rows==0)return;
            write(']');require(count<=MAX_GROUP_BYTES,"packed group bytes");
            int i=0;
            for(int pos=0;pos<count;){int end=Math.min(pos+PART_BYTES,count);
                while(end<count&&(buf[end]&0xc0)==0x80)end--;
                require(end>pos,"packed UTF8 boundary");
                String part=new String(buf,pos,end-pos,StandardCharsets.UTF_8);
                out.add(Collections.unmodifiableList(Arrays.asList(key,Integer.toString(i++),part)));
                require((long)out.size()*3<=MAX_CELLS,"packed physical cells");pos=end;
            }
            reset();rows=0;
        }
    }
    static Packed pack(Iterable<List<String>> logical)throws IOException{
        List<List<String>> out=new ArrayList<>();out.add(PHYSICAL_HEADER);GroupBuffer group=new GroupBuffer();HashRows h=new HashRows();Set<String> seen=new HashSet<>();String prev=null;
        for(List<String> row:logical){String k=key(row,h.rows==0);byte[] raw=encode(row);h.add(raw);
            if(!k.equals(prev)){group.flushTo(out,prev);require(seen.size()<MAX_GROUPS+1&&seen.add(k),"duplicate packed group");prev=k;}
            group.add(raw);}
        require(h.rows>0,"empty packed detail");group.flushTo(out,prev);return new Packed(out,h.rows,h.finish());
    }
    private static void decode(String key,List<String> parts,Decoder decoder,HashRows logical,int count,Sink sink)throws IOException{
        if(parts.isEmpty())return;String payload=String.join("",parts);byte[] raw=payload.getBytes(StandardCharsets.UTF_8);require(raw.length<=MAX_GROUP_BYTES,"packed group bytes");
        List<List<String>> group=decoder.group(payload);require(group!=null&&!group.isEmpty()&&group.size()<=MAX_GROUP_ROWS,"packed group shape");
        // Reuse the exact row bytes for logical hashing and canonical payload
        // comparison instead of encoding the entire group a second time.
        int offset=0;require(raw.length>=2&&raw[offset++]=='[',"packed canonical group");
        for(int i=0;i<group.size();i++){
            List<String> row=group.get(i);require(key(row,logical.rows==0).equals(key),"packed copy identity");
            if(i>0)require(offset<raw.length&&raw[offset++]==',',"packed canonical group");
            byte[] encoded=encode(row);require(encoded.length<=raw.length-offset,"packed canonical group");
            for(byte v:encoded)require(raw[offset++]==v,"packed canonical group");
            logical.add(encoded);require(logical.rows<=count,"packed logical count");
        }
        require(offset==raw.length-1&&raw[offset]==']',"packed canonical group");
        // The payload is the concatenation of valid literal parts. Validate
        // maximal UTF-8 split lengths without allocating duplicate strings.
        int pos=0;for(String part:parts){int end=Math.min(pos+PART_BYTES,raw.length);while(end<raw.length&&(raw[end]&0xc0)==0x80)end--;
            require(end>pos&&part.getBytes(StandardCharsets.UTF_8).length==end-pos,"packed canonical group");pos=end;}
        require(pos==raw.length,"packed canonical group");
        if(sink!=null)for(List<String> row:group)sink.row(row);
    }
    /** Decoder is a bounded strict array-of-string-arrays parser supplied by the
     * caller. Sink is provisional until the entire physical/logical proof passes. */
    static void verify(List<List<String>> packed,int count,String logicalSha,String physicalSha,Decoder decoder,Sink sink)throws IOException{
        require(packed!=null,"packed rows");
        verify((start,n,out)->{for(int i=start;i<start+n;i++)out.row(packed.get(i));},packed.size(),count,logicalSha,physicalSha,decoder,sink);
    }
    /** Stream physical pages and retain only the current copy group. The physical
     * digest is accumulated in the same pass; no full packed or expanded table. */
    static long verify(Rows packed,int physicalRows,int count,String logicalSha,String physicalSha,Decoder decoder,Sink sink)throws IOException{
        require(validHash(physicalSha),"packed physical digest");
        return verifyInternal(packed,physicalRows,count,logicalSha,physicalSha,decoder,sink);
    }
    /** V5 uses ordered independently verified segment hashes. Only the typed
     * exact segment stream may omit the v4 aggregate physical SHA. */
    interface VerifiedSegments extends Rows { int physicalRows(); void complete() throws IOException; }
    static long verifySegments(VerifiedSegments packed,int count,String logicalSha,Decoder decoder)throws IOException{
        require(packed!=null,"packed segment descriptor");
        long bytes=verifyInternal(packed,packed.physicalRows(),count,logicalSha,null,decoder,null);packed.complete();return bytes;
    }
    private static long verifyInternal(Rows packed,int physicalRows,int count,String logicalSha,String physicalSha,Decoder decoder,Sink sink)throws IOException{
        require(packed!=null&&physicalRows>0&&(long)physicalRows*3<=MAX_CELLS&&count>0&&(long)count*6<=MAX_CELLS&&validHash(logicalSha),"packed descriptor");
        require(decoder!=null,"packed decoder");
        final class Reader implements Sink {
            final HashRows h=new HashRows();final java.security.MessageDigest physical=sha256();final Set<String> seen=new HashSet<>();final List<String> parts=new ArrayList<>();String prev;long bytes,total=2;int n,limit;
            Reader(){physical.update((byte)'[');}
            public void row(List<String> row)throws IOException{
                require(n<limit&&row!=null&&row.size()==3,"packed physical width or count");for(Object cell:row)require(literal(cell),"packed physical literal");
                byte[] encoded=encode(row);total+=encoded.length+(n==0?0:1);require(total<=MAX_BYTES,"packed physical bytes");if(n!=0)physical.update((byte)',');physical.update(encoded);
                if(n++==0){require(PHYSICAL_HEADER.equals(row),"packed physical header");return;}
                String k=row.get(0),part=row.get(1),text=row.get(2);
                if(!k.equals(prev)){decode(prev,parts,decoder,h,count,sink);require(seen.size()<MAX_GROUPS+1&&seen.add(k),"duplicate packed group");parts.clear();bytes=0;prev=k;}
                int len=text.getBytes(StandardCharsets.UTF_8).length;bytes+=len;require(part.equals(Integer.toString(parts.size()))&&len>0&&len<=PART_BYTES&&bytes<=MAX_GROUP_BYTES,"packed part order or bound");parts.add(text);
            }
            long finish()throws IOException{decode(prev,parts,decoder,h,count,sink);physical.update((byte)']');require(n==physicalRows&&h.rows==count&&h.finish().equals(logicalSha)&&(physicalSha==null||R90Fast.hex(physical.digest()).equals(physicalSha)),"packed exact digest");return h.bytes;}
        }
        Reader r=new Reader();
        // Payload is bounded by 8KB UTF-8 per part. Keep response size bounded
        // even with escaped JSON and worst-case text rather than 1200 rows/page.
        for(int start=0;start<physicalRows;){int n=Math.min(64,physicalRows-start);r.limit=start+n;packed.read(start,n,r);require(r.n==r.limit,"packed page count");start+=n;}
        return r.finish();
    }
}

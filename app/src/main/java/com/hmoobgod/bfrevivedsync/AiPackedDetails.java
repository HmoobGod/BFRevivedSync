package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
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
    private static List<String> pieces(byte[] payload)throws IOException{
        List<String> parts=new ArrayList<>();for(int pos=0;pos<payload.length;){int end=Math.min(pos+PART_BYTES,payload.length);
            while(end<payload.length&&(payload[end]&0xc0)==0x80)end--;
            require(end>pos,"packed UTF8 boundary");parts.add(new String(payload,pos,end-pos,StandardCharsets.UTF_8));pos=end;}
        return parts;
    }
    private static void flush(List<List<String>> out,String key,List<List<String>> group)throws IOException{
        if(group.isEmpty())return;byte[] payload=encode(group);require(payload.length<=MAX_GROUP_BYTES,"packed group bytes");int i=0;
        for(String part:pieces(payload)){out.add(Collections.unmodifiableList(Arrays.asList(key,Integer.toString(i++),part)));require((long)out.size()*3<=MAX_CELLS,"packed physical cells");}
    }
    static Packed pack(Iterable<List<String>> logical)throws IOException{
        List<List<String>> out=new ArrayList<>();out.add(PHYSICAL_HEADER);List<List<String>> group=new ArrayList<>();HashRows h=new HashRows();Set<String> seen=new HashSet<>();String prev=null;long bytes=2;
        for(List<String> row:logical){String k=key(row,h.rows==0);byte[] raw=encode(row);h.add(raw);
            if(!k.equals(prev)){flush(out,prev,group);require(seen.size()<MAX_GROUPS+1&&seen.add(k),"duplicate packed group");group.clear();prev=k;bytes=2;}
            bytes+=raw.length+(group.isEmpty()?0:1);require(group.size()<MAX_GROUP_ROWS&&bytes<=MAX_GROUP_BYTES,"packed group bound");group.add(new ArrayList<>(row));}
        require(h.rows>0,"empty packed detail");flush(out,prev,group);return new Packed(out,h.rows,h.finish());
    }
    private static void decode(String key,List<String> parts,Decoder decoder,HashRows logical,int count,Sink sink)throws IOException{
        if(parts.isEmpty())return;String payload=String.join("",parts);byte[] raw=payload.getBytes(StandardCharsets.UTF_8);require(raw.length<=MAX_GROUP_BYTES,"packed group bytes");
        List<List<String>> group=decoder.group(payload);require(group!=null&&!group.isEmpty()&&group.size()<=MAX_GROUP_ROWS,"packed group shape");
        for(List<String> row:group){require(key(row,logical.rows==0).equals(key),"packed copy identity");logical.add(encode(row));require(logical.rows<=count,"packed logical count");}
        require(Arrays.equals(encode(group),raw)&&pieces(raw).equals(parts),"packed canonical group");
        if(sink!=null)for(List<String> row:group)sink.row(row);
    }
    /** Decoder is a bounded strict array-of-string-arrays parser supplied by the
     * caller. Sink is provisional until the entire physical/logical proof passes. */
    static void verify(List<List<String>> packed,int count,String logicalSha,String physicalSha,Decoder decoder,Sink sink)throws IOException{
        require(packed!=null&&!packed.isEmpty()&&PHYSICAL_HEADER.equals(packed.get(0))&&(long)packed.size()*3<=MAX_CELLS&&count>0&&(long)count*6<=MAX_CELLS&&validHash(logicalSha)&&validHash(physicalSha),"packed descriptor");
        require(decoder!=null,"packed decoder");HashRows h=new HashRows();Set<String> seen=new HashSet<>();String prev=null;List<String> parts=new ArrayList<>();long bytes=0,total=2;
        for(int i=1;i<packed.size();i++){List<String> row=packed.get(i);require(row!=null&&row.size()==3,"packed physical width");for(Object cell:row)require(literal(cell),"packed physical literal");
            total+=encode(row).length+1;require(total<=MAX_BYTES,"packed physical bytes");String k=row.get(0),p=row.get(1),text=row.get(2);
            if(!k.equals(prev)){decode(prev,parts,decoder,h,count,sink);require(seen.size()<MAX_GROUPS+1&&seen.add(k),"duplicate packed group");parts.clear();bytes=0;prev=k;}
            int len=text.getBytes(StandardCharsets.UTF_8).length;bytes+=len;require(p.equals(Integer.toString(parts.size()))&&len>0&&len<=PART_BYTES&&bytes<=MAX_GROUP_BYTES,"packed part order or bound");parts.add(text);}
        decode(prev,parts,decoder,h,count,sink);require(h.rows==count&&h.finish().equals(logicalSha)&&physicalHash(packed).equals(physicalSha),"packed exact digest");
    }
}

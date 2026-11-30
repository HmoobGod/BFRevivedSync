package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.security.*;
import java.util.*;

/** Exact private APK members, never account data. No alternate version or network source. */
final class CompanionCache {
    private static final int MAGIC=0x42464331;
    static final int LIMIT=1600000;
    private static final Codec PINNED=new Codec(new int[]{199,307330,1236984},new String[]{
        "7b9e5db8b76f513e90a8eaff5fa39712ba1a2486ee02081b33888a36654e5782",
        "fe8f7e8f049c2c3653e16d82a0fc319f60808b9afa3363dadc17454f41e8af27",
        "6862a2da8aac968224ce97ec34c9cd70e082b571b1798ea86ba1b4056fd65f47"});
    static byte[] pack(byte[] v,byte[] u,byte[] i)throws IOException{return PINNED.pack(v,u,i);}
    static CompanionReference restore(byte[] data,CompanionReference.Decoder decoder)throws IOException{return PINNED.restore(data,decoder);}
    static final class Codec {
        private final int[] lengths;private final String[] hashes;
        Codec(int[] lengths,String[] hashes){this.lengths=lengths.clone();this.hashes=hashes.clone();}
        private void verify(byte[] data,int n)throws IOException{
            if(data==null||data.length!=lengths[n])throw new IOException("reference member length");
            try{if(!hashes[n].equals(CompanionReference.hex(MessageDigest.getInstance("SHA-256").digest(data))))throw new IOException("reference member hash");}
            catch(NoSuchAlgorithmException e){throw new IOException("SHA256 unavailable",e);}
        }
        byte[] pack(byte[] v,byte[] u,byte[] i)throws IOException{
            byte[][] members={v,u,i};ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(DataOutputStream out=new DataOutputStream(bytes)){out.writeInt(MAGIC);for(int n=0;n<3;n++){verify(members[n],n);out.writeInt(lengths[n]);out.write(members[n]);}}
            if(bytes.size()>LIMIT)throw new IOException("reference cache limit");return bytes.toByteArray();
        }
        CompanionReference restore(byte[] data,CompanionReference.Decoder decoder)throws IOException{
            if(data==null||data.length>LIMIT)throw new IOException("reference cache size");
            byte[][] members=new byte[3][];
            try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(data))){
                if(in.readInt()!=MAGIC)throw new IOException("reference cache version");
                for(int n=0;n<3;n++){int size=in.readInt();if(size!=lengths[n]||size<1||size>LIMIT)throw new IOException("reference cache member length");members[n]=new byte[size];in.readFully(members[n]);verify(members[n],n);}
                if(in.read()!=-1)throw new IOException("reference cache trailing data");
            }return decoder.decode(members[0],members[1],members[2]);
        }
    }
}

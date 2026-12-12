package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.security.MessageDigest;

/** Exact receipt-bound copy and independent destination readback, no remote writes. */
final class R163ArchiveExport {
    static void requireReadOnly(boolean enabled,String method,byte[] body)throws IOException {
        if(enabled&&(!"GET".equals(method)||body!=null))throw new IOException("Archive transport is read-only");
    }
    interface Destination {
        OutputStream openWrite()throws IOException;
        InputStream openRead()throws IOException;
    }
    static void verify(InputStream in,long bytes,String hash,OutputStream copy)throws IOException {
        AiStageJson.require(in!=null&&bytes>0&&bytes<=R161LedgerArchive.MAX_BYTES&&AiStageJson.validHash(hash),"archive export receipt");
        MessageDigest digest=AiStageJson.sha256();long total=0;byte[] b=new byte[32768];
        for(int n;(n=in.read(b))!=-1;){total+=n;AiStageJson.require(total<=bytes,"archive export extra bytes");digest.update(b,0,n);if(copy!=null)copy.write(b,0,n);}
        AiStageJson.require(total==bytes&&hash.equals(R90Fast.hex(digest.digest())),"archive export digest mismatch");
    }
    static void save(File source,R161LedgerArchive.Receipt receipt,Destination dest)throws IOException {
        save(source,receipt.bytes,receipt.sha256,dest);
    }
    static void save(File source,long bytes,String sha256,Destination dest)throws IOException {
        // Validate before creating/writing the selected destination.
        try(InputStream in=new BufferedInputStream(new FileInputStream(source))){verify(in,bytes,sha256,null);}
        try(InputStream in=new BufferedInputStream(new FileInputStream(source));OutputStream out=dest.openWrite()){
            AiStageJson.require(out!=null,"archive export destination unavailable");verify(in,bytes,sha256,out);out.flush();
        }
        try(InputStream in=dest.openRead()){verify(in,bytes,sha256,null);}
    }
}

package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.security.MessageDigest;

/** Private staging receipt for a user-selected JSON export. The destination
 * is independently reread; this proves copied bytes, not game freshness. */
final class R210VerifiedExport {
    interface Writer { void write(OutputStream out)throws IOException; }
    final File file;
    final long bytes;
    final String sha256;
    final boolean changes;
    private R210VerifiedExport(File file,long bytes,String sha256,boolean changes){
        this.file=file;this.bytes=bytes;this.sha256=sha256;this.changes=changes;
    }
    static R210VerifiedExport stage(File dir,boolean changes,Writer writer)throws IOException{
        File file=File.createTempFile("bf-ai-export-",".json",dir);
        boolean complete=false;
        try{
            MessageDigest hash=AiStageJson.sha256();
            long[] count={0};
            try(FileOutputStream raw=new FileOutputStream(file)){
                OutputStream bounded=new OutputStream(){
                    private void admit(int n)throws IOException{
                        if(n<0||n>AiExport.MAX_BYTES-count[0])throw new IOException("JSON export byte limit");
                    }
                    @Override public void write(int b)throws IOException{admit(1);raw.write(b);hash.update((byte)b);count[0]++;}
                    @Override public void write(byte[] b,int off,int n)throws IOException{
                        admit(n);raw.write(b,off,n);hash.update(b,off,n);count[0]+=n;
                    }
                    @Override public void flush()throws IOException{raw.flush();}
                };
                writer.write(bounded);bounded.flush();raw.getFD().sync();
            }
            String sha=R90Fast.hex(hash.digest());
            try(InputStream in=new BufferedInputStream(new FileInputStream(file))){R163ArchiveExport.verify(in,count[0],sha,null);}
            R210VerifiedExport result=new R210VerifiedExport(file,count[0],sha,changes);
            complete=true;return result;
        }finally{if(!complete)file.delete();}
    }
    void save(R163ArchiveExport.Destination dest)throws IOException{R163ArchiveExport.save(file,bytes,sha256,dest);}
    static R210VerifiedExport reopen(File file,long bytes,String hash)throws IOException{
        try(InputStream in=new BufferedInputStream(new FileInputStream(file))){
            R163ArchiveExport.verify(in,bytes,hash,null);
        }
        return new R210VerifiedExport(file,bytes,hash,false);
    }
    void discard(){file.delete();}
}

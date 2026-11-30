package com.hmoobgod.bfrevivedsync;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.util.Arrays;

/** Separate private no-backup checkpoint; never enumerated as verified inventory. */
final class ProvisionalCheckpointFile {
    private final AtomicFile file;
    ProvisionalCheckpointFile(Context context){file=new AtomicFile(new File(context.getNoBackupFilesDir(),"guided-provisional-v1.bin"));}
    byte[] read()throws IOException{
        if(!file.getBaseFile().exists()&&!new File(file.getBaseFile().getPath()+".bak").exists())return null;
        try(FileInputStream in=file.openRead();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1){if(out.size()+n>GuidedUnitCollection.MAX_CHECKPOINT)throw new IOException("checkpoint limit");out.write(buf,0,n);}return out.toByteArray();
        }
    }
    void write(byte[] bytes)throws IOException{
        if(bytes==null||bytes.length>GuidedUnitCollection.MAX_CHECKPOINT)throw new IOException("checkpoint size");
        FileOutputStream out=file.startWrite();try{out.write(bytes);file.finishWrite(out);}catch(IOException|RuntimeException e){file.failWrite(out);throw e;}
        if(!Arrays.equals(bytes,read()))throw new IOException("checkpoint readback");
    }
    void delete()throws IOException{file.delete();if(read()!=null)throw new IOException("checkpoint deletion unverified");}
}

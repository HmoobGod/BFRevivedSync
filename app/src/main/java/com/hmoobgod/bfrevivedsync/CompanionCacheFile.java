package com.hmoobgod.bfrevivedsync;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.util.Arrays;

/** Independent private no-backup reference cache. All callers use CHECKPOINT_IO. */
final class CompanionCacheFile {
    private final AtomicFile file;
    private final int limit;
    CompanionCacheFile(Context c){this(c,false);}
    CompanionCacheFile(Context c,boolean abilities){limit=abilities?R63AbilityIndex.DETAILS_SIZE:CompanionCache.LIMIT;file=new AtomicFile(new File(c.getNoBackupFilesDir(),abilities?"companion-abilities-v1.bin":"companion-reference-v1.bin"));}
    byte[] read()throws IOException{
        if(!file.getBaseFile().exists()&&!new File(file.getBaseFile().getPath()+".bak").exists())return null;
        try(FileInputStream in=file.openRead();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(n==0||out.size()+n>limit)throw new IOException("reference cache limit");out.write(buf,0,n);}return out.toByteArray();
        }
    }
    void write(byte[] bytes)throws IOException{
        if(bytes==null||bytes.length>limit)throw new IOException("reference cache size");
        FileOutputStream out=file.startWrite();try{out.write(bytes);file.finishWrite(out);}catch(IOException|RuntimeException e){file.failWrite(out);throw e;}
        if(!Arrays.equals(bytes,read()))throw new IOException("reference cache readback");
    }
    void delete()throws IOException{
        file.delete();String path=file.getBaseFile().getPath();
        for(String suffix:new String[]{"",".bak",".new"})if(new File(path+suffix).exists())throw new IOException("reference cache deletion unverified");
    }
}

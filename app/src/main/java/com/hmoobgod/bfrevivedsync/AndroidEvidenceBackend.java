package com.hmoobgod.bfrevivedsync;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import com.hmoobgod.bfrevivedsync.SnapshotMerge.Category;

/** Private, no-backup storage. Use a single EvidenceStore per scope in the app process. */
public final class AndroidEvidenceBackend implements EvidenceStore.Backend {
    private final AtomicFile file;
    public AndroidEvidenceBackend(Context context,String account,Category category) {
        byte[] digest=EvidenceStore.hash(account.getBytes(StandardCharsets.UTF_8));
        StringBuilder key=new StringBuilder(); for(byte b:digest)key.append(String.format(Locale.ROOT,"%02x",b&255));
        file=new AtomicFile(new File(context.getNoBackupFilesDir(),"inventory-"+key+"-"+category.name()+".bin"));
    }
    /** Package-private: caller must validate private storage filename and decoded scope. */
    AndroidEvidenceBackend(File privateFile) { file=new AtomicFile(privateFile); }
    @Override public byte[] read() throws IOException {
        try(FileInputStream in=file.openRead(); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] chunk=new byte[8192]; int n; while((n=in.read(chunk))!=-1){if(out.size()+n>EvidenceStore.LIMIT)throw new IOException("store too large");out.write(chunk,0,n);}return out.toByteArray();
        }catch(FileNotFoundException e){if(!file.getBaseFile().exists()&&!new File(file.getBaseFile()+".bak").exists())return null;throw e;}
    }
    @Override public void replace(byte[] bytes)throws IOException {
        FileOutputStream out=file.startWrite();
        try {out.write(bytes);out.getFD().sync();file.finishWrite(out);} catch(IOException|RuntimeException e){file.failWrite(out);throw e;}
        if(!java.util.Arrays.equals(bytes,read()))throw new IOException("atomic write readback mismatch");
    }
}

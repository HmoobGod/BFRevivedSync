package com.hmoobgod.bfrevivedsync;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.util.Arrays;

/** Separate private no-backup checkpoint; never enumerated as verified inventory. */
final class ProvisionalCheckpointFile {
    private final AtomicFile file;
    private final int limit;
    ProvisionalCheckpointFile(Context context){this(context,false);}
    ProvisionalCheckpointFile(Context context,boolean categories){file=new AtomicFile(new File(context.getNoBackupFilesDir(),categories?"categories-provisional-v1.bin":"guided-provisional-v1.bin"));limit=categories?CategoryDraftArchive.LIMIT:GuidedUnitCollection.MAX_CHECKPOINT;}
    static ProvisionalCheckpointFile projectionReceipt(Context context){return new ProvisionalCheckpointFile(context,"projection-receipt-r91.bin",R91ProjectionReceipt.LIMIT);}
    static ProvisionalCheckpointFile changeJournal(Context context){return new ProvisionalCheckpointFile(context,"change-journal-r191.bin",R191ChangeJournal.LIMIT);}
    static ProvisionalCheckpointFile changeReceipt(Context context){return new ProvisionalCheckpointFile(context,"change-receipt-r192.bin",R192ChangeReceipt.LIMIT);}
    static ProvisionalCheckpointFile bulkIndex(Context context){return new ProvisionalCheckpointFile(context,"bulk-index-r89.bin",R80BulkIndex.CHECKPOINT_LIMIT);}
    static ProvisionalCheckpointFile verifiedRoster(Context context){return new ProvisionalCheckpointFile(context,"verified-roster-v1.bin",R87RosterCache.LIMIT);}
    static ProvisionalCheckpointFile aiStageIntent(Context context,int limit){return new ProvisionalCheckpointFile(context,"ai-stage-foreground-intent-v1.txt",limit);}
    static ProvisionalCheckpointFile aiStageSource(Context context){return new ProvisionalCheckpointFile(context,"ai-stage-foreground-source-v1.bin",R80BulkIndex.CHECKPOINT_LIMIT);}
    static ProvisionalCheckpointFile aiStageReceipt(Context context){return new ProvisionalCheckpointFile(context,"ai-stage-foreground-receipt-v1.txt",64);}
    static ProvisionalCheckpointFile segmentedIntent(Context context){return new ProvisionalCheckpointFile(context,"ai-segmented-intent-v1.txt",AiSegmentedIntent.LIMIT);}
    static ProvisionalCheckpointFile segmentedSource(Context context){return new ProvisionalCheckpointFile(context,"ai-segmented-source-v1.bin",R80BulkIndex.CHECKPOINT_LIMIT);}
    private ProvisionalCheckpointFile(Context context,String name,int max){file=new AtomicFile(new File(context.getNoBackupFilesDir(),name));limit=max;}
    byte[] read()throws IOException{
        if(!file.getBaseFile().exists()&&!new File(file.getBaseFile().getPath()+".bak").exists())return null;
        try (FileInputStream in = file.openRead()) {
            long size = in.getChannel().size();
            if (size > limit) throw new IOException("checkpoint limit");
            byte[] bytes = new byte[(int) size];
            DataInputStream data = new DataInputStream(in);
            data.readFully(bytes);
            if (data.read() != -1) throw new IOException("checkpoint size changed during read");
            return bytes;
        }
    }
    void write(byte[] bytes)throws IOException{
        if(bytes==null||bytes.length>limit)throw new IOException("checkpoint size");
        FileOutputStream out=file.startWrite();try{out.write(bytes);file.finishWrite(out);}catch(IOException|RuntimeException e){file.failWrite(out);throw e;}
        if(!Arrays.equals(bytes,read()))throw new IOException("checkpoint readback");
    }
    void delete()throws IOException{file.delete();if(read()!=null)throw new IOException("checkpoint deletion unverified");}
}

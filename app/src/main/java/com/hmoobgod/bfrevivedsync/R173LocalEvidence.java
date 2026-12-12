package com.hmoobgod.bfrevivedsync;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.*;
import java.util.*;

/** Inspect only known durable writer state under the shared storage lease.
 * Do not open AtomicFile recovery files or retire journals during evidence collection. */
final class R173LocalEvidence {
    static Map<String,Boolean> inspect(Context context,String tracker)throws IOException{
        String name=MainActivity.class.getName(),prefix=context.getPackageName()+".";
        if(name.startsWith(prefix))name=name.substring(prefix.length());
        SharedPreferences settings=context.getSharedPreferences(name,Context.MODE_PRIVATE);
        File dir=context.getNoBackupFilesDir();String[] files=dir.list();if(files==null)throw new IOException("cleanup local directory unavailable");
        Set<String> names=new HashSet<>(Arrays.asList(files));Map<String,Boolean> m=new TreeMap<>();
        m.put("foreground_enabled",settings.getBoolean("foreground_ai_publication",false));
        m.put("background_enabled",AiBackgroundPublication.enabled(context,tracker));
        m.put("background_unfinished",AiBackgroundPublication.unfinished(context));
        m.put("append_receipt",!context.getSharedPreferences("bulk_append_receipts",Context.MODE_PRIVATE).getAll().isEmpty());
        m.put("projection_receipt",names.contains("projection-receipt-r91.bin"));
        m.put("legacy_intent",names.contains("ai-stage-foreground-intent-v1.txt"));
        m.put("legacy_source",names.contains("ai-stage-foreground-source-v1.bin"));
        AiStagedPublisher.Progress journal=AiStageFileJournal.foregroundJournal(context).load();
        m.put("legacy_journal_pending",journal!=null&&journal.pending);
        boolean segmented=false,temp=false,unsettled=false;
        for(String file:names){
            if(file.startsWith("ai-segmented-"))segmented=true;
            if(file.startsWith(".stage-"))temp=true;
            if((file.startsWith("projection-receipt-r91.bin")||file.startsWith("ai-stage-foreground-"))&&(file.endsWith(".bak")||file.endsWith(".new")))unsettled=true;
        }
        m.put("segmented_state",segmented);m.put("stage_temp",temp);m.put("atomic_file_unsettled",unsettled);
        return m;
    }
}

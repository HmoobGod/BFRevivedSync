package com.hmoobgod.bfrevivedsync;

import android.content.Context;
import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.nio.charset.StandardCharsets;
import com.hmoobgod.bfrevivedsync.SnapshotMerge.Category;

/** Only inspect the app's existing private, checksummed journals; never shared files.
 * All callers must hold the app-process single-writer lease. */
public final class AndroidSavedInventory implements SyncCoordinator.Stores {
    private static final Pattern NAME=Pattern.compile("inventory-([0-9a-f]{64})-(UNITS|SPHERES|ITEMS|SQUADS|ACCOUNT)\\.bin(?:\\.bak|\\.new)?");
    private final Context context;
    public AndroidSavedInventory(Context context){this.context=context.getApplicationContext();}
    @Override public HistoryBackend open(String account,Category category){return new HistoryBackend(new AndroidEvidenceBackend(context,account,category));}
    static String scopeHash(String account){
        StringBuilder b=new StringBuilder();for(byte x:EvidenceStore.hash(account.getBytes(StandardCharsets.UTF_8)))b.append(String.format(Locale.ROOT,"%02x",x&255));return b.toString();
    }
    public static final class Account {
        final String key; public final String fingerprint; public final int snapshots;
        Account(String key,int snapshots){this.key=key;this.fingerprint=scopeHash(key);this.snapshots=snapshots;}
    }
    public List<Account> accounts()throws IOException{
        File dir=context.getNoBackupFilesDir();File[] files=dir.listFiles();
        if(files==null)throw new IOException("Private inventory directory unavailable");
        Set<String> names=new TreeSet<>();Map<String,Integer> counts=new TreeMap<>();
        for(File f:files){Matcher m=NAME.matcher(f.getName());if(m.matches())names.add("inventory-"+m.group(1)+"-"+m.group(2)+".bin");}
        for(String name:names){
            Matcher m=NAME.matcher(name);if(!m.matches())throw new IOException("Invalid storage name");
            File file=new File(dir,name);
            HistoryBackend h=new HistoryBackend(new AndroidEvidenceBackend(file));
            List<EvidenceStore.State> states=h.history();if(states.isEmpty())continue;
            EvidenceStore.State first=states.get(0);String key=first.snapshot.accountKey;Category category=Category.valueOf(m.group(2));
            if(!scopeHash(key).equals(m.group(1)))throw new IOException("Saved account fingerprint mismatch");
            for(EvidenceStore.State state:states)if(!key.equals(state.snapshot.accountKey)||category!=state.snapshot.category)throw new IOException("Saved category mismatch");
            counts.put(key,counts.getOrDefault(key,0)+states.size());
        }
        List<Account> result=new ArrayList<>();for(Map.Entry<String,Integer> e:counts.entrySet())result.add(new Account(e.getKey(),e.getValue()));
        result.sort(Comparator.comparing(a->a.fingerprint));return Collections.unmodifiableList(result);
    }
}

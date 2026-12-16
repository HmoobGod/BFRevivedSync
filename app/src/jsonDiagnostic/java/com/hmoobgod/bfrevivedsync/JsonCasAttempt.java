package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.Collection;

/** One explicit disposable attempt per installation. No production authority. */
final class JsonCasAttempt implements JsonDriveReadTransport.Guard {
    static final String CONFIRM="CREATE DISPOSABLE FIXTURE";
    interface Store {
        boolean spent() throws IOException;
        void reserve() throws IOException;
        void saveReceipt(String receipt) throws IOException;
    }
    private static final Object LOCK=new Object();
    private volatile boolean canceled;
    private boolean claimed;
    void cancel(){canceled=true;}
    public void check()throws IOException{if(canceled)throw new IOException("Canceled");}
    void claim(Store store,String confirmation,Collection<String> scopes,boolean unresolved,String token,String picked)throws IOException {
        check();
        if(store==null||!CONFIRM.equals(confirmation)||unresolved||scopes==null||scopes.size()!=1||!scopes.contains(TrackerGrant.SCOPE)
            ||token==null||token.length()>16384||!token.matches("[\\x21-\\x7E]+")||(picked!=null&&!picked.isEmpty()))
            throw new IOException("Explicit confirmation and exact completed grant required");
        synchronized(LOCK){
            check();
            if(claimed||store.spent())throw new IOException("Attempt already reserved");
            // Durable reservation before any network request; never auto-clear it.
            store.reserve();claimed=true;check();
        }
    }
    static String receipt(JsonDisposableCas.Receipt r) {
        if(r==null)return "NOT_RUN_OR_INTERRUPTED; no acceptance; review reserved attempt";
        String hash=r.finalSha256!=null&&r.finalSha256.matches("[0-9a-f]{64}")?r.finalSha256:"unavailable";
        return "Disposable CAS "+(r.passed?"PASS":"NOT_ACCEPTED")+"\nStage: "+r.stage+"\nRequests: "+r.requests
            +"\nHTTP create/metadata/initial/valid/updated/stale/final: "+r.create+"/"+r.metadata+"/"+r.initial+"/"+r.valid+"/"+r.updated+"/"+r.stale+"/"+r.last
            +"\nFinal SHA-256: "+hash+"\nSynthetic fixture only. No production authorization. No automatic retry or deletion.";
    }
}

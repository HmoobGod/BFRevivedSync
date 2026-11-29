package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.util.*;

/** Wrap one atomic backend. Current state and prior states commit together.
 * Legacy R04 bytes remain readable. No silent pruning: a full journal rejects the write. */
public final class HistoryBackend implements EvidenceStore.Backend {
    private static final int MAGIC=0x42464831;
    private final EvidenceStore.Backend storage;
    public HistoryBackend(EvidenceStore.Backend storage) { this.storage=Objects.requireNonNull(storage); }
    @Override public synchronized byte[] read() throws IOException {
        List<byte[]> all=readAll(); return all.isEmpty()?null:all.get(all.size()-1).clone();
    }
    public synchronized List<EvidenceStore.State> history() throws IOException {
        List<EvidenceStore.State> states=new ArrayList<>();
        for(byte[] b:readAll())states.add(EvidenceStore.decode(b));
        return Collections.unmodifiableList(states);
    }
    @Override public synchronized void replace(byte[] bytes) throws IOException {
        EvidenceStore.State next=EvidenceStore.decode(bytes);
        List<byte[]> all=readAll();
        if(!all.isEmpty()) validateNext(EvidenceStore.decode(all.get(all.size()-1)),next);
        all.add(bytes.clone());
        long size=8+32L; for(byte[] b:all)size+=4L+b.length;
        if(size>EvidenceStore.LIMIT)throw new IOException("History storage full; export/archive required before further sync");
        ByteArrayOutputStream buffer=new ByteArrayOutputStream((int)size);
        DataOutputStream out=new DataOutputStream(buffer);
        out.writeInt(MAGIC);out.writeInt(all.size());
        for(byte[] b:all){out.writeInt(b.length);out.write(b);}
        out.flush();out.write(EvidenceStore.hash(buffer.toByteArray()));out.flush();
        storage.replace(buffer.toByteArray());
    }
    private static void validateNext(EvidenceStore.State prev,EvidenceStore.State next)throws IOException {
        if(!prev.snapshot.accountKey.equals(next.snapshot.accountKey)||prev.snapshot.category!=next.snapshot.category||next.snapshot.observedAt<=prev.snapshot.observedAt)
            throw new IOException("History scope or ordering mismatch");
    }
    private List<byte[]> readAll() throws IOException {
        byte[] data=storage.read();List<byte[]> all=new ArrayList<>();if(data==null)return all;
        if(data.length<36||data.length>EvidenceStore.LIMIT)throw new IOException("Invalid history size");
        DataInputStream header=new DataInputStream(new ByteArrayInputStream(data));
        if(header.readInt()!=MAGIC){EvidenceStore.decode(data);all.add(data);return all;}
        byte[] payload=Arrays.copyOf(data,data.length-32);
        if(!java.security.MessageDigest.isEqual(EvidenceStore.hash(payload),Arrays.copyOfRange(data,data.length-32,data.length)))throw new IOException("History checksum mismatch");
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(payload));in.readInt();int n=in.readInt();
        if(n<1||n>100000||n>in.available()/40)throw new IOException("Invalid history count");
        EvidenceStore.State previous=null;
        for(int i=0;i<n;i++){
            int len=in.readInt();if(len<36||len>in.available())throw new IOException("Invalid history entry");
            byte[] b=new byte[len];in.readFully(b);EvidenceStore.State next=EvidenceStore.decode(b);
            if(previous!=null)validateNext(previous,next);previous=next;all.add(b);
        }
        if(in.available()!=0)throw new IOException("Trailing history bytes");return all;
    }
}

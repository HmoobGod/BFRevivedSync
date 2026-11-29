package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.security.*;
import java.util.*;
import com.hmoobgod.bfrevivedsync.SnapshotMerge.*;

/** One account/category, one writer. Backend must atomically replace bytes or throw. */
public final class EvidenceStore {
    public interface Backend { byte[] read() throws IOException; void replace(byte[] bytes) throws IOException; }
    public static final int LIMIT = 16 * 1024 * 1024;
    public static final class Field {
        public final long at; public final String source;
        Field(long at, String source) { this.at=at; this.source=source; }
    }
    public static final class State {
        public final Snapshot snapshot;
        public final Map<String,Long> lastSeen;
        public final Map<String,Map<String,Field>> evidence;
        State(Snapshot snapshot, Map<String,Long> seen, Map<String,Map<String,Field>> evidence) {
            this.snapshot=snapshot; this.lastSeen=Collections.unmodifiableMap(new TreeMap<>(seen));
            Map<String,Map<String,Field>> copy=new TreeMap<>();
            for (Map.Entry<String,Map<String,Field>> e:evidence.entrySet())
                copy.put(e.getKey(),Collections.unmodifiableMap(new TreeMap<>(e.getValue())));
            this.evidence=Collections.unmodifiableMap(copy);
        }
    }
    private final Backend backend; private final String account; private final Category category;
    public EvidenceStore(Backend backend,String account,Category category) {
        this.backend=Objects.requireNonNull(backend); this.account=Objects.requireNonNull(account);
        this.category=Objects.requireNonNull(category); if(account.trim().isEmpty()) throw new IllegalArgumentException("account");
    }
    private void scope(Snapshot s) { if(!account.equals(s.accountKey)||category!=s.category) throw new IllegalArgumentException("scope mismatch"); }
    public synchronized State load() throws IOException {
        byte[] bytes=backend.read(); if(bytes==null)return null;
        State s=decode(bytes); try {scope(s.snapshot);} catch(IllegalArgumentException e){throw new IOException("stored scope mismatch",e);} return s;
    }
    public synchronized Result accept(Snapshot incoming,String source) throws IOException {
        scope(incoming); if(source==null||source.trim().isEmpty()||source.length()>128)throw new IllegalArgumentException("source");
        State previous=load(); Result merged=SnapshotMerge.merge(previous==null?null:previous.snapshot,incoming);
        Map<String,Long> seen=new TreeMap<>(); Map<String,Map<String,Field>> evidence=new TreeMap<>();
        for(SnapshotMerge.Record row:merged.state.records.values()) {
            SnapshotMerge.Record observed=incoming.records.get(row.id);
            Map<String,Field> fields=new TreeMap<>();
            if(previous!=null && previous.evidence.containsKey(row.id)) fields.putAll(previous.evidence.get(row.id));
            if(observed!=null) for(String key:observed.fields.keySet()) fields.put(key,new Field(incoming.observedAt,source));
            seen.put(row.id, observed!=null?incoming.observedAt:previous.lastSeen.get(row.id));
            evidence.put(row.id,fields);
        }
        byte[] encoded=encode(new State(merged.state,seen,evidence)); backend.replace(encoded); return merged;
    }
    static byte[] hash(byte[] bytes) { try{return MessageDigest.getInstance("SHA-256").digest(bytes);}catch(NoSuchAlgorithmException e){throw new AssertionError(e);} }
    static byte[] encode(State s) throws IOException {
        ByteArrayOutputStream buffer=new ByteArrayOutputStream(); DataOutputStream out=new DataOutputStream(buffer);
        out.writeInt(0x42465331); out.writeUTF(s.snapshot.accountKey); out.writeUTF(s.snapshot.category.name());
        out.writeLong(s.snapshot.observedAt); out.writeUTF(s.snapshot.coverage.name()); if(s.snapshot.records.size()>100000)throw new IOException("too many records"); out.writeInt(s.snapshot.records.size());
        for(SnapshotMerge.Record row:s.snapshot.records.values()) {
            out.writeUTF(row.id); out.writeLong(s.lastSeen.get(row.id)); if(row.fields.size()>1024)throw new IOException("too many fields"); out.writeInt(row.fields.size());
            for(Map.Entry<String,String> e:row.fields.entrySet()) {
                Field f=s.evidence.get(row.id).get(e.getKey()); out.writeUTF(e.getKey()); out.writeUTF(e.getValue()); out.writeLong(f.at); out.writeUTF(f.source);
                if(buffer.size()>LIMIT-32)throw new IOException("store too large");
            }
            if(buffer.size()>LIMIT-32)throw new IOException("store too large");
        }
        out.flush(); byte[] payload=buffer.toByteArray(); if(payload.length>LIMIT-32)throw new IOException("store too large");
        out.write(hash(payload)); out.flush(); return buffer.toByteArray();
    }
    static State decode(byte[] bytes) throws IOException {
        if(bytes.length<36||bytes.length>LIMIT)throw new IOException("invalid size");
        byte[] payload=Arrays.copyOf(bytes,bytes.length-32);
        if(!MessageDigest.isEqual(hash(payload),Arrays.copyOfRange(bytes,bytes.length-32,bytes.length)))throw new IOException("checksum mismatch");
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(payload));
        try {
            if(in.readInt()!=0x42465331)throw new IOException("unknown schema");
            String account=in.readUTF(); Category category=Category.valueOf(in.readUTF()); long time=in.readLong(); Coverage coverage=Coverage.valueOf(in.readUTF());
            int n=count(in,100000); List<SnapshotMerge.Record> records=new ArrayList<>(); Map<String,Long> seen=new TreeMap<>(); Map<String,Map<String,Field>> evidence=new TreeMap<>();
            for(int i=0;i<n;i++) {
                String id=in.readUTF(); long at=in.readLong(); if(at<0||at>time||seen.put(id,at)!=null)throw new IOException("invalid membership");
                int m=count(in,1024); Map<String,String> fields=new TreeMap<>(); Map<String,Field> meta=new TreeMap<>();
                for(int j=0;j<m;j++) {
                    String key=in.readUTF(), value=in.readUTF(); long fieldAt=in.readLong(); String source=in.readUTF();
                    if(fieldAt<0||fieldAt>at||source.trim().isEmpty()||source.length()>128||fields.put(key,value)!=null)throw new IOException("invalid field");
                    meta.put(key,new Field(fieldAt,source));
                }
                records.add(new SnapshotMerge.Record(id,fields)); evidence.put(id,meta);
            }
            if(in.available()!=0)throw new IOException("trailing bytes");
            return new State(new Snapshot(account,category,time,coverage,records),seen,evidence);
        } catch(IllegalArgumentException e){throw new IOException("invalid store",e);}
    }
    private static int count(DataInputStream in,int max)throws IOException {int n=in.readInt();if(n<0||n>max)throw new IOException("invalid count");return n;}
}

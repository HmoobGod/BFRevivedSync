package com.hmoobgod.bfrevivedsync;

import java.util.*;
import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** In-memory route observations only. Never an account or copy identity or a SyncCoordinator source. */
public final class GuidedUnitCollection {
    public static final List<String> CORE=Collections.unmodifiableList(Arrays.asList("hp","atk","def","rec","cost","level"));
    private final String listPath;
    private final Map<String,String> entries;
    private final Map<String,Map<String,String>> observed=new LinkedHashMap<>();
    private final Map<String,Long> observedAt=new LinkedHashMap<>();
    private int restored=0;
    private final Set<String> failed=new HashSet<>();
    private boolean active=true, changed=false;
    private int comparisons=0;
    private boolean comparedAfterCapture;
    public GuidedUnitCollection(String listPath,List<String> paths,List<String> labels){
        if(!validListPath(listPath))throw new IllegalArgumentException("list path");
        this.listPath=listPath;entries=manifest(listPath,paths,labels);
    }
    static boolean validListPath(String path){return path!=null&&path.matches("/my-summoner/[A-Za-z0-9_./-]{0,512}")&&!path.contains("//")&&!Arrays.asList(path.split("/",-1)).contains(".")&&!Arrays.asList(path.split("/",-1)).contains("..");}
    private static Map<String,String> manifest(String list,List<String> paths,List<String> labels){
        if(paths==null||labels==null||paths.isEmpty()||paths.size()>2500||paths.size()!=labels.size())throw new IllegalArgumentException("manifest size");
        Map<String,String> result=new LinkedHashMap<>();int total=0;
        for(int i=0;i<paths.size();i++){
            String path=paths.get(i),label=labels.get(i);
            if(!validListPath(path)||path.equals("/my-summoner/")||path.equals(list)||label==null||label.trim().isEmpty()||label.length()>512||result.containsKey(path))throw new IllegalArgumentException("manifest entry");
            total+=label.length();if(total>250000)throw new IllegalArgumentException("manifest text");result.put(path,label);
        }return Collections.unmodifiableMap(result);
    }
    public boolean isList(String path){return listPath.equals(path);}
    public boolean isKnown(String path){return entries.containsKey(path);}
    public boolean active(){return active;}
    public boolean changed(){return changed;}
    public int size(){return entries.size();}
    public int captured(){return observed.size();}
    public int failed(){return failed.size();}
    public int comparisons(){return comparisons;}
    public boolean needs(String path){return active&&isKnown(path)&&!observed.containsKey(path);}
    public void invalidate(){changed=true;active=false;}
    public void cancel(){active=false;observed.clear();observedAt.clear();failed.clear();}
    public boolean compare(String path,List<String> paths,List<String> labels){
        if(!active)return false;
        if(!isList(path)||!entries.equals(manifest(path,paths,labels))){changed=true;active=false;return false;}
        comparisons++;comparedAfterCapture=true;return true;
    }
    public void fail(String path){if(needs(path))failed.add(path);}
    public boolean accept(String path,Map<String,String> fields){
        if(!needs(path)||!validFields(fields))return false;
        observed.put(path,Collections.unmodifiableMap(new LinkedHashMap<>(fields)));observedAt.put(path,System.currentTimeMillis());failed.remove(path);comparedAfterCapture=false;return true;
    }
    private static boolean validFields(Map<String,String> fields){
        if(fields==null||!fields.keySet().equals(new HashSet<>(CORE)))return false;
        for(String key:CORE){String v=fields.get(key);String grammar=key.equals("level")?"(?i:MAX|[0-9]{1,4})":"(?:[0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12})";if(v==null||!v.matches(grammar))return false;}
        return true;
    }
    // Checkpoints contain only digests, numeric observations and timestamps, never raw paths/labels.
    public static final int MAX_CHECKPOINT=1024*1024;
    private static byte[] digest(byte[] data){try{return MessageDigest.getInstance("SHA-256").digest(data);}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static String hex(byte[] data){StringBuilder b=new StringBuilder();for(byte v:data)b.append(String.format(Locale.ROOT,"%02x",v&255));return b.toString();}
    private static String routeDigest(String route){return hex(digest(("bf-route-v1:"+route).getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
    private byte[] manifestDigest() throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(bytes)){
            out.writeUTF("bf-provisional-manifest-v1");out.writeUTF(listPath);out.writeInt(entries.size());
            for(Map.Entry<String,String> e:new TreeMap<>(entries).entrySet()){out.writeUTF(e.getKey());out.writeUTF(e.getValue());}
        }return digest(bytes.toByteArray());
    }
    public byte[] checkpoint() throws IOException{
        if(!active)throw new IOException("inactive collection");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(bytes)){
            out.writeInt(0x42465031);out.write(manifestDigest());out.writeInt(observed.size());
            for(Map.Entry<String,Map<String,String>> e:observed.entrySet()){
                out.writeUTF(routeDigest(e.getKey()));out.writeLong(observedAt.get(e.getKey()));
                for(String k:CORE)out.writeUTF(e.getValue().get(k));
            }
        }
        byte[] body=bytes.toByteArray();bytes.write(digest(body));byte[] result=bytes.toByteArray();
        if(result.length>MAX_CHECKPOINT)throw new IOException("checkpoint size");return result;
    }
    /** Fresh manifest + explicit owner confirmation required by caller. All-or-nothing restore. */
    public int restore(byte[] bytes) throws IOException{
        if(!active||!observed.isEmpty()||bytes==null||bytes.length<72||bytes.length>MAX_CHECKPOINT)throw new IOException("checkpoint admission");
        byte[] body=Arrays.copyOf(bytes,bytes.length-32);
        if(!MessageDigest.isEqual(digest(body),Arrays.copyOfRange(bytes,body.length,bytes.length)))throw new IOException("checkpoint checksum");
        Map<String,String> lookup=new HashMap<>();for(String path:entries.keySet())if(lookup.put(routeDigest(path),path)!=null)throw new IOException("route collision");
        Map<String,Map<String,String>> staged=new LinkedHashMap<>();Map<String,Long> times=new LinkedHashMap<>();
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(body))){
            if(in.readInt()!=0x42465031)throw new IOException("checkpoint version");byte[] scope=new byte[32];in.readFully(scope);
            if(!MessageDigest.isEqual(scope,manifestDigest()))throw new IOException("manifest mismatch");
            int count=in.readInt();if(count<0||count>entries.size())throw new IOException("record count");
            for(int i=0;i<count;i++){
                String path=lookup.get(in.readUTF());long at=in.readLong();
                if(path==null||staged.containsKey(path)||at<=0)throw new IOException("record identity/time");
                Map<String,String> fields=new LinkedHashMap<>();for(String k:CORE)fields.put(k,in.readUTF());
                if(!validFields(fields))throw new IOException("invalid fields");
                staged.put(path,Collections.unmodifiableMap(fields));times.put(path,at);
            }
            if(in.read()!=-1)throw new IOException("trailing data");
        }
        observed.putAll(staged);observedAt.putAll(times);restored=staged.size();comparedAfterCapture=false;return restored;
    }
    /** Snapshot-local observations, not a verified account, membership or copy record.
     * Caller rechecks the current rendered list before requesting export. */
    public ProvisionalUnitSnapshot provisionalSnapshot() throws IOException {
        if(!active||!comparedAfterCapture||observed.isEmpty())throw new IOException("fresh matching list and captured details required");
        List<ProvisionalUnitSnapshot.Entry> entriesForExport=new ArrayList<>();
        for(String path:new TreeSet<>(observed.keySet())){
            entriesForExport.add(new ProvisionalUnitSnapshot.Entry(entries.get(path),observedAt.get(path),observed.get(path)));
        }
        return ProvisionalUnitSnapshot.create(manifestDigest(),entriesForExport);
    }
    public int restored(){return restored;}
    /** Owner-triggered navigation only; fresh manifest comparison is required by caller. */
    public String nextPath(){
        if(!active)return null;
        for(String path:entries.keySet())if(needs(path)&&!failed.contains(path))return path;
        for(String path:entries.keySet())if(needs(path))return path;
        return null;
    }
    public String listPath(){return active?listPath:null;}
    public String summary(){return "Guided unit collection R15\nCandidate routes: "+size()+"\nCaptured details: "+captured()+"\nUncaptured routes with errors: "+failed()+"\nMatching list comparisons: "+comparisons()+"\nRestored provisional details: "+restored+"\nCollection: "+(changed?"list changed; stopped":active?"active":"stopped")+"\nRoute identifiers are provisional. No verified inventory saved or uploaded.";}
    public String preview(){StringBuilder out=new StringBuilder();int i=0;for(Map.Entry<String,String> row:entries.entrySet()){
        out.append(++i).append(". ").append(row.getValue());Map<String,String> fields=observed.get(row.getKey());
        if(fields!=null){out.append("\n  Observed at: ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z",Locale.ROOT).format(new Date(observedAt.get(row.getKey()))));for(String k:CORE)out.append("\n  ").append(k).append(": ").append(fields.get(k));}else out.append(failed.contains(row.getKey())?" — retry opening":" — not captured");out.append("\n\n");
    }return out.toString();}
}

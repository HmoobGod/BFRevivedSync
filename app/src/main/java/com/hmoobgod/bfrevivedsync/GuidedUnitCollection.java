package com.hmoobgod.bfrevivedsync;

import java.util.*;
import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** In-memory route observations only. Never an account or copy identity or a SyncCoordinator source. */
public final class GuidedUnitCollection {
    public static final List<String> CORE=Collections.unmodifiableList(Arrays.asList("hp","atk","def","rec","cost","level"));
    public static final List<String> OPTIONAL=Collections.unmodifiableList(Arrays.asList("type","rarity","hp_imps","atk_imps","def_imps","rec_imps","sp_spent","sp_capacity","bb_level","sbb_level","catalog_unit_id","squad_assignments","equipped_sphere_names"));
    private final String listPath;
    private final Map<String,String> entries;
    private final Map<String,Map<String,String>> observed=new LinkedHashMap<>();
    private final Map<String,Long> observedAt=new LinkedHashMap<>();
    private int restored=0;
    private final Set<String> failed=new HashSet<>();
    private boolean active=true, changed=false;
    private int comparisons=0;
    private boolean comparedAfterCapture;
    private boolean windowPaused, exactWindow=true;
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
    public boolean needs(String path){return active&&exactWindow&&isKnown(path)&&!observed.containsKey(path);}
    public void invalidate(){changed=true;active=false;windowPaused=false;exactWindow=false;comparedAfterCapture=false;}
    public void cancel(){invalidate();observed.clear();observedAt.clear();failed.clear();}
    /** A changed viewport must not destroy the private observations or admit new routes. */
    public void pauseRenderedWindow(){
        if(!active&&!windowPaused)return;
        active=false;changed=true;windowPaused=true;exactWindow=false;comparedAfterCapture=false;
    }
    public boolean windowPaused(){return windowPaused;}
    public boolean exactWindow(){return active&&exactWindow;}
    /** Recheck the same list. Exact match resumes capture. A matching changed window
     * permits export ONLY when every previously captured route is still present,
     * all shared labels agree, and at least one detail was captured. No new routes
     * are admitted; the original manifest, snapshot IDs and checkpoint bytes stay unchanged. */
    public boolean recheckRenderedWindow(String path,List<String> paths,List<String> labels){
        if(!active&&!windowPaused)return false;
        if(!isList(path)){pauseRenderedWindow();return false;}
        final Map<String,String> rendered;
        try{rendered=manifest(path,paths,labels);}catch(IllegalArgumentException e){pauseRenderedWindow();return false;}
        boolean exact=entries.equals(rendered);
        if(!exact){
            if(observed.isEmpty()||!rendered.keySet().containsAll(observed.keySet())){pauseRenderedWindow();return false;}
            for(Map.Entry<String,String> e:rendered.entrySet())if(entries.containsKey(e.getKey())&&!entries.get(e.getKey()).equals(e.getValue())){pauseRenderedWindow();return false;}
        }
        active=true;changed=false;windowPaused=false;exactWindow=exact;comparisons++;comparedAfterCapture=true;return true;
    }
    public boolean compare(String path,List<String> paths,List<String> labels){
        if(!active)return false;
        if(!isList(path)||!entries.equals(manifest(path,paths,labels))){invalidate();return false;}
        exactWindow=true;comparisons++;comparedAfterCapture=true;return true;
    }
    public void fail(String path){if(needs(path))failed.add(path);}
    public boolean accept(String path,Map<String,String> fields){
        if(!needs(path)||!validFields(fields))return false;
        observed.put(path,Collections.unmodifiableMap(new LinkedHashMap<>(fields)));observedAt.put(path,System.currentTimeMillis());failed.remove(path);comparedAfterCapture=false;return true;
    }
    static boolean validFields(Map<String,String> fields){
        if(fields==null||!fields.keySet().containsAll(CORE))return false;
        for(String key:fields.keySet())if(!validField(key,fields.get(key)))return false;
        if(fields.containsKey("sp_spent")!=fields.containsKey("sp_capacity")||fields.containsKey("type")!=fields.containsKey("rarity"))return false;
        return !fields.containsKey("sp_spent")||Integer.parseInt(fields.get("sp_spent"))<=Integer.parseInt(fields.get("sp_capacity"));
    }
    static boolean validField(String key,String value){
        if(value==null)return false;
        if(key.equals("equipped_sphere_names")){
            String[] names=value.split("; ",-1);if(names.length<1||names.length>2)return false;
            for(String name:names)if(name.length()>120||!PublicItemCatalog.label(name)||!name.matches("(?s).*\\p{L}.*")||name.contains(";"))return false;
            return true;
        }
        if(value.length()>160)return false;
        String grammar;
        if(key.equals("level"))grammar="(?i:MAX|[0-9]{1,4})";
        else if(key.equals("type"))grammar="(?:Anima|Breaker|Guardian|Oracle|Lord|Rex|Alpha)";
        else if(key.equals("rarity"))grammar="(?:Omni(?:\\+[0-9]{1,2})?|[1-8][★☆])";
        else if(key.equals("sp_spent")||key.equals("sp_capacity"))grammar="[0-9]{1,4}";
        else if(key.equals("bb_level")||key.equals("sbb_level"))grammar="[0-9]{1,3}";
        else if(key.equals("catalog_unit_id"))grammar="[0-9]{1,10}";
        else if(key.equals("squad_assignments"))grammar="(?:Raid squad|Squad) [1-9][0-9]?(?:; (?:Raid squad|Squad) [1-9][0-9]?){0,9}";
        else if(CORE.contains(key)||OPTIONAL.contains(key)&&key.endsWith("_imps"))grammar="(?:[0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12})";
        else return false;
        return value.matches(grammar);
    }
    static List<String> fieldKeys(Map<String,String> fields){List<String> keys=new ArrayList<>(CORE);for(String k:OPTIONAL)if(fields.containsKey(k))keys.add(k);return keys;}
    static void writeOptional(DataOutputStream out,Map<String,String> fields)throws IOException{
        int mask=0;for(int i=0;i<OPTIONAL.size();i++)if(fields.containsKey(OPTIONAL.get(i)))mask|=1<<i;
        out.writeInt(mask);for(int i=0;i<OPTIONAL.size();i++)if((mask&(1<<i))!=0)out.writeUTF(fields.get(OPTIONAL.get(i)));
    }
    static void readOptional(DataInputStream in,Map<String,String> fields)throws IOException{
        int mask=in.readInt();if((mask>>>OPTIONAL.size())!=0)throw new IOException("unknown fields");
        for(int i=0;i<OPTIONAL.size();i++)if((mask&(1<<i))!=0)fields.put(OPTIONAL.get(i),in.readUTF());
    }
    // Version 1 remains byte-compatible for core-only checkpoints.
    public static final int MAX_CHECKPOINT=2*1024*1024;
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
        boolean extended=false;for(Map<String,String> f:observed.values())if(f.size()>CORE.size())extended=true;
        try(DataOutputStream out=new DataOutputStream(bytes)){
            out.writeInt(extended?0x42465032:0x42465031);out.write(manifestDigest());out.writeInt(observed.size());
            for(Map.Entry<String,Map<String,String>> e:observed.entrySet()){
                out.writeUTF(routeDigest(e.getKey()));out.writeLong(observedAt.get(e.getKey()));
                for(String k:CORE)out.writeUTF(e.getValue().get(k));
                if(extended)writeOptional(out,e.getValue());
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
            int version=in.readInt();if(version!=0x42465031&&version!=0x42465032)throw new IOException("checkpoint version");byte[] scope=new byte[32];in.readFully(scope);
            if(!MessageDigest.isEqual(scope,manifestDigest()))throw new IOException("manifest mismatch");
            int count=in.readInt();if(count<0||count>entries.size())throw new IOException("record count");
            for(int i=0;i<count;i++){
                String path=lookup.get(in.readUTF());long at=in.readLong();
                if(path==null||staged.containsKey(path)||at<=0)throw new IOException("record identity/time");
                Map<String,String> fields=new LinkedHashMap<>();for(String k:CORE)fields.put(k,in.readUTF());
                if(version==0x42465032)readOptional(in,fields);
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
    public int optionalObservations(){int n=0;for(Map<String,String> f:observed.values())n+=f.size()-CORE.size();return n;}
    /** Owner-triggered navigation only; fresh manifest comparison is required by caller. */
    public String nextPath(){
        if(!exactWindow())return null;
        for(String path:entries.keySet())if(needs(path)&&!failed.contains(path))return path;
        for(String path:entries.keySet())if(needs(path))return path;
        return null;
    }
    public String listPath(){return active?listPath:null;}
    public String summary(){return "Guided unit collection R18\nCandidate routes: "+size()+"\nCaptured details: "+captured()+"\nOptional field observations: "+optionalObservations()+"\nUncaptured routes with errors: "+failed()+"\nMatching list comparisons: "+comparisons()+"\nRestored provisional details: "+restored+"\nCollection: "+(windowPaused?"paused; saved observations retained":active?(exactWindow?"active":"matching captured subset; export only"):"stopped")+"\nRoute identifiers are provisional. No verified inventory saved or uploaded.";}
    public String preview(){StringBuilder out=new StringBuilder();int i=0;for(Map.Entry<String,String> row:entries.entrySet()){
        out.append(++i).append(". ").append(row.getValue());Map<String,String> fields=observed.get(row.getKey());
        if(fields!=null){out.append("\n  Observed at: ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z",Locale.ROOT).format(new Date(observedAt.get(row.getKey()))));for(String k:fieldKeys(fields))out.append("\n  ").append(k).append(": ").append(fields.get(k));}else out.append(failed.contains(row.getKey())?" — retry opening":" — not captured");out.append("\n\n");
    }return out.toString();}
}

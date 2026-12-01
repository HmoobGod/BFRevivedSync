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
    // V3: durable union of overlapping rendered windows. Keys are local route digests,
    // never verified copy IDs. Only the current window may supply navigable paths.
    private Map<String,String> currentWindow;
    private Map<String,WindowRecord> ledger;
    public static final int MAX_CANDIDATES=5000;
    private static final class WindowRecord {
        final String label; final Map<String,String> fields; final long at, listAt, identityAt;
        final ListIdentity identity;
        WindowRecord(String label,Map<String,String> fields,long at){this(label,fields,at,0,null,0);}
        WindowRecord(String label,Map<String,String> fields,long at,long listAt,ListIdentity identity,long identityAt){
            this.label=label;this.fields=fields;this.at=at;this.listAt=listAt;this.identity=identity;this.identityAt=identityAt;
        }
    }
    /** Catalog candidate, never an owned-copy identity. Exact visible link or exact private reference match. */
    public static final class ListIdentity {
        final String id,name,source;
        public ListIdentity(String id,String name,String source){
            if(!PublicItemCatalog.id(id)||name==null||(!name.isEmpty()&&!PublicItemCatalog.label(name))||
               !("VISIBLE_PUBLIC_UNIT_LINK".equals(source)||"VISIBLE_ALT_EXACT_COMPANION".equals(source))||
               ("VISIBLE_ALT_EXACT_COMPANION".equals(source)&&name.isEmpty()))throw new IllegalArgumentException("list identity");
            this.id=id;this.name=name;this.source=source;
        }
        boolean agrees(ListIdentity other){return id.equals(other.id)&&(name.isEmpty()||other.name.isEmpty()||name.equals(other.name));}
        @Override public boolean equals(Object o){if(!(o instanceof ListIdentity))return false;ListIdentity i=(ListIdentity)o;return id.equals(i.id)&&name.equals(i.name)&&source.equals(i.source);}
        @Override public int hashCode(){return Objects.hash(id,name,source);}
    }
    public int listObservations(){int n=0;if(ledger!=null)for(WindowRecord r:ledger.values())if(r.listAt>0)n++;return n;}
    public int namedListObservations(){int n=0;if(ledger!=null)for(WindowRecord r:ledger.values())if(r.identity!=null&&!r.identity.name.isEmpty())n++;return n;}
    public boolean hasPublishableObservations(){return captured()>0||listObservations()>0;}
    /** Resolve only one explicit public catalog link or one exact private catalog match.
     * Ambiguous row evidence, conflicting links or names are omitted, not guessed. */
    public static ListIdentity resolveListIdentity(String publicId,List<String> alts,boolean ambiguous,CompanionReference reference){
        if(ambiguous||publicId==null||alts==null||alts.size()>8||(!publicId.isEmpty()&&!PublicItemCatalog.id(publicId)))return null;
        Set<String> matches=new HashSet<>();
        for(String label:alts){
            if(!PublicItemCatalog.label(label))continue;
            String id=reference==null?null:reference.unitIdForExactName(label);
            if(id!=null)matches.add(id);
        }
        if(matches.size()>1)return null;
        String exact=matches.isEmpty()?null:matches.iterator().next();
        if(!publicId.isEmpty()&&exact!=null&&!publicId.equals(exact))return null;
        String id=publicId.isEmpty()?exact:publicId;if(id==null)return null;
        String name=reference==null?null:reference.unitNameForId(id);
        if(name==null||!PublicItemCatalog.label(name))name="";
        if(publicId.isEmpty()&&name.isEmpty())return null;
        return new ListIdentity(id,name,publicId.isEmpty()?"VISIBLE_ALT_EXACT_COMPANION":"VISIBLE_PUBLIC_UNIT_LINK");
    }
    /** Testable compatibility path after an exact recheck. */
    public boolean observeRenderedList(List<String> paths,List<String> labels,List<ListIdentity> identities,long at){
        if(!active||!comparedAfterCapture||!exactWindow)return false;
        try{if(!manifest(listPath,paths,labels).equals(ledger==null?entries:currentWindow))return false;}
        catch(IllegalArgumentException e){return false;}
        return accumulateObservedWindow(listPath,paths,labels,identities,at);
    }
    /** Atomic overlap admission + actual list observations; no detail visit required.
     * First observation times persist, later catalog enrichment has its own timestamp.
     * Older V3 candidates not re-observed retain unknown list time. */
    public boolean accumulateObservedWindow(String path,List<String> paths,List<String> labels,List<ListIdentity> identities,long at){
        if(!active&&!windowPaused)return false;
        if(!isList(path)||at<=0||identities==null||paths==null||identities.size()!=paths.size()){pauseRenderedWindow();return false;}
        try{
            Map<String,String> rendered=manifest(listPath,paths,labels);
            Map<String,WindowRecord> staged=ledger==null?new TreeMap<>():new TreeMap<>(ledger);
            if(ledger==null)for(Map.Entry<String,String> row:entries.entrySet()){
                if(!PublicItemCatalog.label(row.getValue()))throw new IOException("unsafe list label");
                Map<String,String> fields=observed.get(row.getKey());
                if(staged.put(routeDigest(row.getKey()),new WindowRecord(row.getValue(),fields,fields==null?0:observedAt.get(row.getKey())))!=null)throw new IOException("route collision");
            }
            int before=staged.size();mergeWindow(staged,rendered);boolean updated=ledger==null||staged.size()!=before;
            for(int i=0;i<paths.size();i++){
                String key=routeDigest(paths.get(i));WindowRecord r=staged.get(key);ListIdentity next=identities.get(i);
                if(r==null||!r.label.equals(labels.get(i)))throw new IOException("window mismatch");
                if(r.identity!=null&&next!=null&&!r.identity.agrees(next))throw new IOException("catalog candidate conflict");
                boolean enrich=next!=null&&(r.identity==null||r.identity.name.isEmpty()&&!next.name.isEmpty());
                if(r.listAt==0||enrich){updated=true;ListIdentity identity=enrich?next:r.identity;
                    staged.put(key,new WindowRecord(r.label,r.fields,r.at,r.listAt==0?at:r.listAt,identity,enrich?at:r.identityAt));}
            }
            if(updated)encodeLedger(staged);
            boolean newWindow=ledger==null||!rendered.equals(currentWindow);
            ledger=staged;currentWindow=rendered;observed.clear();observedAt.clear();if(newWindow)failed.clear();
            active=true;changed=false;windowPaused=false;exactWindow=true;comparisons++;comparedAfterCapture=true;return true;
        }catch(IOException|IllegalArgumentException e){pauseRenderedWindow();return false;}
    }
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
    public boolean isKnown(String path){return (ledger==null?entries:currentWindow).containsKey(path);}
    public boolean active(){return active;}
    public boolean changed(){return changed;}
    public int size(){return ledger==null?entries.size():ledger.size();}
    public int currentWindowSize(){return ledger==null?entries.size():currentWindow.size();}
    public int captured(){if(ledger==null)return observed.size();int n=0;for(WindowRecord r:ledger.values())if(r.fields!=null)n++;return n;}
    public int failed(){return failed.size();}
    public int comparisons(){return comparisons;}
    public boolean needs(String path){return active&&exactWindow&&isKnown(path)&&(ledger==null?!observed.containsKey(path):ledger.get(routeDigest(path)).fields==null);}
    public void invalidate(){changed=true;active=false;windowPaused=false;exactWindow=false;comparedAfterCapture=false;}
    public void cancel(){invalidate();observed.clear();observedAt.clear();failed.clear();if(ledger!=null)ledger.clear();}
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
        if(ledger!=null)return accumulateRenderedWindow(path,paths,labels);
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
    /** Opt-in accumulation on the same list: at least one shared exact route and label,
     * no conflict, no raw private paths stored, no completeness or ownership assertion. */
    public boolean accumulateRenderedWindow(String path,List<String> paths,List<String> labels){
        if(!active&&!windowPaused)return false;
        if(!isList(path)){pauseRenderedWindow();return false;}
        try{
            Map<String,String> rendered=manifest(path,paths,labels);
            if(ledger==null&&entries.equals(rendered))return recheckRenderedWindow(path,paths,labels);
            if(ledger!=null&&exactWindow&&currentWindow.equals(rendered)){active=true;changed=false;windowPaused=false;exactWindow=true;comparisons++;comparedAfterCapture=true;return true;}
            Map<String,WindowRecord> staged=ledger==null?new TreeMap<>():new TreeMap<>(ledger);
            if(ledger==null)for(Map.Entry<String,String> row:entries.entrySet()){
                String key=routeDigest(row.getKey());Map<String,String> fields=observed.get(row.getKey());
                if(!PublicItemCatalog.label(row.getValue())||staged.put(key,new WindowRecord(row.getValue(),fields,fields==null?0:observedAt.get(row.getKey())))!=null)throw new IOException("initial window");
            }
            mergeWindow(staged,rendered);
            encodeLedger(staged); // enforce storage bound before committing state
            ledger=staged;currentWindow=rendered;observed.clear();observedAt.clear();failed.clear();
            active=true;changed=false;windowPaused=false;exactWindow=true;comparisons++;comparedAfterCapture=true;return true;
        }catch(IOException|IllegalArgumentException e){pauseRenderedWindow();return false;}
    }
    private static void mergeWindow(Map<String,WindowRecord> staged,Map<String,String> rendered)throws IOException{
        int overlap=0;
        for(Map.Entry<String,String> row:rendered.entrySet()){
            if(!PublicItemCatalog.label(row.getValue()))throw new IOException("window label");
            String key=routeDigest(row.getKey());WindowRecord old=staged.get(key);
            if(old!=null){if(!old.label.equals(row.getValue()))throw new IOException("window conflict");overlap++;}
            else staged.put(key,new WindowRecord(row.getValue(),null,0));
        }
        if(overlap==0||staged.size()>MAX_CANDIDATES)throw new IOException("window overlap or capacity");
    }
    public boolean compare(String path,List<String> paths,List<String> labels){
        if(ledger!=null)return accumulateRenderedWindow(path,paths,labels);
        if(!active)return false;
        if(!isList(path)||!entries.equals(manifest(path,paths,labels))){invalidate();return false;}
        exactWindow=true;comparisons++;comparedAfterCapture=true;return true;
    }
    public void fail(String path){if(needs(path))failed.add(path);}
    public boolean accept(String path,Map<String,String> fields){
        if(!needs(path)||!validFields(fields))return false;
        Map<String,String> copy=Collections.unmodifiableMap(new LinkedHashMap<>(fields));long at=System.currentTimeMillis();
        if(ledger==null){observed.put(path,copy);observedAt.put(path,at);}
        else {String key=routeDigest(path);WindowRecord old=ledger.get(key);ledger.put(key,new WindowRecord(old.label,copy,at,old.listAt,old.identity,old.identityAt));}
        failed.remove(path);comparedAfterCapture=false;return true;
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
        if(key.equals("level"))grammar="(?:UNKNOWN|(?i:MAX|[0-9]{1,4}))";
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
    static List<String> fieldKeys(Map<String,String> fields){List<String> keys=new ArrayList<>(CORE);if("UNKNOWN".equals(fields.get("level")))keys.remove("level");for(String k:OPTIONAL)if(fields.containsKey(k))keys.add(k);return keys;}
    static void writeOptional(DataOutputStream out,Map<String,String> fields)throws IOException{
        int mask=0;for(int i=0;i<OPTIONAL.size();i++)if(fields.containsKey(OPTIONAL.get(i)))mask|=1<<i;
        out.writeInt(mask);for(int i=0;i<OPTIONAL.size();i++)if((mask&(1<<i))!=0)out.writeUTF(fields.get(OPTIONAL.get(i)));
    }
    static void readOptional(DataInputStream in,Map<String,String> fields)throws IOException{
        int mask=in.readInt();if((mask>>>OPTIONAL.size())!=0)throw new IOException("unknown fields");
        for(int i=0;i<OPTIONAL.size();i++)if((mask&(1<<i))!=0)fields.put(OPTIONAL.get(i),in.readUTF());
    }
    // Version 1 remains byte-compatible for core-only checkpoints.
    public static final int MAX_CHECKPOINT=8*1024*1024;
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
    private byte[] encodeLedger(Map<String,WindowRecord> records)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(bytes)){
            boolean listEvidence=records.values().stream().anyMatch(r->r.listAt>0);
            out.writeInt(listEvidence?0x42465034:0x42465033);out.writeUTF(routeDigest(listPath));out.writeInt(records.size());
            for(Map.Entry<String,WindowRecord> e:new TreeMap<>(records).entrySet()){
                WindowRecord r=e.getValue();out.writeUTF(e.getKey());out.writeUTF(r.label);out.writeBoolean(r.fields!=null);
                if(r.fields!=null){out.writeLong(r.at);for(String k:CORE)out.writeUTF(r.fields.get(k));writeOptional(out,r.fields);}
                if(listEvidence){out.writeLong(r.listAt);out.writeBoolean(r.identity!=null);if(r.identity!=null){out.writeLong(r.identityAt);out.writeUTF(r.identity.id);out.writeUTF(r.identity.name);out.writeUTF(r.identity.source);}}
                if(bytes.size()>MAX_CHECKPOINT-32)throw new IOException("ledger size");
            }
        }
        byte[] body=bytes.toByteArray();bytes.write(digest(body));return bytes.toByteArray();
    }
    private static Map<String,WindowRecord> readLedger(DataInputStream in,boolean listEvidence)throws IOException{
        int count=in.readInt();if(count<1||count>MAX_CANDIDATES)throw new IOException("ledger count");
        Map<String,WindowRecord> staged=new TreeMap<>();
        for(int i=0;i<count;i++){
            String key=in.readUTF(),label=in.readUTF();if(!key.matches("[0-9a-f]{64}")||!PublicItemCatalog.label(label)||staged.containsKey(key))throw new IOException("ledger entry");
            Map<String,String> fields=null;long at=0;
            if(in.readBoolean()){
                at=in.readLong();fields=new LinkedHashMap<>();for(String k:CORE)fields.put(k,in.readUTF());readOptional(in,fields);
                if(at<=0||!validFields(fields))throw new IOException("ledger detail");fields=Collections.unmodifiableMap(fields);
            }
            long listAt=0,identityAt=0;ListIdentity identity=null;
            if(listEvidence){listAt=in.readLong();if(listAt<0)throw new IOException("list time");if(in.readBoolean()){
                identityAt=in.readLong();if(listAt==0||identityAt<=0)throw new IOException("unobserved identity");
                try{identity=new ListIdentity(in.readUTF(),in.readUTF(),in.readUTF());}catch(IllegalArgumentException e){throw new IOException("invalid list identity",e);}
            }}
            staged.put(key,new WindowRecord(label,fields,at,listAt,identity,identityAt));
        }
        if(listEvidence&&staged.values().stream().noneMatch(r->r.listAt>0))throw new IOException("empty list evidence");
        if(in.read()!=-1)throw new IOException("trailing ledger data");
        return staged;
    }
    private int restoreLedger(DataInputStream in,boolean listEvidence)throws IOException{
        if(!routeDigest(listPath).equals(in.readUTF()))throw new IOException("list scope mismatch");
        Map<String,WindowRecord> staged=readLedger(in,listEvidence);
        int details=0;for(WindowRecord r:staged.values())if(r.fields!=null)details++;
        Map<String,WindowRecord> checked=new TreeMap<>(staged);mergeWindow(checked,entries);encodeLedger(checked);
        // V4: validate overlap without admitting new routes until identity evidence is checked.
        ledger=listEvidence?staged:checked;currentWindow=entries;exactWindow=!listEvidence;restored=details;comparedAfterCapture=false;return details;
    }
    /** Historical-only V4 export. The caller must explicitly confirm the intended account.
     * No manifest is installed, no routes become navigable, and no fresh coverage is claimed.
     * Legacy V1-V3 remain on the matched-list restore path. */
    static ProvisionalUnitSnapshot historicalInventorySnapshot(byte[] bytes)throws IOException{
        if(bytes==null)return null;
        if(bytes.length<72||bytes.length>MAX_CHECKPOINT)throw new IOException("checkpoint size");
        byte[] body=Arrays.copyOf(bytes,bytes.length-32);
        if(!MessageDigest.isEqual(digest(body),Arrays.copyOfRange(bytes,body.length,bytes.length)))throw new IOException("checkpoint checksum");
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(body))){
            int version=in.readInt();
            if(version==0x42465031||version==0x42465032||version==0x42465033)return null;
            if(version!=0x42465034)throw new IOException("checkpoint version");
            String scope=in.readUTF();if(!scope.matches("[0-9a-f]{64}"))throw new IOException("list scope");
            Map<String,WindowRecord> records=readLedger(in,true);
            return mixedSnapshot(scope,records);
        }
    }
    private static ProvisionalUnitSnapshot mixedSnapshot(String scope,Map<String,WindowRecord> records)throws IOException{
        List<ProvisionalUnitSnapshot.ListEntry> out=new ArrayList<>();
        for(Map.Entry<String,WindowRecord> e:records.entrySet()){
            WindowRecord r=e.getValue();if(r.fields==null&&r.listAt==0)continue;
            out.add(new ProvisionalUnitSnapshot.ListEntry(e.getKey(),r.label,r.at,r.fields,r.listAt,r.identity,r.identityAt));
        }
        return ProvisionalUnitSnapshot.createMixed(scope,out);
    }
    private byte[] capturedLedgerDigest()throws IOException{
        // Ignore newly discovered but uncaptured candidates, so their addition cannot
        // change the snapshot ID of an unchanged captured subset.
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(bytes)){
            out.writeUTF("bf-provisional-ledger-export-v1");out.writeUTF(routeDigest(listPath));out.writeInt(captured());
            for(Map.Entry<String,WindowRecord> e:ledger.entrySet())if(e.getValue().fields!=null){out.writeUTF(e.getKey());out.writeUTF(e.getValue().label);}
        }return digest(bytes.toByteArray());
    }
    public byte[] checkpoint() throws IOException{
        if(!active)throw new IOException("inactive collection");
        if(ledger!=null)return encodeLedger(ledger);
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
        if(!active||ledger!=null||!observed.isEmpty()||bytes==null||bytes.length<72||bytes.length>MAX_CHECKPOINT)throw new IOException("checkpoint admission");
        byte[] body=Arrays.copyOf(bytes,bytes.length-32);
        if(!MessageDigest.isEqual(digest(body),Arrays.copyOfRange(bytes,body.length,bytes.length)))throw new IOException("checkpoint checksum");
        Map<String,String> lookup=new HashMap<>();for(String path:entries.keySet())if(lookup.put(routeDigest(path),path)!=null)throw new IOException("route collision");
        Map<String,Map<String,String>> staged=new LinkedHashMap<>();Map<String,Long> times=new LinkedHashMap<>();
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(body))){
            int version=in.readInt();if(version==0x42465033||version==0x42465034)return restoreLedger(in,version==0x42465034);if(version!=0x42465031&&version!=0x42465032)throw new IOException("checkpoint version");byte[] scope=new byte[32];in.readFully(scope);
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
        if(!active||!comparedAfterCapture||captured()==0)throw new IOException("fresh matching list and captured details required");
        List<ProvisionalUnitSnapshot.Entry> entriesForExport=new ArrayList<>();
        if(ledger!=null){
            for(WindowRecord r:ledger.values())if(r.fields!=null)entriesForExport.add(new ProvisionalUnitSnapshot.Entry(r.label,r.at,r.fields));
            return ProvisionalUnitSnapshot.create(capturedLedgerDigest(),entriesForExport);
        }
        for(String path:new TreeSet<>(observed.keySet())){
            entriesForExport.add(new ProvisionalUnitSnapshot.Entry(entries.get(path),observedAt.get(path),observed.get(path)));
        }
        return ProvisionalUnitSnapshot.create(manifestDigest(),entriesForExport);
    }
    /** Mixed visible-list and detail history. Legacy detail-only export remains available unchanged. */
    public ProvisionalUnitSnapshot provisionalInventorySnapshot()throws IOException{
        if(listObservations()==0)return provisionalSnapshot();
        if(!active||!comparedAfterCapture)throw new IOException("fresh matching list required");
        return mixedSnapshot(routeDigest(listPath),ledger);
    }
    public int restored(){return restored;}
    public int optionalObservations(){int n=0;if(ledger!=null){for(WindowRecord r:ledger.values())if(r.fields!=null)n+=r.fields.size()-CORE.size();}else for(Map<String,String> f:observed.values())n+=f.size()-CORE.size();return n;}
    /** Owner-triggered navigation only; fresh manifest comparison is required by caller. */
    public String nextPath(){
        if(!exactWindow())return null;
        Map<String,String> window=ledger==null?entries:currentWindow;
        for(String path:window.keySet())if(needs(path)&&!failed.contains(path))return path;
        for(String path:window.keySet())if(needs(path))return path;
        return null;
    }
    public String listPath(){return active?listPath:null;}
    public String summary(){return "Guided unit collection R40\nList observations: "+listObservations()+" (catalog names: "+namedListObservations()+")\nCandidate routes (accumulated, not owned count): "+size()+"\nCurrent rendered window: "+currentWindowSize()+"\nCaptured details: "+captured()+"\nOptional field observations: "+optionalObservations()+"\nUncaptured routes with errors: "+failed()+"\nMatching list comparisons: "+comparisons()+"\nRestored provisional details: "+restored+"\nCollection: "+(windowPaused?"paused; saved observations retained":active?(exactWindow?"active":"matching captured subset; export only"):"stopped")+"\nRoute identifiers are provisional. No verified inventory saved or uploaded.";}
    public String preview(){
        if(ledger!=null){StringBuilder text=new StringBuilder();int n=0;
            for(WindowRecord r:ledger.values())if(r.fields!=null||r.listAt>0){
                if(n++>=100){text.append("Additional observations retained privately.\n");break;}
                text.append(n).append(". ").append(r.label);
                if(r.listAt>0)text.append("\n  List observed at: ").append(new Date(r.listAt));
                if(r.identity!=null)text.append("\n  Catalog candidate: ").append(r.identity.name.isEmpty()?"(name unknown)":r.identity.name).append(" #").append(r.identity.id);
                if(r.fields!=null){text.append("\n  Detail observed at: ").append(new Date(r.at));for(String k:fieldKeys(r.fields))text.append("\n  ").append(k).append(": ").append(r.fields.get(k));}
                else text.append("\n  List only; details unknown.");text.append("\n\n");
            }
            return text.append("Captured details: ").append(captured()).append("; distinct candidate routes: ").append(size()).append(". Not a verified inventory.").toString();
        }
        StringBuilder out=new StringBuilder();int i=0;for(Map.Entry<String,String> row:entries.entrySet()){
        out.append(++i).append(". ").append(row.getValue());Map<String,String> fields=observed.get(row.getKey());
        if(fields!=null){out.append("\n  Observed at: ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z",Locale.ROOT).format(new Date(observedAt.get(row.getKey()))));for(String k:fieldKeys(fields))out.append("\n  ").append(k).append(": ").append(fields.get(k));}else out.append(failed.contains(row.getKey())?" — retry opening":" — not captured");out.append("\n\n");
    }return out.toString();}
}

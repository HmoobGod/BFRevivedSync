package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

/** Immutable, explicitly provisional append-only export. IDs are local to ONE snapshot. */
public final class ProvisionalUnitSnapshot {
    public static final String COVERAGE="PROVISIONAL_PARTIAL", SCOPE="UNVERIFIED", SOURCE="MY_SUMMONER_RENDERED_PROVISIONAL";
    private static final Pattern UNSAFE=Pattern.compile("(?i)(?:https?:|www\\.|/my-summoner|[\\w.+-]+@[\\w.-]+\\.[a-z]{2,}|\\b(?:password|access token|refresh token|session token|authorization code|api key|cookie)\\b|[\\p{Cntrl}])");
    static final class Entry {
        final String label; final long at; final Map<String,String> fields;
        Entry(String label,long at,Map<String,String> fields){this.label=label;this.at=at;this.fields=new LinkedHashMap<>(fields);}
    }
    private final List<List<String>> rows;
    private final boolean completeBulk;
    // Local guide only. Never part of rows, exports, or incremental hashes.
    transient String sourceCoverage;
    public final int details,labels,listOnly;
    private ProvisionalUnitSnapshot(List<List<String>> rows,int details,int labels){this(rows,details,labels,0);}
    private ProvisionalUnitSnapshot(List<List<String>> rows,int details,int labels,int listOnly){this(rows,details,labels,listOnly,false);}
    private ProvisionalUnitSnapshot(List<List<String>> rows,int details,int labels,int listOnly,boolean completeBulk){this.rows=Collections.unmodifiableList(rows);this.details=details;this.labels=labels;this.listOnly=listOnly;this.completeBulk=completeBulk;}
    boolean completeBulk(){return completeBulk;}
    static final class ListEntry {
        final String key,label;final long detailAt,listAt,identityAt;final Map<String,String> fields;final GuidedUnitCollection.ListIdentity identity;
        ListEntry(String key,String label,long detailAt,Map<String,String> fields,long listAt,GuidedUnitCollection.ListIdentity identity,long identityAt){this.key=key;this.label=label;this.detailAt=detailAt;this.fields=fields;this.listAt=listAt;this.identity=identity;this.identityAt=identityAt;}
    }
    /** Timestamped literal rendered-list observations; no missing detail fields fabricated.
     * Mixed export has its own digest domain. The original R39 detail-only format is unchanged. */
    static ProvisionalUnitSnapshot createMixed(String listDigest,List<ListEntry> entries)throws IOException{
        if(listDigest==null||!listDigest.matches("[0-9a-f]{64}")||entries==null||entries.isEmpty()||entries.size()>GuidedUnitCollection.MAX_CANDIDATES)throw new IOException("list scope");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();long latest=0;int details=0,labels=0,listOnly=0;String previous="";
        try(DataOutputStream out=new DataOutputStream(bytes)){
            out.writeUTF("bf-provisional-mixed-list-v1");out.writeUTF(listDigest);out.writeInt(entries.size());
            for(ListEntry e:entries){
                if(e==null||e.key==null||!e.key.matches("[0-9a-f]{64}")||previous.compareTo(e.key)>=0||!PublicItemCatalog.label(e.label)||e.listAt<0||e.detailAt<0||(e.identity!=null?(e.listAt==0||e.identityAt<=0):e.identityAt!=0)||e.fields==null&&(e.detailAt!=0||e.listAt==0)||e.fields!=null&&(e.detailAt==0||!GuidedUnitCollection.validFields(e.fields)))throw new IOException("mixed entry");
                previous=e.key;latest=Math.max(latest,Math.max(e.identityAt,Math.max(e.detailAt,e.listAt)));labels++;
                out.writeUTF(e.key);out.writeUTF(e.label);out.writeLong(e.listAt);out.writeLong(e.detailAt);out.writeBoolean(e.identity!=null);
                if(e.identity!=null){out.writeLong(e.identityAt);out.writeUTF(e.identity.id);out.writeUTF(e.identity.name);out.writeUTF(e.identity.source);}
                if(e.fields==null)listOnly++;else{details++;for(String k:GuidedUnitCollection.CORE)out.writeUTF(e.fields.get(k));GuidedUnitCollection.writeOptional(out,e.fields);}
            }
        }
        String id="provisional-"+hex(EvidenceStore.hash(bytes.toByteArray())),snapshotAt=Long.toString(latest);
        List<List<String>> rows=new ArrayList<>();rows.add(row(id,snapshotAt,"","","","","","PROVISIONAL_SNAPSHOT"));int i=0;
        for(ListEntry e:entries){
            String rec="observation-"+(++i),seen=Long.toString(Math.max(e.identityAt,Math.max(e.detailAt,e.listAt))),listAt=e.listAt==0?"":Long.toString(e.listAt);
            rows.add(row(id,snapshotAt,rec,seen,"","","","PROVISIONAL_RECORD"));
            rows.add(row(id,snapshotAt,rec,seen,"rendered_entry_label",e.label,listAt,"PROVISIONAL_LIST_LABEL"));
            // A conflicting detail catalog ID makes list enrichment unsuitable for this record.
            if(e.identity!=null&&(e.fields==null||!e.fields.containsKey("catalog_unit_id")||e.identity.id.equals(e.fields.get("catalog_unit_id")))){
                rows.add(row(id,snapshotAt,rec,seen,"catalog_unit_id_candidate",e.identity.id,Long.toString(e.identityAt),"PROVISIONAL_FIELD"));
                if(!e.identity.name.isEmpty())rows.add(row(id,snapshotAt,rec,seen,"catalog_name_candidate",e.identity.name,Long.toString(e.identityAt),"PROVISIONAL_FIELD"));
                rows.add(row(id,snapshotAt,rec,seen,"catalog_candidate_source",e.identity.source,Long.toString(e.identityAt),"PROVISIONAL_FIELD"));
            }
            if(e.fields!=null)for(String k:GuidedUnitCollection.fieldKeys(e.fields))rows.add(row(id,snapshotAt,rec,seen,k,e.fields.get(k),Long.toString(e.detailAt),"PROVISIONAL_FIELD"));
        }
        return new ProvisionalUnitSnapshot(rows,details,labels,listOnly);
    }
    /** DOM copy links are account-scoped observations, not verified server IDs. Keep
     * legacy provisional status and the existing bounded append/readback path. */
    public static ProvisionalUnitSnapshot createDomList(R50DomUnitSweep.Saved saved)throws IOException {
        Objects.requireNonNull(saved);
        // Round-trip checks checkpoint shape before publication; never publish from an incomplete scan.
        R50DomUnitSweep.Saved checked=R50DomUnitSweep.decode(R50DomUnitSweep.encode(saved));
        if(!checked.listComplete)throw new IOException("incomplete DOM list: retain privately");
        String id="provisional-"+hex(EvidenceStore.hash(R50DomUnitSweep.encode(checked)));
        long latest=0;for(R50DomUnitSweep.Copy c:checked.copies)latest=Math.max(latest,c.at);
        String snapshotAt=Long.toString(latest),source="MY_SUMMONER_DOM_COPY_LINK";
        List<List<String>> rows=new ArrayList<>();
        rows.add(Collections.unmodifiableList(Arrays.asList(id,SCOPE,"UNITS",snapshotAt,COVERAGE,"","","rendered_count_evidence",Integer.toString(checked.expected),snapshotAt,source,"PROVISIONAL_SNAPSHOT")));
        for(R50DomUnitSweep.Copy c:checked.copies){
            String rec="dom-copy-"+c.id,at=Long.toString(c.at);
            rows.add(Collections.unmodifiableList(Arrays.asList(id,SCOPE,"UNITS",snapshotAt,COVERAGE,rec,at,"","","",source,"PROVISIONAL_RECORD")));
            rows.add(Collections.unmodifiableList(Arrays.asList(id,SCOPE,"UNITS",snapshotAt,COVERAGE,rec,at,"rendered_copy_id",c.id,at,source,"PROVISIONAL_FIELD")));
            rows.add(Collections.unmodifiableList(Arrays.asList(id,SCOPE,"UNITS",snapshotAt,COVERAGE,rec,at,"rendered_entry_label",c.label,at,source,"PROVISIONAL_LIST_LABEL")));
        }
        return new ProvisionalUnitSnapshot(rows,0,checked.copies.size(),checked.copies.size());
    }
    /** Bulk records share the managed append-only tab and its bounded readback path. */
    static ProvisionalUnitSnapshot createBulk(long observedAt, int expected, String scope, List<R73BulkData.Record> records) throws IOException {
        if (observedAt <= 0 || expected < 1 || expected > 5000 || records.size() > 7601 ||
            scope == null || !SCOPE.equals(scope) && !R74BulkDelta.validScope(scope)) throw new IOException("bulk scope");
        Map<String,R73BulkData.Record> ordered = new TreeMap<>();
        int units = 0;
        for (R73BulkData.Record rec : records) {
            if (ordered.put(rec.category + ":" + rec.id, rec) != null) throw new IOException("duplicate bulk record");
            if ("UNITS".equals(rec.category)) units++;
        }
        if (units != expected) throw new IOException("bulk count");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeUTF("bf-my-summoner-bulk-v2");
            out.writeUTF(scope);
            out.writeLong(observedAt);
            out.writeInt(expected);
            for (R73BulkData.Record rec : ordered.values()) {
                out.writeUTF(rec.category);
                out.writeUTF(rec.id);
                out.writeInt(rec.fields.size());
                for (Map.Entry<String,String> entry : rec.fields.entrySet()) {
                    out.writeUTF(entry.getKey());
                    out.writeUTF(entry.getValue());
                }
            }
        }
        String batch = "provisional-" + hex(EvidenceStore.hash(bytes.toByteArray()));
        String time = Long.toString(observedAt);
        List<List<String>> rows = new ArrayList<>();
        rows.add(bulkRow(batch,scope,"UNITS",time,"","bulk_count_evidence",Integer.toString(expected),"PROVISIONAL_SNAPSHOT"));
        for (R73BulkData.Record rec : ordered.values()) {
            String key = "bulk-" + rec.id;
            rows.add(bulkRow(batch,scope,rec.category,time,key,"","","PROVISIONAL_RECORD"));
            for (Map.Entry<String,String> field : rec.fields.entrySet()) {
                rows.add(bulkRow(batch,scope,rec.category,time,key,field.getKey(),field.getValue(),"PROVISIONAL_FIELD"));
            }
        }
        return new ProvisionalUnitSnapshot(rows,units,0,0,true);
    }

    private static List<String> bulkRow(String batch,String scope,String category,String time,String record,String field,String value,String status) {
        return Collections.unmodifiableList(Arrays.asList(batch,scope,category,time,COVERAGE,record,
            record.isEmpty()?"":time,field,value,field.isEmpty()?"":time,R73BulkData.SOURCE,status));
    }

    ProvisionalUnitSnapshot bulkSubset(List<List<String>> selected) throws IOException {
        if (selected.isEmpty() || !R73BulkData.SOURCE.equals(rows.get(0).get(10))) throw new IOException("bulk subset");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream data = new DataOutputStream(bytes)) {
            data.writeUTF("bf-my-summoner-bulk-delta-v1");
            data.writeUTF(id());
            for (List<String> row : selected) {
                data.writeUTF(row.get(2));
                data.writeUTF(row.get(5));
                data.writeUTF(row.get(7));
            }
        }
        String delta = "provisional-" + hex(EvidenceStore.hash(bytes.toByteArray()));
        List<List<String>> result = new ArrayList<>();
        result.add(withBulkId(rows.get(0),delta));
        for (List<String> row : selected) result.add(withBulkId(row,delta));
        return new ProvisionalUnitSnapshot(result,details,labels,listOnly);
    }

    private static List<String> withBulkId(List<String> row,String id) {
        List<String> updated = new ArrayList<>(row);
        updated.set(0,id);
        return Collections.unmodifiableList(updated);
    }

    public List<List<String>> rows(){return rows;}
    public String id(){return rows.get(0).get(0);}
    private static String label(String s){return s!=null&&!s.trim().isEmpty()&&s.length()<=512&&!UNSAFE.matcher(s).find()?s:"";}
    private static String hex(byte[] b){StringBuilder out=new StringBuilder();for(byte v:b)out.append(String.format(Locale.ROOT,"%02x",v&255));return out.toString();}
    static ProvisionalUnitSnapshot create(byte[] manifest,List<Entry> entries)throws IOException {
        if(manifest==null||manifest.length!=32||entries==null||entries.isEmpty()||entries.size()>GuidedUnitCollection.MAX_CANDIDATES)throw new IOException("provisional scope");
        long latest=0; int labelCount=0;
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        boolean extended=false;for(Entry e:entries)if(e!=null&&e.fields.size()>GuidedUnitCollection.CORE.size())extended=true;
        try(DataOutputStream out=new DataOutputStream(bytes)){
            out.writeUTF(extended?"bf-provisional-export-v2":"bf-provisional-export-v1");out.write(manifest);out.writeInt(entries.size());
            for(Entry e:entries){
                if(e==null||e.at<=0||!GuidedUnitCollection.validFields(e.fields))throw new IOException("entry shape");
                latest=Math.max(latest,e.at);out.writeLong(e.at);String l=label(e.label);out.writeUTF(l);if(!l.isEmpty())labelCount++;
                for(String k:GuidedUnitCollection.CORE)out.writeUTF(e.fields.get(k));
                if(extended)GuidedUnitCollection.writeOptional(out,e.fields);
            }
        }
        String id="provisional-"+hex(EvidenceStore.hash(bytes.toByteArray()));String snapshotAt=Long.toString(latest);
        List<List<String>> rows=new ArrayList<>();rows.add(row(id,snapshotAt,"","","","","","PROVISIONAL_SNAPSHOT"));
        int i=0;for(Entry e:entries){
            String rec="observation-"+(++i),at=Long.toString(e.at);
            rows.add(row(id,snapshotAt,rec,at,"","","","PROVISIONAL_RECORD"));
            String l=label(e.label);if(!l.isEmpty())rows.add(row(id,snapshotAt,rec,at,"rendered_entry_label",l,"","PROVISIONAL_LIST_LABEL"));
            for(String k:GuidedUnitCollection.fieldKeys(e.fields))rows.add(row(id,snapshotAt,rec,at,k,e.fields.get(k),at,"PROVISIONAL_FIELD"));
        }
        return new ProvisionalUnitSnapshot(rows,entries.size(),labelCount);
    }
    private static List<String> row(String id,String snapshotAt,String rec,String seen,String field,String val,String at,String status){
        return Collections.unmodifiableList(Arrays.asList(id,SCOPE,"UNITS",snapshotAt,COVERAGE,rec,seen,field,val,at,SOURCE,status));
    }
}

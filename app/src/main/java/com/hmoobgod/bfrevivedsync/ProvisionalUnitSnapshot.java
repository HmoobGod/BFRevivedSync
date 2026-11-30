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
    public final int details,labels;
    private ProvisionalUnitSnapshot(List<List<String>> rows,int details,int labels){this.rows=Collections.unmodifiableList(rows);this.details=details;this.labels=labels;}
    public List<List<String>> rows(){return rows;}
    public String id(){return rows.get(0).get(0);}
    private static String label(String s){return s!=null&&!s.trim().isEmpty()&&s.length()<=512&&!UNSAFE.matcher(s).find()?s:"";}
    private static String hex(byte[] b){StringBuilder out=new StringBuilder();for(byte v:b)out.append(String.format(Locale.ROOT,"%02x",v&255));return out.toString();}
    static ProvisionalUnitSnapshot create(byte[] manifest,List<Entry> entries)throws IOException {
        if(manifest==null||manifest.length!=32||entries==null||entries.isEmpty()||entries.size()>2500)throw new IOException("provisional scope");
        long latest=0; int labelCount=0;
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(bytes)){
            out.writeUTF("bf-provisional-export-v1");out.write(manifest);out.writeInt(entries.size());
            for(Entry e:entries){
                if(e==null||e.at<=0||!e.fields.keySet().equals(new HashSet<>(GuidedUnitCollection.CORE)))throw new IOException("entry shape");
                latest=Math.max(latest,e.at);out.writeLong(e.at);String l=label(e.label);out.writeUTF(l);if(!l.isEmpty())labelCount++;
                for(String k:GuidedUnitCollection.CORE){String v=e.fields.get(k);String grammar=k.equals("level")?"(?i:MAX|[0-9]{1,4})":"(?:[0-9]{1,3}(?:,[0-9]{3}){1,3}|[0-9]{1,12})";if(v==null||!v.matches(grammar))throw new IOException("invalid observed field");out.writeUTF(v);}
            }
        }
        String id="provisional-"+hex(EvidenceStore.hash(bytes.toByteArray()));String snapshotAt=Long.toString(latest);
        List<List<String>> rows=new ArrayList<>();rows.add(row(id,snapshotAt,"","","","","","PROVISIONAL_SNAPSHOT"));
        int i=0;for(Entry e:entries){
            String rec="observation-"+(++i),at=Long.toString(e.at);
            rows.add(row(id,snapshotAt,rec,at,"","","","PROVISIONAL_RECORD"));
            String l=label(e.label);if(!l.isEmpty())rows.add(row(id,snapshotAt,rec,at,"rendered_entry_label",l,"","PROVISIONAL_LIST_LABEL"));
            for(String k:GuidedUnitCollection.CORE)rows.add(row(id,snapshotAt,rec,at,k,e.fields.get(k),at,"PROVISIONAL_FIELD"));
        }
        return new ProvisionalUnitSnapshot(rows,entries.size(),labelCount);
    }
    private static List<String> row(String id,String snapshotAt,String rec,String seen,String field,String val,String at,String status){
        return Collections.unmodifiableList(Arrays.asList(id,SCOPE,"UNITS",snapshotAt,COVERAGE,rec,seen,field,val,at,SOURCE,status));
    }
}

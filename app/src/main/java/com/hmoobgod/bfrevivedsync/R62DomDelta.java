package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Historical list-label evidence only. Stream the existing tracker, not the game.
 * Current immutable complete scan stays private. No inferred removal or refreshed
 * field timestamp for omitted copies. Single writer, same intended account consent. */
final class R62DomDelta {
    private static final String SOURCE="MY_SUMMONER_DOM_COPY_LINK";
    private static final String DELTA="rendered_delta_count_evidence";
    private final ProvisionalUnitSnapshot full;
    private final String deltaId;
    private final Set<String> originalIds=new HashSet<>();
    private final Map<String,Copy> copies=new LinkedHashMap<>();
    private final List<List<String>> existing=new ArrayList<>();
    private boolean original, savings;
    private List<String> record, idRow;
    private static final class Copy {
        final List<List<String>> rows; final long at; final String label;
        long priorAt; String priorLabel; boolean tied, ambiguous;
        Copy(List<List<String>> rows){this.rows=rows;at=Long.parseLong(rows.get(0).get(6));label=rows.get(2).get(8);}
        void observe(long time,String value){if(time==at&&!value.equals(label))ambiguous=true;if(time>=at)return;if(time>priorAt){priorAt=time;priorLabel=value;tied=false;}else if(time==priorAt&&!value.equals(priorLabel))tied=true;}
        boolean unchanged(){return priorAt>0&&!tied&&!ambiguous&&label.equals(priorLabel);}
    }
    static boolean eligible(ProvisionalUnitSnapshot s){return s!=null&&s.details==0&&SOURCE.equals(s.rows().get(0).get(10))&&"rendered_count_evidence".equals(s.rows().get(0).get(7));}
    R62DomDelta(ProvisionalUnitSnapshot full)throws IOException {
        if(!eligible(full))throw new IOException("Not a DOM list snapshot");this.full=full;
        StringBuilder id=new StringBuilder("provisional-");for(byte b:EvidenceStore.hash(("bf-dom-delta-v1:"+full.id()).getBytes(StandardCharsets.UTF_8)))id.append(String.format(Locale.ROOT,"%02x",b&255));deltaId=id.toString();
        originalIds.add(full.id());for(List<List<String>> part:ProvisionalUnitChunks.partition(full))originalIds.add(part.get(0).get(0));
        List<List<String>> rows=full.rows();if(rows.size()!=1+3*full.labels)throw new IOException("DOM snapshot shape");
        for(int n=1;n<rows.size();n+=3){List<List<String>> group=rows.subList(n,n+3);if(!valid(group.get(0),group.get(1),group.get(2)))throw new IOException("DOM record shape");if(copies.put(group.get(0).get(5),new Copy(group))!=null)throw new IOException("Duplicate DOM copy");}
    }
    private static boolean sameRecord(List<String> a,List<String> b){return a.subList(0,7).equals(b.subList(0,7))&&SOURCE.equals(b.get(10));}
    private static boolean valid(List<String> r,List<String> i,List<String> l){
        if(!"UNVERIFIED".equals(r.get(1))||!"UNITS".equals(r.get(2))||!"PROVISIONAL_PARTIAL".equals(r.get(4))||!SOURCE.equals(r.get(10))||!r.get(0).matches("provisional-[0-9a-f]{64}")||!r.get(5).matches("dom-copy-[0-9]{1,32}")||!"PROVISIONAL_RECORD".equals(r.get(11))||!r.get(7).isEmpty()||!r.get(8).isEmpty()||!r.get(9).isEmpty()||!sameRecord(r,i)||!sameRecord(r,l))return false;
        if(!"rendered_copy_id".equals(i.get(7))||!r.get(5).equals("dom-copy-"+i.get(8))||!"PROVISIONAL_FIELD".equals(i.get(11))||!"rendered_entry_label".equals(l.get(7))||!"PROVISIONAL_LIST_LABEL".equals(l.get(11))||!PublicItemCatalog.label(l.get(8))||!r.get(6).equals(i.get(9))||!r.get(6).equals(l.get(9)))return false;
        try{long at=Long.parseLong(r.get(6)),snapshot=Long.parseLong(r.get(3));return at>0&&snapshot>=at;}catch(NumberFormatException e){return false;}
    }
    void accept(List<String> row)throws IOException {
        String sid=row.get(0);if(originalIds.contains(sid))original=true;
        if(deltaId.equals(sid)){if(existing.size()>=full.rows().size())throw new IOException("Oversize existing delta");existing.add(new ArrayList<>(row));abandon();return;}
        // Only complete adjacent record triples are usable. Unrelated/malformed rows
        // break adjacency and never become proof. PagedSheetRead separately checks grid/header.
        if(!SOURCE.equals(row.get(10))||!copies.containsKey(row.get(5))){abandon();return;}
        if("PROVISIONAL_RECORD".equals(row.get(11))){abandon();record=row;return;}
        if(record!=null&&idRow==null&&"rendered_copy_id".equals(row.get(7))){idRow=row;return;}
        if(record!=null&&idRow!=null&&valid(record,idRow,row)){if(!originalIds.contains(sid))copies.get(row.get(5)).observe(Long.parseLong(row.get(6)),row.get(8));record=null;idRow=null;return;}
        if(!originalIds.contains(sid))copies.get(row.get(5)).ambiguous=true;abandon();
    }
    private void abandon(){if(record!=null&&!originalIds.contains(record.get(0)))copies.get(record.get(5)).ambiguous=true;record=null;idRow=null;}
    boolean originalPresent(){return original;}
    boolean deltaPresent(){return !existing.isEmpty();}
    boolean hasSavings(){return savings;}
    List<List<String>> finish(){
        abandon();List<List<String>> out=new ArrayList<>();List<String> header=new ArrayList<>(full.rows().get(0));header.set(0,deltaId);header.set(7,DELTA);out.add(header);int count=0;
        for(Copy c:copies.values()){if(c.unchanged())continue;count++;for(List<String> r:c.rows){List<String> copy=new ArrayList<>(r);copy.set(0,deltaId);out.add(Collections.unmodifiableList(copy));}}
        savings=count<copies.size();header.set(8,Integer.toString(count));out.set(0,Collections.unmodifiableList(header));return Collections.unmodifiableList(out);
    }
    boolean matchesExisting(List<List<String>> expected){return savings&&existing.equals(expected);}
}

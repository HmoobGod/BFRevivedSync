package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.*;

/** Compact, scope-specific latest-field index. The source of truth remains the
 * machine-owned append-only observation ledger. No credentials or raw history
 * are written to disk. One writer per tracker remains required. */
final class R80BulkIndex {
    static final int PAGE=20000;
    interface Backend {
        R80BulkIndex readBulkIndex(String scope)throws IOException;
        void beginIndexedWrites(R80BulkIndex index)throws IOException;
        void appendIndexed(R80BulkIndex index,List<List<String>> rows)throws IOException;
        void finishBulkIndex(R80BulkIndex index)throws IOException;
        default boolean membershipEnabled(){return false;}
        default String publishProjection(R80BulkIndex index){return "";}
    }
    interface AppendIO {
        String append(List<List<String>> rows)throws IOException;
        List<List<String>> read(String cells)throws IOException;
        default List<List<String>> readRetry(String cells)throws IOException{return read(cells);}
    }
    private static final class Prior {
        long at; String value; boolean conflict,invalid;
    }
    final String scope;
    private final R86Membership.Reader membership;
    private final Map<String,Prior> fields=new HashMap<>();
    private final Set<String> ids=new HashSet<>();
    private List<String> record,tail=SheetsSnapshot.HEADER;
    private int last=1, writes;
    private long version=-1;
    R80BulkIndex(String scope)throws IOException {
        if(!R74BulkDelta.validScope(scope))throw new IOException("bulk scope");
        this.scope=scope;membership=new R86Membership.Reader(scope);
    }
    int lastRow(){return last;}
    int writes(){return writes;}
    void resetWrites(){writes=0;}
    List<String> tail(){return tail;}
    long version(){return version;}
    void version(long value){version=value;}
    int fieldCount(){return fields.size();}
    private static String key(List<String> row){return row.get(2)+":"+row.get(5)+":"+row.get(7);}
    void observe(List<String> row)throws IOException{
        if(row==null||row.size()!=SheetsSnapshot.HEADER.size()||row.get(0)==null||row.get(0).isEmpty())throw new IOException("Unexpected managed row shape or gap");
        if(last>=PagedSheetRead.MAX_ROWS)throw new IOException("Invalid managed grid row count");
        last++;tail=Collections.unmodifiableList(new ArrayList<>(row));ids.add(row.get(0));
        membership.observe(row);
        if(!scope.equals(row.get(1))||!R73BulkData.SOURCE.equals(row.get(10))||
            !ProvisionalUnitSnapshot.COVERAGE.equals(row.get(4))){record=null;return;}
        if("PROVISIONAL_RECORD".equals(row.get(11))){record=row;return;}
        if(!"PROVISIONAL_FIELD".equals(row.get(11))||record==null||!row.subList(0,7).equals(record.subList(0,7))){record=null;return;}
        Prior prior=fields.computeIfAbsent(key(row),k->new Prior());
        long seen;
        try{seen=Long.parseLong(row.get(9));}
        catch(NumberFormatException e){prior.invalid=true;return;}
        if(seen<=0||!row.get(9).equals(row.get(3))||!row.get(9).equals(row.get(6))){prior.invalid=true;return;}
        if(seen>prior.at){prior.at=seen;prior.value=row.get(8);prior.conflict=false;}
        else if(seen==prior.at&&!row.get(8).equals(prior.value))prior.conflict=true;
    }
    ProvisionalUnitSnapshot delta(ProvisionalUnitSnapshot snapshot)throws IOException{
        if(!R74BulkDelta.eligible(snapshot)||!scope.equals(snapshot.rows().get(0).get(1)))throw new IOException("bulk scope");
        long at=Long.parseLong(snapshot.rows().get(0).get(3));
        List<List<String>> changed=new ArrayList<>();List<String> header=null;
        for(List<String> row:snapshot.rows()){
            if("PROVISIONAL_RECORD".equals(row.get(11))){header=row;continue;}
            if(!"PROVISIONAL_FIELD".equals(row.get(11)))continue;
            Prior prior=fields.get(key(row));
            if(prior!=null&&prior.invalid)throw new IOException("bulk history time");
            boolean same=prior!=null&&!prior.conflict&&row.get(8).equals(prior.value);
            if(prior!=null&&(prior.at>at||prior.at==at&&!same))throw new IOException("newer or conflicting bulk history");
            if(same)continue;
            if(header!=null){changed.add(header);header=null;}
            changed.add(row);
        }
        return changed.isEmpty()?null:snapshot.bulkSubset(changed);
    }
    String audit(ProvisionalUnitSnapshot snapshot)throws IOException{
        int fieldsChecked=0,boosts=0,units=0;
        Set<String> unitIds=new HashSet<>();
        for(List<String> row:snapshot.rows()){
            if(!"PROVISIONAL_FIELD".equals(row.get(11)))continue;
            Prior prior=fields.get(key(row));
            if(prior==null||prior.invalid||prior.conflict||!row.get(8).equals(prior.value))
                throw new IOException("Captured field audit mismatch");
            fieldsChecked++;
            if("UNITS".equals(row.get(2))){
                if("unit_id".equals(row.get(7)))unitIds.add(row.get(5));
                if("omni_boost".equals(row.get(7)))boosts++;
            }
        }
        units=unitIds.size();
        if(units!=snapshot.details)throw new IOException("Captured field audit mismatch");
        return "Ledger audit: "+fieldsChecked+" captured fields matched; "+units+" unique owned copies; "+boosts+" Omni boost values.";
    }
    List<List<String>> projection()throws IOException{
        Map<String,Map<String,String>> units=new TreeMap<>();
        for(Map.Entry<String,Prior> entry:fields.entrySet()){
            String[] k=entry.getKey().split(":",3);Prior p=entry.getValue();
            if(k.length!=3||!"UNITS".equals(k[0])||!k[1].matches("bulk-[1-9][0-9]{0,31}")||!R88Projection.KEYS.contains(k[2]))continue;
            String id=k[1].substring(5);
            Map<String,String> unit=units.computeIfAbsent(id,v->new TreeMap<>());
            if(!p.invalid&&!p.conflict&&p.value!=null)unit.put(k[2],p.value);
        }
        return R88Projection.make(membership.latest,units);
    }
    void preflight(ProvisionalUnitSnapshot changed,List<List<List<String>>> parts)throws IOException{
        if(ids.contains(changed.id()))throw new IOException("bulk snapshot ID conflict");
        Set<String> planned=new HashSet<>();
        long end=last;
        for(List<List<String>> part:parts){
            String id=part.get(0).get(0);
            if(ids.contains(id)||!planned.add(id))throw new IOException("bulk snapshot ID conflict");
            end+=part.size();
        }
        if(end>PagedSheetRead.MAX_ROWS)throw new IOException("Invalid managed grid row count");
    }
    void committed(List<List<String>> rows)throws IOException{
        if(rows.isEmpty()||ids.contains(rows.get(0).get(0)))throw new IOException("bulk snapshot ID conflict");
        for(List<String> row:rows)observe(row);
        writes++;
    }
    /** Version is monotonically increasing for all server changes. Cache only when
     * the exact confirmed write count accounts for the observed revision advance.
     * Unsupported, unchanged-after-write, skipped or larger versions invalidate. */
    static boolean accountsFor(long before,long after,int writes){
        return before>0&&writes>=0&&before<=Long.MAX_VALUE-writes&&after==before+writes;
    }
    boolean matchesTail(List<List<String>> rows){return rows!=null&&rows.size()==1&&tail.equals(rows.get(0));}
    static SheetsWriter.Outcome publish(ProvisionalUnitSnapshot snapshot,R79BulkUpload.Progress progress,Backend backend)throws IOException{
        R80BulkIndex index=backend.readBulkIndex(snapshot.rows().get(0).get(1));
        ProvisionalUnitSnapshot changed=index.delta(snapshot);
        R86Membership manifest=backend.membershipEnabled()?R86Membership.from(snapshot):null;
        boolean membershipChanged=manifest!=null&&index.membership.changed(manifest);
        List<List<List<String>>> fields=changed==null?Collections.emptyList():ProvisionalUnitChunks.partition(changed,R79BulkUpload.MAX_BYTES,R79BulkUpload.MAX_ROWS);
        List<List<String>> manifestRows=membershipChanged?manifest.rows():Collections.emptyList();
        List<List<List<String>>> plan=new ArrayList<>(fields);
        if(membershipChanged)plan.add(manifestRows);
        if(plan.isEmpty())progress.unchanged();else progress.plan(plan);
        if(changed!=null)index.preflight(changed,fields);
        if(membershipChanged&&(index.ids.contains(manifest.id)||index.lastRow()+(long)manifestRows.size()+fields.stream().mapToLong(List::size).sum()>PagedSheetRead.MAX_ROWS))
            throw new IOException("Invalid membership manifest");
        if(!plan.isEmpty())backend.beginIndexedWrites(index);
        for(List<List<String>> part:fields){
            backend.appendIndexed(index,part);
            index.committed(part);
            progress.confirm(part.size());
        }
        String audit=index.audit(snapshot);
        if(manifest!=null){
            String membershipSummary=index.membership.summary(manifest);
            if(membershipChanged){
                backend.appendIndexed(index,manifestRows);
                index.committed(manifestRows);
                progress.confirm(manifestRows.size());
            }
            if(index.membership.latest==null||!manifest.hash.equals(index.membership.latest.hash))throw new IOException("Invalid membership manifest");
            audit+="\n"+membershipSummary+(membershipChanged?" Manifest confirmed by readback.":" Identical manifest retained.");
        }
        progress.audit(audit);
        backend.finishBulkIndex(index);
        if(manifest!=null){
            progress.projecting();
            String projection=backend.publishProjection(index);
            if(!projection.isEmpty())progress.audit(audit+"\n"+projection);
        }
        return plan.isEmpty()?SheetsWriter.Outcome.ALREADY_PRESENT:SheetsWriter.Outcome.WRITTEN;
    }
    /** A POST is never blindly repeated. A known ledger tail lets a lost receipt
     * be reconciled by exact bounded GETs rather than re-reading the whole history.
     * A 429 always stops. At most two readback attempts; mismatch stops publication. */
    static void appendConfirmed(R80BulkIndex index,List<List<String>> rows,AppendIO io)throws IOException{
        int start=index.lastRow()+1,end=start+rows.size()-1;
        if(rows.isEmpty()||end>PagedSheetRead.MAX_ROWS)throw new IOException("Invalid managed grid row count");
        String cells="A"+start+":L"+end;
        String receipt=null;IOException uncertain=null;
        try{receipt=io.append(rows);}
        catch(SheetsRateLimit limited){throw limited;}
        catch(IOException e){uncertain=e;}
        if(receipt!=null&&!cells.equals(receipt))throw new IOException("bulk append position changed");
        IOException failure=null;
        for(int attempt=0;attempt<2;attempt++){
            try{
                List<List<String>> got=attempt==0?io.read(cells):io.readRetry(cells);
                if(rows.equals(got))return;
                if(got!=null&&!got.isEmpty())throw new IOException("bulk append range conflict");
                failure=new IOException("Sheets append not confirmed by readback");
                if(uncertain==null)break;
            }catch(SheetsRateLimit limited){throw limited;}
            catch(SocketTimeoutException timeout){failure=timeout;}
            catch(IOException readFailure){failure=readFailure;break;}
        }
        if(uncertain!=null){if(failure!=null)uncertain.addSuppressed(failure);throw uncertain;}
        throw failure==null?new IOException("Sheets append not confirmed by readback"):failure;
    }
}

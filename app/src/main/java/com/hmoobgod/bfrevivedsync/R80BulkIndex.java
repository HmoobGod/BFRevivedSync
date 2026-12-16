package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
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
        default void preflightIndexedCapacity(R80BulkIndex index,List<List<List<String>>> plan,R86Membership manifest)throws IOException{}
        void appendIndexed(R80BulkIndex index,List<List<String>> rows)throws IOException;
        void finishBulkIndex(R80BulkIndex index)throws IOException;
        default void prepareChangeIndex(R80BulkIndex index){}
        default boolean membershipEnabled(){return false;}
        default void recoverPendingProjection(R80BulkIndex index)throws IOException{}
        default R80BulkIndex repairBeforeAccountAppend(R80BulkIndex index)throws IOException{return index;}
        default String publishProjection(R80BulkIndex index)throws IOException{return "";}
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
    R190ChangeIndex.Capture changeCapture;
    private long version=-1;
    private byte[] historyDigest=new byte[32];
    private final HistoryHasher historyHasher=new HistoryHasher();
    /** Identical ordered SHA-256 chain, with bounded reusable ASCII scratch.
     * Non-ASCII/oversized cells keep the original Java UTF-8 encoding path
     * (including its malformed-surrogate replacement behavior). No row is
     * skipped and no proof is inferred from a local checkpoint or revision. */
    private static final class HistoryHasher {
        private final MessageDigest hasher=AiStageJson.sha256();
        private final byte[] scratch=new byte[4096];
        byte[] hash(byte[] previous,List<String> row){
            hasher.update(previous);
            int used=0;
            for(String cell:row){
                int n=cell.length();
                if(n<=scratch.length-used-4){
                    int offset=used+4,i=0;
                    for(;i<n;i++){
                        char c=cell.charAt(i);if(c>127)break;
                        scratch[offset+i]=(byte)c;
                    }
                    if(i==n){
                        scratch[used]=(byte)(n>>>24);scratch[used+1]=(byte)(n>>>16);
                        scratch[used+2]=(byte)(n>>>8);scratch[used+3]=(byte)n;
                        used=offset+n;continue;
                    }
                }
                // Commit only fully encoded ASCII cells. A partial Unicode
                // attempt or stale scratch tail is never included in the hash.
                if(used>0){hasher.update(scratch,0,used);used=0;}
                byte[] b=cell.getBytes(StandardCharsets.UTF_8);n=b.length;
                hasher.update((byte)(n>>>24));hasher.update((byte)(n>>>16));
                hasher.update((byte)(n>>>8));hasher.update((byte)n);hasher.update(b);
            }
            if(used>0)hasher.update(scratch,0,used);
            return hasher.digest();
        }
    }
    /** Full literal readback needs only the existing ordered digest and row count.
     * Do not rebuild a second latest-field map beside a live publication plan.
     * PagedSheetRead still verifies the header, shape, gaps and full grid bounds. */
    static final class HistoryProof {
        private final HistoryHasher hasher=new HistoryHasher();
        private byte[] digest=new byte[32];
        private int last=1;
        void observe(List<String> row)throws IOException{
            validateRow(row,last);
            digest=hasher.hash(digest,row);last++;
        }
        HistoryProof fork(){
            HistoryProof copy=new HistoryProof();copy.digest=digest;copy.last=last;return copy;
        }
        int rows(){return last;}
        String digestHex(){return R90Fast.hex(digest);}
        boolean matches(R80BulkIndex expected){
            return expected!=null&&last==expected.last&&MessageDigest.isEqual(digest,expected.historyDigest);
        }
    }
    boolean sameHistory(R80BulkIndex other){
        return other!=null&&scope.equals(other.scope)&&last==other.last&&MessageDigest.isEqual(historyDigest,other.historyDigest);
    }
    private String projectionProof="";
    String projectionProof(){return projectionProof;}
    void projectionProof(String digest){projectionProof=digest;}
    boolean canReuseProjection(String digest,long verifiedRevision){
        return writes==0&&version>0&&verifiedRevision==version&&digest!=null&&!projectionProof.isEmpty()&&projectionProof.equals(digest);
    }
    static final int CHECKPOINT_LIMIT=16*1024*1024;
    R80BulkIndex(String scope)throws IOException {
        if(!R74BulkDelta.validScope(scope))throw new IOException("bulk scope");
        this.scope=scope;membership=new R86Membership.Reader(scope);
    }
    int lastRow(){return last;}
    /** Literal history digest only; caller must separately prove remote identity and revision. */
    String historyDigestHex(){return R90Fast.hex(historyDigest);}
    int writes(){return writes;}
    void resetWrites(){writes=0;}
    List<String> tail(){return tail;}
    long version(){return version;}
    void version(long value){version=value;}
    int fieldCount(){return fields.size();}
    // Offline projections reuse this index without exposing mutable history.
    interface FieldVisitor {void accept(String key,long at,String value,boolean invalid,boolean conflict);}
    void visitLatestFields(FieldVisitor visitor){
        for(Map.Entry<String,Prior> e:fields.entrySet()){
            Prior p=e.getValue();visitor.accept(e.getKey(),p.at,p.value,p.invalid,p.conflict);
        }
    }
    boolean completeMembershipAvailable(){return membership.latest!=null&&membership.cacheable();}
    // Immutable point lookups for an incremental ledger reader; no second field map.
    List<String> changeField(String key){
        Prior p=fields.get(key);
        if(p==null)return null;
        return Arrays.asList(p.value==null?"":p.value,Long.toString(p.at),
            p.invalid||p.conflict||p.value==null||!R73BulkData.validField(key.split(":",3)[0],key.split(":",3)[2],p.value)?"UNVERIFIED":"LAST_RECORDED");
    }
    R86Membership changeMembership(){return completeMembershipAvailable()?membership.latest:null;}
    private static String key(List<String> row){return row.get(2)+":"+row.get(5)+":"+row.get(7);}
    private static void validateRow(List<String> row,int last)throws IOException{
        if(row==null||row.size()!=SheetsSnapshot.HEADER.size()||row.get(0)==null||row.get(0).isEmpty())throw new IOException("Unexpected managed row shape or gap");
        if(last>=PagedSheetRead.MAX_ROWS)throw new IOException("Invalid managed grid row count");
        if(row.contains(null))throw new IOException("Unexpected managed row shape or gap");
    }
    void observe(List<String> row)throws IOException{
        validateRow(row,last);
        historyDigest=historyHasher.hash(historyDigest,row);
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
        if(changeCapture!=null)changeCapture.audited(fieldsChecked);
        return "Ledger audit: "+fieldsChecked+" captured fields matched; "+units+" unique owned copies; "+boosts+" Omni boost values.";
    }
    String unchangedAudit(ProvisionalUnitSnapshot snapshot) throws IOException {
        R86Membership captured = R86Membership.from(snapshot);
        if (membership.changed(captured) || delta(snapshot) != null) return null;
        return audit(snapshot) + "\n" + membership.summary(captured) + " Identical manifest retained.";
    }
    List<List<String>> projection()throws IOException{
        Map<String,Map<String,String>> units=new TreeMap<>();
        for(Map.Entry<String,Prior> entry:fields.entrySet()){
            String k=entry.getKey();Prior p=entry.getValue();
            if(!k.startsWith("UNITS:bulk-"))continue;
            int sep=k.indexOf(':',11);if(sep<0)continue;
            String field=k.substring(sep+1);if(!R88Projection.KEYS.contains(field))continue;
            String id=k.substring(11,sep);if(!R90Fast.id(id))continue;
            Map<String,String> unit=units.computeIfAbsent(id,v->new TreeMap<>());
            if(!p.invalid&&!p.conflict&&p.value!=null)unit.put(field,p.value);
        }
        return R88Projection.make(membership.latest,units);
    }
    /** Upper bound of the full historical roster after this plan, not just
     * the current capture. Counts existing and newly planned projection IDs. */
    int plannedRosterRows(List<List<List<String>>> plan,R86Membership manifest)throws IOException{
        Set<String> units=new HashSet<>();
        for(String k:fields.keySet()){
            if(!k.startsWith("UNITS:bulk-"))continue;
            int sep=k.indexOf(':',11);if(sep<0||!R88Projection.KEYS.contains(k.substring(sep+1)))continue;
            String id=k.substring(11,sep);if(R90Fast.id(id))units.add(id);
        }
        for(List<List<String>> part:plan)for(List<String> row:part){
            if("UNITS".equals(row.get(2))&&"PROVISIONAL_FIELD".equals(row.get(11))&&R88Projection.KEYS.contains(row.get(7))&&row.get(5).startsWith("bulk-")){
                String id=row.get(5).substring(5);if(R90Fast.id(id))units.add(id);
            }
        }
        if(manifest!=null)units.addAll(manifest.copies);
        if(units.size()+2>R88Projection.MAX_ROWS)throw new IOException("projection capacity");
        return units.size()+2;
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
    /** Exact-revision-only local checkpoint. Not eligible after uncertain revision advances.
     * The full remote scan remains the fallback and no credentials are stored. */
    byte[] encodeCheckpoint(String tracker)throws IOException{
        if(version<=0||writes!=0||!membership.cacheable())throw new IOException("index checkpoint not eligible");
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(buffer);
        out.writeInt(0x4246493A);out.writeUTF(tracker);out.writeUTF(scope);out.writeLong(version);out.writeInt(last);out.writeUTF(projectionProof);out.write(historyDigest);
        writeRow(out,tail);out.writeBoolean(record!=null);if(record!=null)writeRow(out,record);
        out.writeInt(ids.size());for(String id:ids){out.writeUTF(id);if(buffer.size()>CHECKPOINT_LIMIT-32)throw new IOException("index checkpoint limit");}
        out.writeInt(fields.size());for(Map.Entry<String,Prior> e:fields.entrySet()){
            Prior p=e.getValue();out.writeUTF(e.getKey());out.writeLong(p.at);out.writeBoolean(p.invalid);out.writeBoolean(p.conflict);out.writeBoolean(p.value!=null);if(p.value!=null)out.writeUTF(p.value);
            if(buffer.size()>CHECKPOINT_LIMIT-32)throw new IOException("index checkpoint limit");
        }
        out.writeBoolean(membership.latest!=null);if(membership.latest!=null){
            R86Membership m=membership.latest;out.writeLong(m.at);out.writeUTF(m.hash);out.writeInt(m.copies.size());for(String id:m.copies)out.writeUTF(id);
        }
        out.flush();if(buffer.size()>CHECKPOINT_LIMIT-32)throw new IOException("index checkpoint limit");
        out.write(EvidenceStore.hash(buffer.toByteArray()));out.flush();return buffer.toByteArray();
    }
    static R80BulkIndex decodeCheckpoint(byte[] bytes,String tracker,String scope,long version)throws IOException{
        if(version<=0)throw new IOException("index checkpoint revision");
        return readCheckpoint(bytes,tracker,scope,version);
    }
    /** Private export uses saved revision evidence and makes no freshness claim. */
    static R80BulkIndex decodeLocalCheckpoint(byte[] bytes,String tracker,String scope)throws IOException{
        return readCheckpoint(bytes,tracker,scope,0);
    }
    /** A locally validated checkpoint and its exact original bytes. The caller
     * must independently verify the remote source before retaining it. HashMap
     * serialization order is not a canonical source identity: a decode/encode
     * round trip can change bytes even when all logical fields are identical. */
    static final class LocalCheckpoint {
        final R80BulkIndex index;
        private final byte[] original;
        private final long originalRevision;
        private final int originalRows,revisionOffset;
        private final byte[] originalChecksum,originalHistory;
        private final String originalProjection;
        LocalCheckpoint(byte[] bytes,String tracker,String scope)throws IOException{
            this.index=decodeLocalCheckpoint(bytes,tracker,scope);this.original=bytes;
            this.originalRevision=index.version();this.originalRows=index.lastRow();
            // Locate the version in the already validated binary header. UTF
            // lengths are modified-UTF byte lengths, not Java char counts.
            ByteArrayInputStream raw=new ByteArrayInputStream(bytes,0,bytes.length-32);
            DataInputStream header=new DataInputStream(raw);
            header.readInt();header.readUTF();header.readUTF();
            this.revisionOffset=bytes.length-32-raw.available();
            if(header.readLong()!=originalRevision)throw new IOException("checkpoint receipt revision offset");
            this.originalChecksum=Arrays.copyOfRange(bytes,bytes.length-32,bytes.length);
            this.originalHistory=index.historyDigest.clone();this.originalProjection=index.projectionProof();
        }
        byte[] retain(long verifiedRevision)throws IOException{
            if(index.writes()!=0||index.version()!=originalRevision||verifiedRevision<originalRevision||
                    index.lastRow()!=originalRows||!MessageDigest.isEqual(originalHistory,index.historyDigest)||
                    !originalProjection.equals(index.projectionProof()))
                throw new IOException("checkpoint receipt source or revision changed");
            MessageDigest proof=AiStageJson.sha256();proof.update(original,0,original.length-32);
            if(!MessageDigest.isEqual(originalChecksum,proof.digest())||
                    !MessageDigest.isEqual(originalChecksum,Arrays.copyOfRange(original,original.length-32,original.length)))
                throw new IOException("checkpoint receipt bytes changed");
            // An observed revision may remain stable after acknowledged writes.
            // Keep the exact source SHA in that case, not a reserialized map.
            if(verifiedRevision==originalRevision)return original;
            // Only the verified revision changes. Preserve the entire original
            // payload (including noncanonical map ordering), without rebuilding
            // a multi-megabyte ByteArrayOutputStream or serializing each field.
            byte[] advanced=original.clone();
            java.nio.ByteBuffer.wrap(advanced).putLong(revisionOffset,verifiedRevision);
            proof.update(advanced,0,advanced.length-32);
            System.arraycopy(proof.digest(),0,advanced,advanced.length-32,32);
            index.version(verifiedRevision);return advanced;
        }
    }
    private static R80BulkIndex readCheckpoint(byte[] bytes,String tracker,String scope,long expectedVersion)throws IOException{
        if(bytes==null||bytes.length<36||bytes.length>CHECKPOINT_LIMIT)throw new IOException("index checkpoint size");
        int payloadLength = bytes.length - 32;
        MessageDigest checksum = AiStageJson.sha256();
        checksum.update(bytes, 0, payloadLength);
        if (!MessageDigest.isEqual(checksum.digest(), Arrays.copyOfRange(bytes, payloadLength, bytes.length))) {
            throw new IOException("index checkpoint checksum");
        }
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes, 0, payloadLength));
        if(in.readInt()!=0x4246493A||!tracker.equals(in.readUTF())||!scope.equals(in.readUTF()))throw new IOException("index checkpoint scope");
        long version=in.readLong();
        if(version<=0||expectedVersion>0&&version!=expectedVersion)throw new IOException("index checkpoint revision");
        R80BulkIndex index=new R80BulkIndex(scope);index.version=version;index.last=in.readInt();
        if(index.last<1||index.last>PagedSheetRead.MAX_ROWS)throw new IOException("index checkpoint count");
        index.projectionProof=in.readUTF();if(!index.projectionProof.isEmpty()&&!index.projectionProof.matches("[0-9a-f]{64}"))throw new IOException("index checkpoint proof");
        in.readFully(index.historyDigest);
        index.tail=readRow(in);if(in.readBoolean())index.record=readRow(in);
        int n=in.readInt();if(n<0||n>=index.last)throw new IOException("index checkpoint ids");
        for(int i=0;i<n;i++){String id=in.readUTF();if(id.isEmpty()||!index.ids.add(id))throw new IOException("index checkpoint duplicate");}
        if(index.last==1?!SheetsSnapshot.HEADER.equals(index.tail):!index.ids.contains(index.tail.get(0)))throw new IOException("index checkpoint tail");
        n=in.readInt();if(n<0||n>=index.last)throw new IOException("index checkpoint fields");
        for(int i=0;i<n;i++){String k=in.readUTF();Prior p=new Prior();p.at=in.readLong();p.invalid=in.readBoolean();p.conflict=in.readBoolean();if(in.readBoolean())p.value=in.readUTF();
            if(k.isEmpty()||p.at<0||(!p.invalid&&(p.at<=0||p.value==null))||index.fields.put(k,p)!=null)throw new IOException("index checkpoint field");
        }
        if(in.readBoolean()){
            long at=in.readLong();String hash=in.readUTF();n=in.readInt();if(n<1||n>R86Membership.MAX)throw new IOException("index checkpoint membership");
            List<String> copies=new ArrayList<>();for(int i=0;i<n;i++)copies.add(in.readUTF());
            R86Membership m=new R86Membership(scope,at,copies);
            if(!m.hash.equals(hash)||!index.ids.contains(m.id))throw new IOException("index checkpoint membership");
            index.membership.latest=m;
        }
        if(in.available()!=0)throw new IOException("index checkpoint trailing data");
        return index;
    }
    private static void writeRow(DataOutputStream out,List<String> row)throws IOException{
        if(row.size()!=12)throw new IOException("index checkpoint row");for(String s:row)out.writeUTF(s);
    }
    private static List<String> readRow(DataInputStream in)throws IOException{
        List<String> row=new ArrayList<>();for(int i=0;i<12;i++)row.add(in.readUTF());return Collections.unmodifiableList(row);
    }
    void committed(List<List<String>> rows)throws IOException{
        projectionProof="";
        if(rows.isEmpty()||ids.contains(rows.get(0).get(0)))throw new IOException("bulk snapshot ID conflict");
        for(List<String> row:rows){if(changeCapture==null)observe(row);else changeCapture.observe(this,row);}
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
        backend.recoverPendingProjection(index);
        ProvisionalUnitSnapshot changed=index.delta(snapshot);
        R86Membership manifest=backend.membershipEnabled()?R86Membership.from(snapshot):null;
        boolean membershipChanged=manifest!=null&&index.membership.changed(manifest);
        if(manifest!=null&&!membershipChanged&&changed!=null&&R94Reconcile.accountOnly(changed.rows())){
            index=backend.repairBeforeAccountAppend(index);
            changed=index.delta(snapshot);
            membershipChanged=index.membership.changed(manifest);
        }
        List<List<List<String>>> fields=changed==null?Collections.emptyList():ProvisionalUnitChunks.partition(changed,R79BulkUpload.MAX_BYTES,R79BulkUpload.MAX_ROWS);
        List<List<String>> manifestRows=membershipChanged?manifest.rows():Collections.emptyList();
        List<List<List<String>>> plan=new ArrayList<>(fields);
        if(membershipChanged)plan.add(manifestRows);
        if(plan.isEmpty())progress.unchanged();else progress.plan(plan);
        if(changed!=null)index.preflight(changed,fields);
        if(membershipChanged&&(index.ids.contains(manifest.id)||index.lastRow()+(long)manifestRows.size()+fields.stream().mapToLong(List::size).sum()>PagedSheetRead.MAX_ROWS))
            throw new IOException("Invalid membership manifest");
        if(!plan.isEmpty()){
            backend.beginIndexedWrites(index);
            backend.preflightIndexedCapacity(index,plan,manifest);
        }
        backend.prepareChangeIndex(index);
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

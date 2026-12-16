package com.hmoobgod.bfrevivedsync;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Android REST transport, only for the owner's explicitly selected tracker and owned tab.
 * Obtain access tokens from supported Google authorization, never a password or pasted token.
 * Call off the UI thread; caller must prevent concurrent writers to the same sheet. */
public final class GoogleSheetsTransport implements SheetsWriter.Transport,R80BulkIndex.Backend {
    private static final SheetsRateLimit.Window QUOTA = new SheetsRateLimit.Window(
        android.os.SystemClock::elapsedRealtime, System::currentTimeMillis);
    private static final R79BulkUpload.Pacer PACER = new R79BulkUpload.Pacer(android.os.SystemClock::elapsedRealtime,Thread::sleep);
    static void checkQuota() throws SheetsRateLimit { QUOTA.check(); }
    public interface AuthorizedToken { String accessToken() throws IOException; }
    interface RequestGuard { void check() throws IOException; }
    private RequestGuard requestGuard = () -> {};
    void guardRequests(RequestGuard guard) { requestGuard = Objects.requireNonNull(guard); }
    private final String base, spreadsheet, driveFile, trackerId;
    private R81RawReadback.Journal journal;
    private final Map<String,long[]> stages=new LinkedHashMap<>();
    private String receiptRecovery="none";
    void receiptJournal(R81RawReadback.Journal value){journal=value;}
    boolean hasPendingAppendReceipt() throws IOException {
        return journal != null && journal.load() != null;
    }
    boolean recoverReceipt() throws IOException {
        if (journal == null || !R81RawReadback.recover(journal, this::readRawRange, this::readAlternateRange)) return false;
        receiptRecovery = "verified previous receipt";
        return true;
    }
    // Single process, one scope/tracker. Detached before use so failed operations
    // cannot leave a stale index eligible for future publication.
    private static R80BulkIndex cachedIndex;
    private static String cachedTracker;
    private boolean revisionUnavailable, projectionReady;
    private final List<Long> revisions=new ArrayList<>();
    private String revisionAccounting="not checked";
    private long pacingNanos,projectionBuildNanos,checkpointNanos;
    private ProvisionalCheckpointFile indexFile;
    private R191ChangeJournal.Store changeJournal;
    private String changeStatus="not used",changePublication="not used";
    private R191ChangeJournal.Store changeReceipt;
    void changeReceipt(R191ChangeJournal.Store store){changeReceipt=store;}
    void bindChanges(R80BulkIndex index,String pointer,long verifiedRevision){
        if(changeJournal==null||changeReceipt==null||!foregroundAi||!observedRevisions||readOnly)return;
        try{
            Map<?,?> manifest=AiManifestAndroidDecoder.decode(pointer);
            if(!"FOREGROUND_CONFIRMED_LEDGER".equals(manifest.get("proof_scope"))||
               !"bf-ai-stage-v2".equals(manifest.get("schema"))||!index.completeMembershipAvailable()||
               !index.changeMembership().hash.equals(manifest.get("membership_sha256")))throw new IOException("delta manifest binding");
            byte[] receipt=R192ChangeReceipt.bind(changeJournal.read(),trackerId,index.scope,index,pointer,verifiedRevision);
            changeReceipt.write(receipt);changePublication="bound to verified AI generation; historical export available";
        }catch(IOException|RuntimeException unavailable){changePublication="UNVERIFIED: current delta publication binding unavailable";}
    }
    /** Only the private segmented lifecycle may bind a completed proof. */
    void bindSegmentedChanges(R80BulkIndex index,String pointer,Map<?,?> verifiedManifest,long verifiedRevision){
        if(changeJournal==null||changeReceipt==null||!segmentedFixture||!foregroundAi||!observedRevisions||readOnly)return;
        try{
            byte[] receipt=R192ChangeReceipt.bindSegmented(changeJournal.read(),trackerId,index.scope,index,pointer,verifiedManifest,verifiedRevision);
            changeReceipt.write(receipt);changePublication="bound to verified segmented AI generation; historical export available";
        }catch(IOException|RuntimeException unavailable){changePublication="UNVERIFIED: current segmented delta publication binding unavailable";}
    }
    /** Reopened fixture recovery must use the same private stores as foreground. */
    void segmentedChangeStores(R191ChangeJournal.Store journal,R191ChangeJournal.Store receipt)throws IOException{
        AiStageJson.require(segmentedFixture&&TrackerBinding.PRIVATE_ACCEPTANCE&&connections!=LIVE_CONNECTION,"segmented change store fixture binding");
        changeJournal(journal);changeReceipt(receipt);
    }
    void unchangedChangeAudit(){changeStatus="UNCHANGED: exact capture and publication audit passed; prior reports retained";}
    void changeJournal(R191ChangeJournal.Store store){changeJournal=store;}
    @Override public void prepareChangeIndex(R80BulkIndex index){
        if(changeJournal==null||!foregroundAi||!observedRevisions)return;
        try{index.changeCapture=new R190ChangeIndex.Capture(index);changeStatus="awaiting exact ledger proof";}
        catch(IOException unavailable){changeStatus="baseline unavailable; no report";}
    }
    private void saveChanges(R80BulkIndex index){
        R190ChangeIndex.Capture changes=index.changeCapture;index.changeCapture=null;
        if(changes==null||changeJournal==null)return;
        try{changeStatus=R191ChangeJournal.save(changeJournal,trackerId,changes,index);}
        catch(IOException|RuntimeException unavailable){changeStatus="UNVERIFIED: report not advanced; prior reports historical only";}
    }
    private R91ProjectionReceipt.Journal projectionJournal;
    private String projectionReceiptState="none",projectionPlan="not used",projectionCache="not used",preAppendProjection="not used";
    void projectionJournal(R91ProjectionReceipt.Journal journal){projectionJournal=journal;}
    boolean hasPendingProjection() throws IOException {
        return projectionJournal == null || projectionJournal.load() != null;
    }
    private long preAppendVerifiedRevision=-1;
    private String diskState="not used";
    void indexCheckpoint(ProvisionalCheckpointFile file){indexFile=file;}
    private void deleteIndexFile(){if(indexFile!=null)try{indexFile.delete();}catch(IOException|RuntimeException ignored){}}
    private void saveIndexFile(R80BulkIndex index){
        if(indexFile==null||index.writes()!=0||index.version()<=0)return;
        long start=System.nanoTime();
        try{indexFile.write(index.encodeCheckpoint(trackerId));diskState="saved exact revision";}
        catch(IOException|RuntimeException ignored){deleteIndexFile();diskState="optional save rejected";}
        finally{checkpointNanos+=System.nanoTime()-start;}
    }
    /** AI publication needs a durable, readback-verified source, not an optional cache. */
    private void saveRequiredSource(R80BulkIndex index)throws IOException{
        long start=System.nanoTime();
        try{
            if(indexFile==null||index.writes()!=0||index.version()<=0||index.projectionProof().isEmpty())
                throw new IOException("source checkpoint not eligible");
            indexFile.write(index.encodeCheckpoint(trackerId));
            diskState="saved exact revision";
        }catch(IOException|RuntimeException failed){
            diskState="required source save rejected";
            throw new IOException("Verified ledger checkpoint could not be saved",failed);
        }finally{checkpointNanos+=System.nanoTime()-start;}
    }
    private int gets,posts;
    private long getNanos,postNanos,maxNanos;
    private String indexMode="not used",cacheAdmission="not checked",cacheLookup="not checked";
    void observedCacheStatus(String status) {
        cacheLookup = status;
        if ("hit disk after complete literal verification".equals(status)) {
            indexMode = "checked saved index with fresh exact history";
            cacheAdmission = "complete literal ledger, roster and AI tables";
        }
    }
    static synchronized void clearBulkIndex(){cachedIndex=null;cachedTracker=null;}
    private synchronized R80BulkIndex takeIndex(String scope,long version){
        synchronized(GoogleSheetsTransport.class){
            R80BulkIndex index=cachedIndex;
            boolean disk=false;
            if(index==null&&indexFile!=null&&version>0){
                long start=System.nanoTime();
                try{byte[] bytes=indexFile.read();if(bytes!=null){index=R80BulkIndex.decodeCheckpoint(bytes,trackerId,scope,version);disk=true;diskState="candidate";}}
                catch(IOException|RuntimeException rejected){deleteIndexFile();diskState="rejected scope, revision or checksum";}
                finally{checkpointNanos+=System.nanoTime()-start;}
            }
            cacheLookup=R82SyncPolicy.lookup(index!=null,disk||spreadsheet.equals(cachedTracker),index!=null&&scope.equals(index.scope),index==null?-1:index.version(),version);
            clearBulkIndex();
            if("candidate".equals(cacheLookup)){cacheLookup=disk?"candidate disk":"candidate memory";return index;}
            return null;
        }
    }
    private void rememberIndex(R80BulkIndex index){
        synchronized(GoogleSheetsTransport.class){cachedIndex=index;cachedTracker=spreadsheet;}
    }
    String metrics(){
        StringBuilder summary=new StringBuilder("History: "+indexMode+". Requests: "+gets+" GET / "+posts+" POST. GET "+(getNanos/1000000)+" ms; POST "+(postNanos/1000000)+" ms; slowest "+(maxNanos/1000000)+" ms. Receipt recovery: "+receiptRecovery+".");
        summary.append("\nCache lookup: ").append(cacheLookup).append("; admission: ").append(cacheAdmission).append(".");
        summary.append("\nRevision samples: ").append(revisions).append("; write accounting: ").append(revisionAccounting).append(".");
        summary.append("\nPacing wait ").append(pacingNanos/1000000).append(" ms; projection construction ").append(projectionBuildNanos/1000000).append(" ms; local checkpoint ").append(checkpointNanos/1000000).append(" ms (").append(diskState).append(").");
        summary.append("\nProjection plan: ").append(projectionPlan).append("; receipt: ").append(projectionReceiptState).append("; post-publication cache: ").append(projectionCache).append("; pre-append roster: ").append(preAppendProjection).append(".");
        summary.append("\nGrouped ledger fallback: ").append(literalGroupFallback).append("; window ")
            .append(literalWindow.singles()?"single pages":literalWindow.page()+" rows per range")
            .append(segmentedFixture?"; ranges per group "+literalWindow.group():"")
            .append("; reductions ").append(literalWindow.reductions()).append(".");
        for(Map.Entry<String,long[]> entry:stages.entrySet()){long[] s=entry.getValue();summary.append("\n").append(entry.getKey()).append(": ").append(s[0]).append(" requests, ").append(s[1]/1000000).append(" ms, ").append(s[2]).append(" failed; decoded consumed ").append(s[3]).append(" bytes; max ").append(s[4]).append(" bytes.");}
        summary.append("\nChange index: ").append(changeStatus).append(". Publication: ").append(changePublication);
        return summary.toString();
    }
    /** Synthetic wire assertions use the same counters reported by metrics(). */
    long[] fixtureAiReadStats(){
        if(connections==LIVE_CONNECTION)throw new IllegalStateException("fixture metrics only");
        long[] values=stages.get("AI stage literal readback");
        return values==null?new long[5]:values.clone();
    }
    interface ConnectionFactory { HttpsURLConnection open(URL url) throws IOException; }
    static final String STAGED_TEST_WORKBOOK = "BFRevivedAiSyntheticWorkbook";
    private static final ConnectionFactory LIVE_CONNECTION = url -> (HttpsURLConnection) url.openConnection();
    private final AuthorizedToken auth;
    private final ConnectionFactory connections;
    private final R79BulkUpload.Pacer pacer;
    private final boolean foregroundAi;
    private final boolean observedRevisions;
    private final boolean readOnly;
    public GoogleSheetsTransport(String approvedTrackerId, AuthorizedToken auth){
        this(approvedTrackerId,auth,LIVE_CONNECTION,PACER,false);
    }
    GoogleSheetsTransport(String approvedTrackerId,AuthorizedToken auth,ConnectionFactory connections,R79BulkUpload.Pacer pacer){
        this(approvedTrackerId, auth, connections, pacer, false);
    }

    GoogleSheetsTransport(String approvedTrackerId, AuthorizedToken auth, ConnectionFactory connections,
            R79BulkUpload.Pacer pacer, boolean foregroundAi) {
        this(approvedTrackerId, auth, connections, pacer, foregroundAi, foregroundAi && connections == LIVE_CONNECTION);
    }

    GoogleSheetsTransport(String approvedTrackerId, AuthorizedToken auth, ConnectionFactory connections,
            R79BulkUpload.Pacer pacer, boolean foregroundAi, boolean observedRevisions) {
        this(approvedTrackerId,auth,connections,pacer,foregroundAi,observedRevisions,false);
    }
    GoogleSheetsTransport(String approvedTrackerId, AuthorizedToken auth, ConnectionFactory connections,
            R79BulkUpload.Pacer pacer, boolean foregroundAi, boolean observedRevisions, boolean readOnly) {
        if (BuildConfig.CAPTURE_ONLY) throw new IllegalArgumentException("Capture-only build cannot access Sheets");
        if (!TrackerTarget.isId(approvedTrackerId) || !TrackerBinding.permits(approvedTrackerId)) {
            throw new IllegalArgumentException("Invalid approved tracker ID");
        }
        this.auth=Objects.requireNonNull(auth);
        this.connections=Objects.requireNonNull(connections);
        this.pacer=Objects.requireNonNull(pacer);
        this.foregroundAi=foregroundAi;
        this.observedRevisions=observedRevisions;
        this.readOnly=readOnly;
        trackerId=approvedTrackerId;
        spreadsheet="https://sheets.googleapis.com/v4/spreadsheets/"+approvedTrackerId;
        driveFile="https://www.googleapis.com/drive/v3/files/"+approvedTrackerId+"?fields=id%2Cversion%2Ctrashed";
        base=rangeUrl("A:L");
    }
    static GoogleSheetsTransport approvedForeground(String tracker, String token, Collection<String> scopes,
            String picked, boolean picker) throws IOException {
        if (!TrackerBinding.APPROVED.equals(tracker) || !TrackerBinding.permits(tracker) || token == null || token.isEmpty()
            || !TrackerGrant.allowed(tracker, scopes, picked, picker)) {
            throw new IOException("AI publication requires the designated tracker grant");
        }
        return new GoogleSheetsTransport(tracker, () -> token, LIVE_CONNECTION, PACER, true);
    }

    /** Archive-only grant: same exact per-file authorization, GET-only transport. */
    static GoogleSheetsTransport approvedArchive(String tracker,String token,Collection<String> scopes,String picked)throws IOException {
        if (!TrackerBinding.APPROVED.equals(tracker)||!TrackerBinding.permits(tracker)||token==null||token.isEmpty()
            ||!TrackerGrant.allowed(tracker,scopes,picked,true))throw new IOException("Archive requires designated tracker grant");
        return new GoogleSheetsTransport(tracker,()->token,LIVE_CONNECTION,PACER,true,true,true);
    }

    private boolean segmentedFixture;
    void enableSegmentedLifecycleFixture() throws IOException {
        AiStageJson.require(connections!=LIVE_CONNECTION&&foregroundAi&&observedRevisions&&TrackerBinding.PRIVATE_ACCEPTANCE&&"BFRevivedAcceptanceFixture".equals(trackerId),"segmented lifecycle fixture is not authorized");
        segmentedFixture=true;literalWindow.enableWideGroups();
    }
    boolean segmentedLifecycleFixture(){return segmentedFixture;}

    boolean foregroundAiEnabled() { return foregroundAi; }
    boolean usesLiveForegroundAi() { return foregroundAi && connections == LIVE_CONNECTION; }
    boolean usesObservedRevisions() { return observedRevisions; }

    String retainAfterAi(R80BulkIndex index, long verifiedRevision) {
        return retainAfterAi(index,verifiedRevision,null);
    }
    String retainSegmentedAfterAi(R80BulkIndex.LocalCheckpoint source,long verifiedRevision){
        return retainAfterAi(source.index,verifiedRevision,source);
    }
    private String retainAfterAi(R80BulkIndex index,long verifiedRevision,R80BulkIndex.LocalCheckpoint original){
        if (!foregroundAi || indexFile == null || index.writes() != 0 || verifiedRevision < index.version()
            || (!observedRevisions && verifiedRevision == index.version())) return "";
        try {
            // The publisher has verified the source and its managed destinations.
            if (revision() != verifiedRevision) return "";
            byte[] saved;
            if(original!=null)saved=original.retain(verifiedRevision);
            else{index.version(verifiedRevision);saved=index.encodeCheckpoint(trackerId);}
            indexFile.write(saved);
            rememberIndex(index);
            return AiStageJson.digest(saved);
        } catch (IOException | RuntimeException ignored) {
            return "";
        }
    }

    private String rangeUrl(String cells){
        try{return spreadsheet+"/values/"+URLEncoder.encode("'"+SheetsSnapshot.TAB+"'!"+cells,"UTF-8").replace("+","%20");}
        catch(UnsupportedEncodingException e){throw new AssertionError(e);}
    }

    AiStagedPublisher.Receipt publishStagedAi(AiStagePlan plan, AiStagedPublisher.Journal journal) throws IOException {
        if (connections == LIVE_CONNECTION || !targets(STAGED_TEST_WORKBOOK)) {
            throw new IOException("AI staging is available only with the simulated Sheets connection");
        }
        return AiStagedPublisher.publish(plan, stageBackend(plan.source, false), journal);
    }

    AiStageSheetsBackend foregroundStageBackend(String source) throws IOException {
        return foregroundStageBackend(source, null);
    }

    AiStageSheetsBackend foregroundStageBackend(String source, R80BulkIndex index) throws IOException {
        if (!foregroundAi) throw new IOException("Foreground AI publication is not authorized");
        return stageBackend(source, true, index);
    }
    AiStageSheetsBackend cachedUnchangedBackend(String source,R80BulkIndex index)throws IOException{
        if(!foregroundAi||index==null)throw new IOException("Foreground AI publication is not authorized");
        return stageBackend(source,true,index,true);
    }

    /** Native foreground wire adapter, restricted to injected private acceptance
     * fixtures. Never a production capability or authorization grant. */
    AiStageSheetsBackend.CompactWriteSession compactForegroundFixture(java.io.File dir,int pointerId,byte[] checkpoint,String scope)throws IOException{
        return compactForegroundFixture(dir,pointerId,checkpoint,scope,null);
    }
    AiStageSheetsBackend.CompactWriteSession compactForegroundFixture(java.io.File dir,int pointerId,byte[] checkpoint,String scope,Map<?,?> candidate)throws IOException{
        return compactForegroundFixture(dir,pointerId,checkpoint,scope,candidate,candidate!=null&&AiCompactPublication.foregroundCandidate(candidate));
    }
    AiStageSheetsBackend.CompactWriteSession compactForegroundFixture(java.io.File dir,int pointerId,byte[] checkpoint,String scope,Map<?,?> candidate,boolean schema)throws IOException{
        if(connections==LIVE_CONNECTION||!foregroundAi||!observedRevisions||!TrackerBinding.PRIVATE_ACCEPTANCE||!"BFRevivedAcceptanceFixture".equals(trackerId)||checkpoint==null)
            throw new IOException("Compact foreground fixture is not authorized");
        R80BulkIndex index=R80BulkIndex.decodeLocalCheckpoint(checkpoint,trackerId,scope);
        if(!index.canReuseProjection(R88Projection.digest(index.projection()),index.version()))throw new IOException("Compact source checkpoint is unverified");
        String source=AiStageJson.digest(checkpoint);
        if(candidate!=null){AiStageJson.require(source.equals(candidate.get("source_sha256")),"compact source digest binding");AiForegroundStage.verifyCompactLogicalSource(index,candidate);}
        return foregroundStageBackend(source,index).compactForegroundFixtureWriter(dir,pointerId,additions->{
            List<AiStagePlan.Grid> grids=new ArrayList<>();for(AiCompactBundle.Grid g:additions)grids.add(new AiStagePlan.Grid(g.id,g.rows,g.cols,g.owner));
            createAiStageGrids(grids,candidate!=null&&AiSegmentedBundle.isSegmented(candidate.get("schema"))?AiSegmentedBundle.MAX_SEGMENTS:AiStagePlan.NAMES.size());
        },schema);
    }

    /** Production-compatible, read-only capacity planning. No new writer is
     * acquired and the normal V95 publication entry point is not changed. */
    AiCompactPublication.Plan previewSegmented(java.io.File dir,byte[] checkpoint,String scope)throws IOException{
        boolean privateFixture=connections!=LIVE_CONNECTION&&TrackerBinding.PRIVATE_ACCEPTANCE&&"BFRevivedAcceptanceFixture".equals(trackerId);
        AiStageJson.require(foregroundAi&&observedRevisions&&TrackerBinding.APPROVED.equals(trackerId)&&TrackerBinding.permits(trackerId)&&(usesLiveForegroundAi()||privateFixture)&&checkpoint!=null,"segmented preview binding");
        R80BulkIndex index=R80BulkIndex.decodeLocalCheckpoint(checkpoint,trackerId,scope);
        AiStageJson.require(index.canReuseProjection(R88Projection.digest(index.projection()),index.version()),"segmented preview checkpoint unverified");
        String source=AiStageJson.digest(checkpoint);
        AiStageSheetsBackend backend=foregroundStageBackend(source,index);
        int pointer=AiForegroundStage.pointerId(backend.inspectFresh().grids);
        try(AiStageSheetsBackend.CompactReadSession reader=backend.compactForegroundPreviewReader(dir,pointer)){
            AiCompactBundle.Observation before=reader.inspect();reader.verifyBoundSource(before);
            Map<?,?> old=AiManifestAndroidDecoder.decode(before.pointer);
            AiPackedBundle.Proof prior=AiPackedBundle.verifyPrior(old,reader);
            AiStageJson.require(prior.foreground&&before.same(prior.observed),"segmented preview prior changed");
            Map<String,List<List<String>>> tables=AiInventorySnapshot.foregroundTables(index);
            AiCompactPublication.Plan plan=AiSegmentedPlanner.plan(prior,before,reader,tables,"fg-"+index.version()+"-"+source.substring(0,12),index.version());
            reader.verifyBoundSource(before);
            return plan;
        }
    }

    static final class SegmentedReceipt {
        final String pointer,checkpoint;final long revision;
        SegmentedReceipt(String pointer,long revision,String checkpoint){this.pointer=pointer;this.revision=revision;this.checkpoint=checkpoint;}
    }
    SegmentedReceipt verifySegmentedUnchanged(java.io.File dir,byte[] checkpoint,String scope)throws IOException{
        AiStageJson.require(segmentedFixture&&checkpoint!=null,"segmented unchanged fixture binding");
        R80BulkIndex.LocalCheckpoint original=new R80BulkIndex.LocalCheckpoint(checkpoint,trackerId,scope);
        R80BulkIndex index=original.index;
        List<List<String>> projection=index.projection();
        String rosterDigest=R88Projection.digest(projection);
        AiStageJson.require(index.canReuseProjection(rosterDigest,index.version()),"segmented unchanged checkpoint unverified");
        AiStageSheetsBackend backend=foregroundStageBackend(AiStageJson.digest(checkpoint),index);
        int pointer=AiForegroundStage.pointerId(backend.inspectFresh().grids);
        try(AiStageSheetsBackend.CompactReadSession reader=backend.compactForegroundPreviewReader(dir,pointer)){
            AiCompactBundle.Observation before=reader.inspect();Map<?,?> manifest=AiManifestAndroidDecoder.decode(before.pointer);
            if(!AiSegmentedBundle.LIVE_VERSION.equals(manifest.get("schema")))return null;
            long previousRevision=AiCompactBundle.num(manifest.get("source_revision"));
            AiStageJson.require(previousRevision>0&&previousRevision<=before.revision,"segmented unchanged source revision");
            if(!AiSegmentedBundle.mayMatchRoster(manifest,projection.get(0).get(4),rosterDigest))return null;
            Map<String,List<List<String>>> tables=AiForegroundStage.metadataAt(AiInventorySnapshot.foregroundTables(index),previousRevision);
            // Reject impossible unchanged candidates before full source and prior-grid scans.
            // The caller must use previewSegmented for a new plan, which independently
            // re-proves source, prior contents, retained rows and observation.
            if(!AiSegmentedBundle.mayMatchMetadata(manifest,tables.get("Metadata")))return null;
            reader.verifyBoundSource(before);AiPackedBundle.Proof prior=AiPackedBundle.verifyPrior(manifest,reader);
            AiStageJson.require(before.same(prior.observed)&&prior.revision==previousRevision,"segmented unchanged observation moved");
            if(!tables.keySet().equals(prior.tables.keySet()))return null;
            for(Map.Entry<String,List<List<String>>> entry:tables.entrySet()){
                Map<?,?> ref=prior.tables.get(entry.getKey());List<List<String>> rows=entry.getValue();
                if(AiCompactBundle.num(ref.get("rows"))!=rows.size()||AiCompactBundle.num(ref.get("cols"))!=rows.get(0).size()||!AiStagePlan.tableDigest(rows).equals(ref.get("sha256")))return null;
            }
            reader.verifyBoundSource(before);
            bindSegmentedChanges(index,before.pointer,manifest,before.revision);
            return new SegmentedReceipt(before.pointer,before.revision,retainSegmentedAfterAi(original,before.revision));
        }
    }

    void verifyAiDestination() throws IOException {
        if(segmentedFixture){
            // Admission of the historical pointer only. The lifecycle separately
            // proves the exact current ledger/roster before any publication.
            AiStageSheetsBackend initial=stageBackend("",true);
            AiForegroundStage.Planning planning=R112StableRead.prove(1,initial::observedRevision,at->{
                AiStagedPublisher.Inspection observed=initial.inspectFresh();R112StableRead.sameRevision(at,observed.revision);
                int pointer=AiForegroundStage.pointerId(observed.grids);
                return new AiForegroundStage.Planning(observed,pointer,initial.pointer(pointer));
            });
            Map<?,?> manifest=AiManifestAndroidDecoder.decode(planning.oldPointer);
            String source=AiCompactBundle.hash(manifest.get("source_sha256"));
            try(AiStageSheetsBackend.CompactReadSession reader=foregroundStageBackend(source).compactForegroundPreviewReader(null,planning.pointer)){
                AiPackedBundle.verifyPrior(manifest,reader);
            }
            return;
        }
        if (TrackerBinding.PRIVATE_ACCEPTANCE || foregroundAi) {
            AiStageSheetsBackend backend = stageBackend("", true);
            if(observedRevisions){AiForegroundStage.stablePlanning(backend,1);return;}
            AiStagedPublisher.Inspection workbook = backend.inspect();
            int pointer = AiForegroundStage.pointerId(workbook.grids);
            AiStagePlan.active(backend.pointer(pointer), workbook.grids);
            if (backend.inspect().revision != workbook.revision) {
                throw new IOException("AI workbook changed during the preflight");
            }
        }
    }

    private AiStageSheetsBackend stageBackend(String source, boolean foreground) {
        return stageBackend(source, foreground, null);
    }

    private AiStageSheetsBackend stageBackend(String source, boolean foreground, R80BulkIndex index) {
        return stageBackend(source,foreground,index,false);
    }
    private AiStageSheetsBackend stageBackend(String source, boolean foreground, R80BulkIndex index,boolean cachedProof) {
        return new AiStageSheetsBackend(trackerId, source, new AiStageSheetsBackend.Sheets() {
            @Override public long revision() throws IOException { return GoogleSheetsTransport.this.revision(); }

            @Override public JSONObject metadata() throws IOException {
                return stageRequest("GET", "?fields=" + encode(foreground ? AiStageSheetsBackend.FOREGROUND_FIELDS
                    : AiStageSheetsBackend.METADATA_FIELDS), null,
                    "AI stage metadata");
            }

            @Override public JSONObject read(String range) throws IOException {
                return readRanges(Collections.singletonList(range));
            }

            @Override public JSONObject readRanges(List<String> ranges) throws IOException {
                StringBuilder query=new StringBuilder("?fields=").append(encode(AiStageSheetsBackend.READ_FIELDS));
                for(String range:ranges)query.append("&ranges=").append(encode(range));
                return stageRequest("GET",query.toString(),null,"AI stage literal readback");
            }

            @Override public List<List<List<String>>> readLiteralRanges(List<String> ranges,List<R115LiteralStream.AiRange> specs)throws IOException{
                StringBuilder query=new StringBuilder("?fields=").append(encode(AiStageSheetsBackend.READ_FIELDS));
                for(String range:ranges)query.append("&ranges=").append(encode(range));
                try{return request("GET",spreadsheet+query,null,"AI stage literal readback",20_000,
                    in->R115LiteralStream.parseAi(in,trackerId,specs));}
                catch(JSONException e){throw new IOException("Invalid AI stage response",e);}
            }

            @Override public void write(byte[] payload) throws IOException {
                stageRequest("POST", "/values:batchUpdateByDataFilter", payload, "AI stage RAW write");
            }

            @Override public void verifySource(long revision) throws IOException {
                if(index==null)throw new IOException("AI source checkpoint unavailable");
                verifyPublicationSource(index,index.projection(),revision,cachedProof);
            }
        }, foreground, foreground && observedRevisions,()->ledgerGrouping.getAsBoolean());
    }

    void createAiStageGrids(List<AiStagePlan.Grid> additions) throws IOException {
        createAiStageGrids(additions,AiStagePlan.NAMES.size());
    }

    private void createAiStageGrids(List<AiStagePlan.Grid> additions,int limit) throws IOException {
        if (!foregroundAi || additions.isEmpty() || additions.size() > limit) {
            throw new IOException("AI grid creation is not authorized");
        }
        try {
            JSONArray requests = new JSONArray();
            for (AiStagePlan.Grid grid : additions) {
                if (!grid.owner.matches("stage:[A-Za-z0-9_-]{1,64}")) throw new IOException("Invalid new AI grid");
                JSONObject properties = new JSONObject().put("sheetId", grid.id)
                    .put("title", AiStageSheetsBackend.stageTitle(grid.id, grid.owner)).put("hidden", true)
                    .put("gridProperties", new JSONObject().put("rowCount", grid.rows).put("columnCount", grid.cols));
                requests.put(new JSONObject().put("addSheet", new JSONObject().put("properties", properties)));
                JSONObject metadata = new JSONObject().put("metadataKey", AiStageSheetsBackend.OWNER_KEY)
                    .put("metadataValue", grid.owner).put("visibility", "DOCUMENT")
                    .put("location", new JSONObject().put("sheetId", grid.id));
                requests.put(new JSONObject().put("createDeveloperMetadata", new JSONObject().put("developerMetadata", metadata)));
            }
            byte[] payload = new JSONObject().put("requests", requests).toString().getBytes(StandardCharsets.UTF_8);
            stageRequest("POST", ":batchUpdate", payload, "AI stage grid creation");
        } catch (JSONException e) {
            throw new IOException("Invalid AI grid creation request", e);
        }
    }

    private JSONObject stageRequest(String method, String suffix, byte[] body, String stage) throws IOException {
        try {
            return request(method, spreadsheet + suffix, body, stage, 20_000);
        } catch (JSONException e) {
            throw new IOException("Invalid AI stage response", e);
        }
    }
    /** Bounded read-only connection check. */
    public List<String> readHeader()throws IOException{
        return R83HeaderCheck.read(cells->readRawRange(cells,true),
            cells->R81RawReadback.alternate(readValues(cells,"FORMULA","alternate header",R81RawReadback.ALTERNATE_TIMEOUT_MS)));
    }
    boolean targets(String id){return trackerId.equals(id);}
    boolean attemptedWrite(){return posts>0;
    }
    @Override public List<List<String>> readOwnedTab()throws IOException{
        List<List<String>> rows=readRange("A:L");
        for(List<String> row:rows)if(row.size()!=SheetsSnapshot.HEADER.size())throw new IOException("Unexpected owned tab row shape");
        return rows;
    }
    @Override public List<List<String>> readForSnapshots(Set<String> ids)throws IOException{
        return PagedSheetRead.scan(gridRows(),ids,(start,end)->readRange("A"+start+":L"+end));
    }
    @Override public void visitOwnedRows(PagedSheetRead.Visitor visitor)throws IOException{
        PagedSheetRead.visit(gridRows(),(start,end)->readRange("A"+start+":L"+end),visitor);
    }
    private long revision()throws IOException{
        if(revisionUnavailable)return -1;
        try{
            JSONObject file=request("GET",driveFile,null);
            if(file.optBoolean("trashed",true)||!driveFile.startsWith("https://www.googleapis.com/drive/v3/files/"+file.optString("id","")+"?"))throw new IOException("Tracker revision identity mismatch");
            long version=Long.parseLong(file.optString("version",""));
            if(version<=0)throw new IOException("Tracker revision unavailable");
            revisions.add(version);return version;
        }catch(SheetsRateLimit | AiStagedPublisher.WorkStopped stopped){throw stopped;}
        catch(IOException unavailable){
            // Observed proof cannot proceed across a lost revision read. Preserve
            // typed transport failures so a later authorized worker can reconcile.
            if(observedRevisions&&SheetsTransientFailure.retryable(unavailable))throw unavailable;
            revisionUnavailable=true;return -1;
        }
        catch(JSONException|NumberFormatException unavailable){revisionUnavailable=true;return -1;}
    }
    @Override public R80BulkIndex readBulkIndex(String scope)throws IOException{
        long before=revision();
        // Drive can report the same version across visible edits. A fresh
        // literal scan must precede planning appends in this mode.
        R80BulkIndex cached=observedRevisions?null:takeIndex(scope,before);
        if(cached!=null){
            try{
                if(verifyBoundedTail(cached)&&revision()==before){
                    // New operation starts with a fresh write counter.
                    cached.resetWrites();
                    indexMode="revision-checked compact index";cacheLookup=cacheLookup.endsWith("disk")?"hit disk":"hit memory";
                    return cached;
                }
                cacheLookup="tail or revision changed";
            }catch(SheetsRateLimit limited){throw limited;}
            catch(IOException stale){cacheLookup="tail read failed";/* authoritative scan below */}
            before=revision();
        }
        if(observedRevisions){
            final int[] scans={0};
            R80BulkIndex observed=R94Reconcile.readObservedIndex(before,this::revision,()->{
                scans[0]++;
                indexMode="full history scan (observed attempt "+scans[0]+")";
                R80BulkIndex fresh=new R80BulkIndex(scope);
                visitLiteralHistory(fresh::observe);
                return fresh;
            });
            indexMode+=" ("+observed.lastRow()+" rows, "+observed.fieldCount()+" latest fields)";
            return observed;
        }
        R80BulkIndex index=new R80BulkIndex(scope);
        indexMode="full history scan";
        PagedSheetRead.visit(gridRows(),R85HistoryRead.RAW_PAGE,(a,b)->readRawRange("A"+a+":L"+b,false,true),index::observe);
        long after=revision();
        if(before>0&&after>0&&before!=after)throw new IOException("Tracker changed during history scan");
        index.version(before>0&&before==after?after:-1);
        indexMode+=" ("+index.lastRow()+" rows, "+index.fieldCount()+" latest fields)";
        return index;
    }
    @Override public boolean membershipEnabled(){return true;}
    @Override public void beginIndexedWrites(R80BulkIndex index)throws IOException{
        if(observedRevisions){
            long verified=R112StableRead.prove(index.version(),this::revision,at->{
                // The plan still binds the original full history. A delayed revision
                // may be adopted only after the same literal history is proven.
                if(preAppendVerifiedRevision>0&&at!=preAppendVerifiedRevision)
                    verifyPublicationSource(index,index.projection(),at);
                else if(at!=index.version()&&!exactLedger(index))throw new IOException("Literal source ledger mismatch");
                return at;
            });
            if(verified!=index.version()){index.version(verified);index.projectionProof("");}
        }else if(index.version()>0&&revision()!=index.version())throw new IOException("Tracker changed before publication");
    }
    private R160WorkbookBudget capacityBudget(long expectedRevision)throws IOException{
        // Use the complete workbook metadata (including inactive/hidden grids).
        // No mutation or blind rebase if the exact observed source moves.
        if(expectedRevision<=0||revision()!=expectedRevision)throw new IOException("Tracker changed before publication");
        try{
            JSONObject meta=stageRequest("GET","?fields="+encode(AiStageSheetsBackend.FOREGROUND_FIELDS),null,"workbook capacity metadata");
            if(!trackerId.equals(meta.getString("spreadsheetId")))throw new IOException("Invalid workbook capacity metadata");
            JSONArray tabs=meta.getJSONArray("sheets");List<R160WorkbookBudget.Grid> grids=new ArrayList<>();
            for(int i=0;i<tabs.length();i++){
                JSONObject p=tabs.getJSONObject(i).getJSONObject("properties");
                if(!"GRID".equals(p.getString("sheetType")))throw new IOException("Invalid workbook capacity metadata");
                JSONObject g=p.getJSONObject("gridProperties");
                grids.add(new R160WorkbookBudget.Grid(p.getInt("sheetId"),p.getString("title"),g.getInt("rowCount"),g.getInt("columnCount")));
            }
            R160WorkbookBudget budget=R160WorkbookBudget.inspect(grids);
            if(revision()!=expectedRevision)throw new IOException("Tracker changed before publication");
            return budget;
        }catch(JSONException e){throw new IOException("Invalid workbook capacity metadata",e);}
    }
    @Override public void preflightIndexedCapacity(R80BulkIndex index,List<List<List<String>>> plan,R86Membership manifest)throws IOException{
        if(!foregroundAi||!observedRevisions)return;
        long inserted=0;for(List<List<String>> part:plan)inserted+=part.size();
        int roster=manifest==null?0:index.plannedRosterRows(plan,manifest);
        capacityBudget(index.version()).reserve(index.lastRow(),inserted,roster);
    }
    @Override public void appendIndexed(R80BulkIndex index,List<List<String>> rows)throws IOException{
        deleteIndexFile();
        final String predicted="A"+(index.lastRow()+1)+":L"+(index.lastRow()+rows.size());
        R80BulkIndex.appendConfirmed(index,rows,new R80BulkIndex.AppendIO(){
            public String append(List<List<String>> batch)throws IOException{
                JSONObject updates=GoogleSheetsTransport.this.append(batch).optJSONObject("updates");
                if(updates==null)return null;
                String range=SheetsWriter.readbackCells(updates.optString("updatedRange"),batch.size());
                if(range==null||updates.optInt("updatedRows",-1)!=batch.size())return null;
                if(journal!=null&&predicted.equals(range))
                    journal.save(new R81RawReadback.Receipt(range,R81RawReadback.digest(batch)).encode());
                return range;
            }
            public List<List<String>> read(String cells)throws IOException{return readRawRange(cells);}
            public List<List<String>> readRetry(String cells)throws IOException{return readAlternateRange(cells);}
        });
        if(journal!=null)journal.clear();
    }
    private boolean verifyBoundedTail(R80BulkIndex index)throws IOException{
        return R94Reconcile.tail(index.lastRow(),gridRows(),index.tail(),
            (a,b)->readRawRange("A"+a+":L"+b,a==1&&b==1,a!=1||b!=1));
    }
    private java.util.function.BooleanSupplier ledgerGrouping = R89ReadBatch::canGroupHistory;
    void fixtureLedgerGrouping(java.util.function.BooleanSupplier sample){
        if(connections==LIVE_CONNECTION)throw new IllegalStateException("Live heap policy cannot be overridden");
        ledgerGrouping=Objects.requireNonNull(sample);
    }
    private final PagedSheetRead.AdaptiveWindow literalWindow=new PagedSheetRead.AdaptiveWindow(R85HistoryRead.RAW_PAGE);
    private String literalGroupFallback="none";
    private void visitLiteralHistory(PagedSheetRead.Visitor visitor)throws IOException{
        PagedSheetRead.visitAdaptiveGrouped(gridRows(),R85HistoryRead.RAW_PAGE,
            (a,b)->readRawRange("A"+a+":L"+b,false,true),this::readLiteralHistoryPages,ledgerGrouping,literalWindow,visitor);
    }
    private List<List<List<String>>> readLiteralHistoryPages(List<R89ReadBatch.Range> ranges)throws IOException{
        if(ranges.isEmpty()||ranges.size()>(segmentedFixture?R89ReadBatch.WIDE_HISTORY_GROUP:R89ReadBatch.HISTORY_GROUP))throw new IOException("Invalid raw grouped range");
        if(ranges.size()==1){
            R89ReadBatch.Range r=ranges.get(0);
            return Collections.singletonList(readRawRange("A"+r.first+":L"+r.last,false,true));
        }
        String fields="spreadsheetId,sheets(properties(title),data(startRow,startColumn,rowData(values(userEnteredValue))))";
        StringBuilder url=new StringBuilder(spreadsheet+"?fields="+encode(fields));
        for(R89ReadBatch.Range r:ranges)url.append("&ranges=").append(encode(r.a1(SheetsSnapshot.TAB,"L")));
        try{
            if(!segmentedFixture)return request("GET",url.toString(),null,"raw history grouped",R89ReadBatch.HISTORY_TIMEOUT,
                in->R115LiteralStream.parse(R115LiteralStream.bounded(in,R89ReadBatch.HISTORY_GROUP_BYTES),trackerId,ranges));
            long[] decoded={0};
            List<List<List<String>>> pages=request("GET",url.toString(),null,"raw history grouped",R89ReadBatch.HISTORY_TIMEOUT,in->{
                R194ResponseMeter sample=new R194ResponseMeter(in);
                List<List<List<String>>> result=R115LiteralStream.parseWideHistory(sample,trackerId,ranges);
                decoded[0]=sample.bytes();return result;
            });
            literalWindow.observeGroup(ranges,pages,decoded[0]);
            return pages;
        }
        catch(PagedSheetRead.TooLarge|SocketTimeoutException bounded){
            literalGroupFallback=bounded instanceof PagedSheetRead.TooLarge?"response size limit":"request timeout";
            throw bounded;
        }
        catch(JSONException e){throw new IOException("Invalid raw grouped response",e);}
    }
    /** Explicit read-only acquisition; never called by Sync All or retry. The
     * caller must supply a private app-owned destination and authorized transport. */
    R161LedgerArchive.Receipt archiveLiteralLedger(java.io.File target)throws IOException{
        AiStageJson.require(readOnly&&foregroundAi&&observedRevisions&&TrackerBinding.APPROVED.equals(trackerId)&&TrackerBinding.permits(trackerId),"archive read-only tracker binding");
        return R161LedgerArchive.acquire(target,new R161LedgerArchive.Source(){
            public R161LedgerArchive.Observation inspect()throws IOException{
                long before=revision();
                try{
                    JSONObject meta=stageRequest("GET","?fields="+encode("spreadsheetId,sheets(properties(sheetId,title,sheetType,gridProperties(rowCount,columnCount)))"),null,"archive source metadata");
                    AiStageJson.require(trackerId.equals(meta.getString("spreadsheetId")),"archive tracker identity");
                    JSONArray tabs=meta.getJSONArray("sheets");R161LedgerArchive.Observation found=null;
                    for(int i=0;i<tabs.length();i++){
                        JSONObject p=tabs.getJSONObject(i).getJSONObject("properties");if(!SheetsSnapshot.TAB.equals(p.getString("title")))continue;
                        AiStageJson.require(found==null&&"GRID".equals(p.getString("sheetType")),"archive grid identity");JSONObject g=p.getJSONObject("gridProperties");
                        found=new R161LedgerArchive.Observation(trackerId,p.getInt("sheetId"),g.getInt("rowCount"),g.getInt("columnCount"),before);
                    }
                    AiStageJson.require(found!=null&&revision()==before,"archive source observation moved");return found;
                }catch(JSONException e){throw new IOException("archive source metadata",e);}
            }
            public void scan(PagedSheetRead.Visitor visitor)throws IOException{visitLiteralHistory(visitor);}
        });
    }

    /** Read-only native metadata and pointer proof; no raw cell contents except the pointer. */
    R173CleanupEvidence.Observation cleanupObservation()throws IOException{
        AiStageJson.require(readOnly&&foregroundAi&&observedRevisions&&TrackerBinding.APPROVED.equals(trackerId)&&TrackerBinding.permits(trackerId),"cleanup read-only binding");
        AiStageSheetsBackend backend=stageBackend("",true);
        AiStagedPublisher.Inspection observed=backend.inspectFresh();
        int pointer=AiForegroundStage.pointerId(observed.grids);
        String value=backend.pointer(pointer);
        Set<Integer> active=new TreeSet<>();
        for(AiStagePlan.ActiveTable table:AiStagePlan.active(value,observed.grids).values())active.add(table.grid.id);
        JSONObject nativeMeta=stageRequest("GET","?includeGridData=false",null,"cleanup native dependency metadata");
        try{
            AiStageJson.require(trackerId.equals(nativeMeta.getString("spreadsheetId")),"cleanup native tracker identity");
            // Reject an unexpected grid payload rather than exporting account cells.
            JSONArray tabs=nativeMeta.getJSONArray("sheets");
            for(int i=0;i<tabs.length();i++){
                JSONObject tab=tabs.getJSONObject(i);
                AiStageJson.require(!tab.has("data")||(tab.optJSONArray("data")!=null&&tab.getJSONArray("data").length()==0),"cleanup native grid data unexpected");
            }
            backend.verifyCleanupMetadata(nativeMeta,observed.grids);
        }catch(JSONException e){throw new IOException("cleanup native metadata",e);}
        AiStageJson.require(revision()==observed.revision,"cleanup native observation moved");
        List<R173CleanupEvidence.Grid> grids=new ArrayList<>();
        for(AiStagePlan.Grid grid:observed.grids)grids.add(new R173CleanupEvidence.Grid(grid.id,grid.rows,grid.cols,grid.owner));
        return new R173CleanupEvidence.Observation(observed.revision,pointer,value,nativeMeta.toString(),grids,active);
    }

    private boolean exactLedger(R80BulkIndex index)throws IOException{
        // Current-scale private segmented proofs need only the ordered digest,
        // not materialized page rows. Keep smaller and legacy paths unchanged.
        if(segmentedFixture&&observedRevisions&&index.lastRow()>=R217HistoryScan.SEGMENTED_MIN_ROWS)
            return exactStreamedLedger(index);
        R80BulkIndex.HistoryProof proof=new R80BulkIndex.HistoryProof();
        if(observedRevisions)visitLiteralHistory(proof::observe);
        else PagedSheetRead.visit(gridRows(),R85HistoryRead.RAW_PAGE,
            (a,b)->readRawRange("A"+a+":L"+b,false,true),proof::observe);
        return proof.matches(index);
    }

    private boolean exactCachedLedger(R80BulkIndex index)throws IOException{
        // Legacy cached proof retains its original policy; the exactLedger
        // dispatcher also supports large private segmented proofs.
        if(index.lastRow()<R217HistoryScan.MIN_GRID||segmentedFixture||readOnly||!observedRevisions)return exactLedger(index);
        return exactStreamedLedger(index);
    }
    private boolean exactStreamedLedger(R80BulkIndex index)throws IOException{
        int count=gridRows();
        return R217HistoryScan.scan(count,page->{
            String fields="spreadsheetId,sheets(properties(title),data(startRow,startColumn,rowData(values(userEnteredValue))))";
            String url=spreadsheet+"?ranges="+encode("'"+SheetsSnapshot.TAB+"'!A"+page.first+":L"+page.last)+"&fields="+encode(fields);
            try{request("GET",url,null,"raw history streamed proof",R89ReadBatch.HISTORY_TIMEOUT,in->{
                R115LiteralStream.parseHistoryProof(in,trackerId,page);return true;
            });}catch(JSONException e){throw new IOException("Invalid literal history response",e);}
        }).matches(index);
    }
    private void verifyPublicationSource(R80BulkIndex index,List<List<String>> rows,long expected)throws IOException{
        verifyPublicationSource(index,rows,expected,false);
    }
    private void verifyPublicationSource(R80BulkIndex index,List<List<String>> rows,long expected,boolean cachedProof)throws IOException{
        if(expected<index.version())throw new IOException("AI revision regressed");
        checkSourceRevision(expected,"Source revision changed before verification");
        if(!(cachedProof?exactCachedLedger(index):exactLedger(index)))throw new IOException("Literal source ledger mismatch");
        R88Projection.IO io=projectionReader();
        int capacity=io.capacity();
        if(capacity<rows.size()||!rows.equals(R88Projection.validate(R88Projection.readAll(io,capacity),index.scope)))
            throw new IOException("Literal source roster mismatch");
        checkSourceRevision(expected,"Source revision changed during verification");
    }
    private void checkSourceRevision(long expected,String message)throws IOException{
        long seen=revision();
        if(seen<expected)throw new IOException("Source revision unavailable or regressed");
        if(seen!=expected)throw new AiStagedPublisher.ObservationMoved(message,seen);
    }
    @Override public void finishBulkIndex(R80BulkIndex index)throws IOException{
        projectionReady=false;
        final long before=index.version();final int writes=index.writes();
        if(before<=0){cacheAdmission="revision unavailable";index.changeCapture=null;return;}
        try{
            R94Reconcile.Result result=observedRevisions
                ?R94Reconcile.proveObserved(before,this::revision,()->exactLedger(index))
                :R94Reconcile.prove(before,writes,this::revision,()->verifyBoundedTail(index),()->exactLedger(index));
            revisionAccounting="before "+before+", after "+result.revision+", confirmed appends "+writes;
            cacheAdmission=result.reason;
            if(!result.publication){index.changeCapture=null;changeStatus="UNVERIFIED: ledger proof failed";clearBulkIndex();deleteIndexFile();return;}
            // A new revision must not inherit an old projection proof.
            if(result.revision!=before||!result.cache)index.projectionProof("");
            index.version(result.revision);index.resetWrites();projectionReady=true;
            if(observedRevisions)saveChanges(index);
            if(result.cache&&!observedRevisions){rememberIndex(index);saveIndexFile(index);}
            else{clearBulkIndex();deleteIndexFile();}
        }catch(IOException|RuntimeException ignored){index.changeCapture=null;changeStatus="UNVERIFIED: ledger proof failed";clearBulkIndex();deleteIndexFile();cacheAdmission="ledger proof failed";}
    }
    @Override public void recoverPendingProjection(R80BulkIndex index)throws IOException{
        if(!TrackerBinding.APPROVED.equals(trackerId)||projectionJournal==null)return;
        if(R91ProjectionReceipt.recover(projectionJournal,trackerId,index.scope,projectionReader(),observedRevisions?index.version():0))
            projectionReceiptState="previous write verified before append";
    }

    private R88Projection.IO projectionReader(){
        return new R88Projection.IO(){
            public int capacity()throws IOException{return projectionCapacity();}
            public long revision()throws IOException{return GoogleSheetsTransport.this.revision();}
            public List<List<String>> read(int first,int last)throws IOException{return readProjection(first,last);}
            public List<List<List<String>>> readPages(List<R89ReadBatch.Range> ranges)throws IOException{return readProjectionPages(ranges);}
            public void replace(int capacity,List<List<String>> rows)throws IOException{throw new IOException("projection receipt pending");}
        };
    }
    @Override public R80BulkIndex repairBeforeAccountAppend(R80BulkIndex index)throws IOException{
        if(!TrackerBinding.APPROVED.equals(trackerId))return index;
        String proof=R88Projection.digest(index.projection());
        if(index.canReuseProjection(proof,index.version())&&revision()==index.version()){
            preAppendProjection="already verified";
            preAppendVerifiedRevision=index.version();
            return index;
        }
        // A counter-only update cannot alter the roster. Repair a stale view
        // against the existing stable ledger before introducing a new write.
        finishBulkIndex(index);
        String result=publishProjection(index);
        if(!result.startsWith("Spreadsheet roster: verified;")&&!result.startsWith("Spreadsheet roster: unchanged;")){
            preAppendProjection="not confirmed; account append deferred";
            throw new IOException("Roster repair not confirmed; account-only append deferred");
        }
        preAppendProjection="exact readback verified before account append";
        preAppendVerifiedRevision=index.version();
        R80BulkIndex fresh=readBulkIndex(index.scope);
        recoverPendingProjection(fresh);
        return fresh;
    }
    @Override public String publishProjection(R80BulkIndex index)throws IOException{
        if(!TrackerBinding.APPROVED.equals(trackerId))return "Spreadsheet roster: not enabled for this tracker.";
        try{
            long started=System.nanoTime();
            final List<List<String>> rows=index.projection();
            final String proof=R88Projection.digest(rows);
            projectionBuildNanos+=System.nanoTime()-started;
            if(!projectionReady||index.version()<=0)throw new IOException("projection concurrent edit");
            if(projectionJournal==null)throw new IOException("projection receipt unavailable");
            final R88Projection.IO projectionIO=projectionReader();
            if(R91ProjectionReceipt.recover(projectionJournal,trackerId,index.scope,projectionIO,observedRevisions?index.version():0))projectionReceiptState="previous write verified";
            if(!observedRevisions&&index.canReuseProjection(proof,index.version())){
                if(revision()!=index.version())throw new IOException("projection concurrent edit");
                return "Spreadsheet roster: unchanged; prior exact readback at identical revision.";
            }
            final long projectionBase=index.version();
            final int[] expansionWrites={0};
            final boolean[] cleanExpansion={true};
            final long[] writtenRevision={-1};
            final boolean[] cleanWrite={false};
            // The publisher performs the fresh revision check against projectionBase.
            String status=R88Projection.publish(index.scope,rows,new R88Projection.IO(){
                public int capacity()throws IOException{return projectionCapacity();}
                public long revision()throws IOException{return GoogleSheetsTransport.this.revision();}
                public List<List<String>> read(int first,int last)throws IOException{return readProjection(first,last);}
                public List<List<List<String>>> readPages(List<R89ReadBatch.Range> ranges)throws IOException{return readProjectionPages(ranges);}
                public void verifyLedger(long at)throws IOException{
                    if(at<index.version()||!exactLedger(index))throw new IOException("Literal source ledger mismatch");
                    checkSourceRevision(at,"Source revision changed during verification");
                }
                public void verifiedUnchanged(long verifiedRevision){
                    if(observedRevisions)writtenRevision[0]=verifiedRevision;
                    if(index.writes()==0&&index.version()==verifiedRevision)index.projectionProof(proof);
                }
                public void verifiedWrite(long verifiedRevision,boolean cleanAcknowledgement){
                    writtenRevision[0]=verifiedRevision;cleanWrite[0]=cleanAcknowledgement;
                }
                public void replace(int capacity,List<List<String>> rows)throws IOException{replaceDelta(capacity,null,rows);}
                public void replaceDelta(int capacity,List<List<String>> prior,List<List<String>> rows)throws IOException{
                    int needed=Math.max(capacity,rows.size());
                    byte[] body;String endpoint;
                    if(capacity<0){
                        body=R88ProjectionJson.payload(capacity,rows);
                        endpoint=":batchUpdate";projectionPlan="atomic initial grid, "+body.length+" bytes";
                    }else{
                        body=R91ProjectionJson.rawPayload(needed,rows);
                        endpoint="/values:batchUpdateByDataFilter";projectionPlan="RAW literal sheet ID, "+body.length+" bytes";
                        if(needed>capacity){
                            // Only append empty grid rows, not roster data. Verify the entire prior
                            // table and new blank tail at a stable revision before value publication.
                            clearBulkIndex();deleteIndexFile();
                            try{request("POST",spreadsheet+":batchUpdate",R91ProjectionJson.expansion(capacity,needed),"roster grid expansion",120000);}
                            catch(SheetsRateLimit e){throw e;}
                            catch(IOException|JSONException uncertain){cleanExpansion[0]=false;/* verify outcome; no repeat */}
                            if(observedRevisions){
                                R112StableRead.prove(index.version(),GoogleSheetsTransport.this::revision,at->{
                                    if(projectionCapacity()!=needed||!R88Projection.validate(R88Projection.readAll(projectionIO,needed),index.scope).equals(prior))
                                        throw new IOException("projection expansion unconfirmed");
                                    if(at!=index.version()&&!exactLedger(index))throw new IOException("Literal source ledger mismatch");
                                    return true;
                                });
                            }else{
                                long expandedRevision=revision();
                                if(expandedRevision<=0||projectionCapacity()!=needed||
                                    !R88Projection.validate(R88Projection.readAll(projectionIO,needed),index.scope).equals(prior)||
                                    revision()!=expandedRevision)throw new IOException("projection expansion unconfirmed");
                            }
                            expansionWrites[0]=1;
                        }
                    }
                    clearBulkIndex();deleteIndexFile();
                    R91ProjectionReceipt receipt=R91ProjectionReceipt.create(trackerId,index.scope,needed,rows);
                    projectionJournal.save(receipt.encode());projectionReceiptState="pending exact readback";
                    try{request("POST",spreadsheet+endpoint,body,"roster projection write",120000);}
                    catch(SheetsRateLimit limited){projectionJournal.clear();projectionReceiptState="rate limited; no write";throw limited;}
                    catch(JSONException e){throw new IOException("projection response",e);}
                }
            },index.version(),observedRevisions);
            if(!observedRevisions&&projectionJournal.load()!=null){projectionJournal.clear();projectionReceiptState="write verified";}
            if(observedRevisions){
                long rosterRevision=writtenRevision[0]>0?writtenRevision[0]:projectionBase;
                projectionCache="roster readback verified; source proof pending";
                final int[] attempts={0};
                long candidate=R110SourceProof.prove(rosterRevision,this::revision,at->{
                    projectionCache="roster readback verified; source proof attempt "+(++attempts[0]);
                    verifyPublicationSource(index,rows,at);
                });
                index.version(candidate);index.projectionProof(proof);
                if(foregroundAi)saveRequiredSource(index);else saveIndexFile(index);
                projectionCache="saved exact ledger and roster snapshot; source proofs "+attempts[0];
                // Retire the verified write receipt only after the required source is durable.
                if(projectionJournal.load()!=null){projectionJournal.clear();projectionReceiptState="write verified";}
            }else if(writtenRevision[0]>0){
                // Optional cache only. A verified roster remains successful even if
                // the provider's version is stale or the optional check fails.
                projectionCache="not retained: revision or acknowledgement";
                if(cleanWrite[0]&&cleanExpansion[0]&&R93ProjectionReadback.canRetain(projectionBase,writtenRevision[0],1+expansionWrites[0])){
                    try{
                        if(verifyBoundedTail(index)&&revision()==writtenRevision[0]){
                            index.version(writtenRevision[0]);index.projectionProof(proof);
                            rememberIndex(index);saveIndexFile(index);projectionCache="retained exact revision and projection";
                        }else projectionCache="not retained: tail or revision changed";
                    }catch(IOException|RuntimeException ignored){clearBulkIndex();deleteIndexFile();projectionCache="not retained: optional check failed";}
                }
            }else if(index.writes()==0&&proof.equals(index.projectionProof()))saveIndexFile(index);
            return status;
        }catch(IOException|RuntimeException e){
            clearBulkIndex();deleteIndexFile();
            if(foregroundAi&&observedRevisions){
                // Do not proceed to AI publication with a missing or stale source.
                IOException failure=e instanceof IOException?(IOException)e:new IOException("Projection operation failed",e);
                throw AiStagedPublisher.during("roster source and checkpoint",failure);
            }
            return "Spreadsheet roster: not confirmed; ledger verified. Existing manual tabs and history retained. Reason: "+R91ProjectionReceipt.reason(e)+". Retry Sync All to reconcile; unresolved writes are not repeated.";
        }
    }
    private List<List<List<String>>> readHistoryPages(List<R89ReadBatch.Range> ranges)throws IOException{
        if(ranges.isEmpty()||ranges.size()>R89ReadBatch.HISTORY_GROUP)throw new IOException("Invalid grouped range response");
        if(ranges.size()==1){
            R89ReadBatch.Range r=ranges.get(0);
            return Collections.singletonList(R85HistoryRead.read(r.first,r.last,
                (a,b)->readValues("A"+a+":L"+b,"UNFORMATTED_VALUE","history/header",R85HistoryRead.VALUE_TIMEOUT),
                (a,b)->readRawRange("A"+a+":L"+b,false,true)));
        }
        StringBuilder url=new StringBuilder(spreadsheet+"/values:batchGet?valueRenderOption=UNFORMATTED_VALUE&fields="+encode("spreadsheetId,valueRanges(range,values)"));
        for(R89ReadBatch.Range r:ranges)url.append("&ranges=").append(encode(r.a1(SheetsSnapshot.TAB,"L")));
        try{
            JSONObject result=request("GET",url.toString(),null,"history grouped",R89ReadBatch.HISTORY_TIMEOUT);
            if(!trackerId.equals(result.getString("spreadsheetId")))throw new IOException("Invalid grouped tracker identity");
            JSONArray values=result.getJSONArray("valueRanges");
            if(values.length()!=ranges.size())throw new IOException("Invalid grouped range response");
            List<List<List<String>>> pages=new ArrayList<>();
            for(int i=0;i<ranges.size();i++){
                JSONObject value=values.getJSONObject(i);
                if(!ranges.get(i).matches(value.getString("range"),SheetsSnapshot.TAB,"L"))throw new IOException("Invalid grouped range identity");
                if(value.has("values")&&!(value.opt("values") instanceof JSONArray))throw new IOException("Invalid grouped range values");
                pages.add(parseValues(value.optJSONArray("values")));
            }
            R89ReadBatch.checkShape(ranges,pages,false);return pages;
        }catch(JSONException e){throw new IOException("Invalid grouped history response",e);}
    }
    private List<List<List<String>>> readProjectionPages(List<R89ReadBatch.Range> ranges)throws IOException{
        if(ranges.isEmpty()||ranges.size()>R89ReadBatch.PROJECTION_GROUP)throw new IOException("projection group");
        if(ranges.size()>1){
            String fields="spreadsheetId,sheets(properties(sheetId,title),data(startRow,startColumn,rowData(values(userEnteredValue,note,dataValidation))))";
            StringBuilder url=new StringBuilder(spreadsheet+"?fields="+encode(fields));
            for(R89ReadBatch.Range r:ranges)url.append("&ranges=").append(encode(r.a1(R88Projection.TAB,"I")));
            try{return request("GET",url.toString(),null,"roster grouped raw readback",20000,
                in->R115LiteralStream.parseRoster(in,trackerId,ranges));}
            catch(SocketTimeoutException|PagedSheetRead.TooLarge bounded){/* retain original bounded reads */}
            catch(JSONException e){throw new IOException("Invalid grouped projection response",e);}
        }
        List<List<List<String>>> pages=new ArrayList<>();
        for(R89ReadBatch.Range r:ranges)pages.add(readProjection(r.first,r.last));
        return pages;
    }
    private int projectionCapacity()throws IOException{
        try{
            JSONObject meta=request("GET",spreadsheet+"?fields="+encode("spreadsheetId,sheets(properties(sheetId,title,sheetType,gridProperties(rowCount,columnCount)))"),null,"roster metadata",15000);
            return R88ProjectionJson.capacity(meta,trackerId);
        }catch(JSONException e){throw new IOException("projection metadata",e);}
    }
    private List<List<String>> readProjection(int first,int last)throws IOException{
        try{
            String cells="'"+R88Projection.TAB+"'!A"+first+":I"+last;
            List<R89ReadBatch.Range> ranges=Collections.singletonList(new R89ReadBatch.Range(first,last));
            return request("GET",spreadsheet+"?ranges="+encode(cells)+"&fields="+encode("spreadsheetId,sheets(properties(sheetId,title),data(startRow,startColumn,rowData(values(userEnteredValue,note,dataValidation))))"),null,"roster raw readback",15000,
                in->R115LiteralStream.parseRoster(in,trackerId,ranges)).get(0);
        }catch(JSONException e){throw new IOException("projection raw response",e);}
    }
    private int gridRows()throws IOException{
        try{
            JSONObject meta=request("GET",spreadsheet+"?fields=sheets%28properties%28title%2CgridProperties%28rowCount%2CcolumnCount%29%29%29",null);
            JSONArray sheets=meta.getJSONArray("sheets");int count=-1;
            for(int i=0;i<sheets.length();i++){
                JSONObject p=sheets.getJSONObject(i).getJSONObject("properties");
                if(!SheetsSnapshot.TAB.equals(p.getString("title")))continue;
                if(count!=-1)throw new IOException("Duplicate managed tab");
                JSONObject grid=p.getJSONObject("gridProperties");
                if(grid.getInt("columnCount")<12)throw new IOException("Managed grid too narrow");
                count=grid.getInt("rowCount");
            }
            return count;
        }catch(JSONException e){throw new IOException("Invalid Sheets grid metadata",e);}
    }
    private static String encode(String value){
        try{return URLEncoder.encode(value,"UTF-8").replace("+","%20");}
        catch(UnsupportedEncodingException e){throw new AssertionError(e);}
    }
    private List<List<String>> readRawRange(String cells)throws IOException{
        return readRawRange(cells,false);
    }
    private List<List<String>> readRawRange(String cells,boolean header)throws IOException{
        return readRawRange(cells,header,false);
    }
    private List<List<String>> readRawRange(String cells,boolean header,boolean history)throws IOException{
        new R81RawReadback.Range(cells,header,history);
        String fields="spreadsheetId,sheets(properties(title),data(startRow,startColumn,rowData(values(userEnteredValue))))";
        try{
            String url=spreadsheet+"?ranges="+encode("'"+SheetsSnapshot.TAB+"'!"+cells)+"&fields="+encode(fields);
            if(history){
                R81RawReadback.Range range=new R81RawReadback.Range(cells,false,true);
                List<R89ReadBatch.Range> ranges=Collections.singletonList(new R89ReadBatch.Range(range.first,range.last));
                return request("GET",url,null,"raw history primary",R85HistoryRead.RAW_TIMEOUT,
                    in->segmentedFixture?R115LiteralStream.parseSharedHistory(in,trackerId,ranges):R115LiteralStream.parse(in,trackerId,ranges)).get(0);
            }
            JSONObject result=request("GET",url,null,header?"raw header":"raw readback",R81RawReadback.RAW_TIMEOUT_MS);
            return R81GridJson.parse(result,trackerId,cells,header,false);
        }catch(JSONException e){throw new IOException("Invalid raw grid response",e);}
    }
    private List<List<String>> readAlternateRange(String cells)throws IOException{
        new R81RawReadback.Range(cells);
        return R81RawReadback.alternate(readValues(cells,"FORMULA","alternate readback",R81RawReadback.ALTERNATE_TIMEOUT_MS));
    }
    private List<List<String>> readRange(String cells)throws IOException{
        return readValues(cells,"UNFORMATTED_VALUE","history/header",120000);
    }
    private List<List<String>> readValues(String cells,String render,String stage,int timeout)throws IOException{
        try{
            JSONArray values=request("GET",rangeUrl(cells)+"?valueRenderOption="+render+"&fields=values",null,stage,timeout).optJSONArray("values");
            return parseValues(values);
        }catch(JSONException e){throw new IOException("Invalid Sheets response",e);}
    }
    private static List<List<String>> parseValues(JSONArray values)throws IOException,JSONException{
        List<List<String>> result=new ArrayList<>();if(values==null)return result;
        for(int i=0;i<values.length();i++){
            JSONArray row=values.getJSONArray(i);List<String> items=new ArrayList<>();
            for(int j=0;j<row.length();j++){Object v=row.get(j);if(!(v instanceof String))throw new IOException("Unexpected non-text cell in owned tab");items.add((String)v);}
            result.add(items);
        }return result;
    }
    @Override public void appendRaw(List<List<String>> rows)throws IOException { clearBulkIndex();append(rows); }

    @Override public boolean appendRawAndVerifyRange(List<List<String>> rows)throws IOException {
        clearBulkIndex();
        JSONObject updates=append(rows).optJSONObject("updates");
        if(updates==null||updates.optInt("updatedRows",-1)!=rows.size())return false;
        String cells=SheetsWriter.readbackCells(updates.optString("updatedRange"),rows.size());
        if(cells==null)return false;
        return rows.equals(readRange(cells));
    }

    private JSONObject append(List<List<String>> rows)throws IOException {
        try{
            JSONArray values=new JSONArray();for(List<String> row:rows){if(row.size()!=SheetsSnapshot.HEADER.size())throw new IOException("Invalid export row");JSONArray cells=new JSONArray();for(String s:row)cells.put(s);values.put(cells);}
            JSONObject body=new JSONObject();body.put("majorDimension","ROWS");body.put("values",values);
            return request("POST",base+":append?valueInputOption=RAW&insertDataOption=INSERT_ROWS",body.toString().getBytes(StandardCharsets.UTF_8));
        }catch(JSONException e){throw new IOException("Invalid export payload",e);}
    }
    private JSONObject request(String method,String url,byte[] body)throws IOException,JSONException {
        String stage="POST".equals(method)?"append":url.equals(driveFile)?"revision":"metadata";
        return request(method,url,body,stage,120000);
    }
    private JSONObject request(String method,String url,byte[] body,String stage,int timeout)throws IOException,JSONException {
        return request(method,url,body,stage,timeout,in->{
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
            return new JSONObject(out.toString("UTF-8"));
        });
    }
    private interface ResponseReader<T>{T read(InputStream in)throws IOException,JSONException;}
    private <T> T request(String method,String url,byte[] body,String stage,int timeout,ResponseReader<T> decoder)throws IOException,JSONException {
        try {
            return requestOnce(method,url,body,stage,timeout,decoder);
        } catch (SheetsTransientFailure unavailable) {
            if (!"GET".equals(method) || url.equals(driveFile) || unavailable.hasRetryAfter) throw unavailable;
            // The Sheets read lane spaces the retry and rechecks quota and cancellation.
            return requestOnce(method,url,body,stage,timeout,decoder);
        }
    }
    private <T> T requestOnce(String method,String url,byte[] body,String stage,int timeout,ResponseReader<T> decoder)throws IOException,JSONException {
        R163ArchiveExport.requireReadOnly(readOnly||BuildConfig.ARCHIVE_ONLY,method,body);
        final long started=System.nanoTime();
        final boolean writing="POST".equals(method);
        boolean success=false;
        requestGuard.check();
        if(writing)posts++;else gets++;
        checkQuota();
        R79BulkUpload.Pacer.Lane lane=url.equals(driveFile)?R79BulkUpload.Pacer.Lane.DRIVE_REVISION
            :writing?R79BulkUpload.Pacer.Lane.SHEETS_WRITE:R79BulkUpload.Pacer.Lane.SHEETS_READ;
        long waiting=System.nanoTime();
        try { pacer.await(lane); }
        catch (IOException interrupted) { requestGuard.check(); throw interrupted; }
        finally { pacingNanos+=System.nanoTime()-waiting; }
        requestGuard.check();
        checkQuota();
        if(body!=null&&body.length>EvidenceStore.LIMIT)throw new IOException("Sheets payload too large");
        String token=auth.accessToken();if(token==null||token.isEmpty()||token.indexOf('\r')>=0||token.indexOf('\n')>=0)throw new IOException("Google authorization required");
        HttpsURLConnection c=connections.open(new URL(R89ReadBatch.compactSheetGet(method,spreadsheet,url)));
        R194ResponseMeter meter=null;
        try{
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(timeout);c.setRequestMethod(method);
            c.setRequestProperty("Authorization","Bearer "+token);c.setRequestProperty("Accept","application/json");
            c.setRequestProperty("Accept-Encoding","gzip");c.setRequestProperty("User-Agent","BFRevivedSync (gzip)");
            if(body!=null){c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json; charset=utf-8");c.setFixedLengthStreamingMode(body.length);try(OutputStream out=c.getOutputStream()){out.write(body);}}
            int code=c.getResponseCode();
            if(code==429)throw QUOTA.record(c.getHeaderField("Retry-After"));
            if(SheetsTransientFailure.unavailable(code))throw new SheetsTransientFailure(code,c.getHeaderField("Retry-After")!=null);
            if(code<200||code>=300)throw new IOException("Sheets request failed (HTTP "+code+")");
            try(InputStream raw=c.getInputStream();InputStream in="gzip".equalsIgnoreCase(c.getContentEncoding())?new java.util.zip.GZIPInputStream(raw):raw){
                meter=new R194ResponseMeter(in);
                T result=decoder.read(R115LiteralStream.bounded(meter,EvidenceStore.LIMIT));success=true;return result;
            }
        }finally{
            c.disconnect();
            long elapsed=System.nanoTime()-started;
            if(writing)postNanos+=elapsed;else getNanos+=elapsed;
            maxNanos=Math.max(maxNanos,elapsed);
            long[] stats=stages.computeIfAbsent(stage,k->new long[5]);stats[0]++;stats[1]+=elapsed;if(!success)stats[2]++;
            long decoded=meter==null?0:meter.bytes();stats[3]+=decoded;stats[4]=Math.max(stats[4],decoded);
        }
    }
}

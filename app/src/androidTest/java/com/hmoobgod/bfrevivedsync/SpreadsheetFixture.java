package com.hmoobgod.bfrevivedsync;

import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLPeerUnverifiedException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Strict in-process HTTP fixture. No URL is handed to the operating system for connection. */
final class SpreadsheetFixture implements GoogleSheetsTransport.ConnectionFactory {
    static final String TRACKER = TrackerBinding.APPROVED;
    private static final String SHEETS = "/v4/spreadsheets/" + TRACKER;
    private static final Pattern RANGE = Pattern.compile("'([^']+)'!A([1-9][0-9]*):([LI])([1-9][0-9]*)");
    enum Fault { NONE, SHEETS_429, UNCOMMITTED_TIMEOUT, CORRUPT_APPEND_READBACK }

    enum GroupedReadFault { TIMEOUT, OVERSIZE }

    private static final class Reply {
        final int code;
        final JSONObject body;
        final boolean oversize;
        int oversizeBytes=R89ReadBatch.HISTORY_GROUP_BYTES+1;
        String retryAfter;
        int aiCells;
        InputStream streamedBody;
        Reply(int code, JSONObject body) { this(code,body,false); }
        Reply(int code, JSONObject body, boolean oversize) { this.code = code; this.body = body; this.oversize=oversize; }
    }

    private List<List<String>> ledger = new ArrayList<>(Collections.singletonList(SheetsSnapshot.HEADER));
    private List<List<String>> roster = Collections.emptyList();
    private long revision = 1;
    private int reads, writes, appends, rosterWrites;
    private int unavailableReads;
    private String unavailableRetryAfter;
    private int ledgerPageReads, ledgerReadRequests;
    private int allocatedLedgerRows, groupedFaults, packedScaleFiller;
    private boolean productionHeapPolicy;
    private long largestResponseBytes;
    private int measuredAiReadCells, measuredAiReadBytes;
    private long successfulAiResponseBytes;
    private long measuredAiReadHeap, heapBeforeLedgerRead;
    private final java.util.ArrayDeque<GroupedReadFault> readFaults = new java.util.ArrayDeque<>();
    private boolean advanceOnNextLedgerPage;
    private boolean postRosterRaceArmed,postRosterRacePending;
    private int postRosterRevisionRaces;
    private boolean publicationRaces;
    private boolean allocationSourceRace,postAllocationRace,dataReadbackRace,pointerReadbackRace;
    private boolean planningRaceArmed,dataRaceArmed,prewriteRaceArmed;
    private int publicationRaceCount,revisionReadsUntilMove;
    synchronized void schedulePublicationRaces(){scheduleLargePublicationRaces();planningRaceArmed=true;}
    synchronized void scheduleLargePublicationRaces(){publicationRaces=true;publicationRaceCount=0;dataRaceArmed=true;prewriteRaceArmed=true;}
    private long fixtureRevision(){
        if(revisionReadsUntilMove>0&&--revisionReadsUntilMove==0){publicationRaceCount++;revision++;}
        return revision;
    }
    synchronized int publicationRaceCount(){return publicationRaceCount;}
    synchronized void replaceFixturePointer(String value){foreground.values.get(foreground.pointerId).set(0,Collections.singletonList(value));}
    synchronized void unexpectedFixtureGrid(boolean add){
        if(add)foreground.add(new AiStagePlan.Grid(29000,2,2,"stage:fixture-extra"));
        else {foreground.grids.remove(29000);foreground.values.remove(29000);}
    }
    private Fault nextAppend = Fault.NONE;
    private String corruptRange;
    private final Stage stage;
    private final Foreground foreground;
    private final boolean observedRevisions;

    SpreadsheetFixture() { this(false); }

    SpreadsheetFixture(boolean ai) {
        this(ai, false);
    }

    SpreadsheetFixture(boolean ai, boolean observedRevisions) {
        stage = null;
        foreground = ai ? new Foreground() : null;
        this.observedRevisions = observedRevisions;
        if (observedRevisions) revision = 10;
    }

    SpreadsheetFixture(AiStagePlan plan) {
        stage = new Stage(plan);
        foreground = null;
        observedRevisions = false;
        revision = plan.revision;
    }

    synchronized void stageFault(String fault) { stage.fault = fault; }
    synchronized int stageCommits() { return stage.commits; }
    synchronized int stageMetadataReads() { return stage.metadataReads; }
    synchronized String stagePointer() { return stage.pointer; }

    synchronized void foregroundFault(String value) { foreground.fault = value; }
    synchronized int aiValueWrites() { return foreground.valueWrites; }
    synchronized int aiPointerWrites() { return foreground.pointerWrites; }
    synchronized int aiAllocations() { return foreground.allocations; }
    synchronized int aiLiteralReads() { return foreground.literalReads; }
    synchronized int aiWritesAtFirstPointer() { return foreground.writesAtFirstPointer; }
    synchronized int aiMetadataRaces() { return foreground.metadataRaces; }
    synchronized int aiLiteralReadsAtNextBatch() { return foreground.literalReadsAtNextBatch; }
    synchronized Set<Integer> aiGridIds() {
        Set<Integer> ids = new HashSet<>(foreground.grids.keySet());
        ids.remove(foreground.pointerId);
        return ids;
    }
    synchronized void advanceDuringNextLedgerRead() { advanceOnNextLedgerPage = true; }
    synchronized void advanceDuringSourceAfterRosterWrite() { postRosterRaceArmed=true; }
    synchronized int postRosterRevisionRaces() { return postRosterRevisionRaces; }
    synchronized long observedRevision() { return revision; }
    synchronized void unavailableReads(int count, String retryAfter) {
        unavailableReads = count;
        unavailableRetryAfter = retryAfter;
    }
    synchronized void advanceObservedRevision(long value) { revision = value; }
    synchronized String foregroundPointer() { return foreground.pointer(); }
    synchronized void alterObservedCell(AiStagePlan.Chunk chunk, String value) {
        List<List<String>> rows = foreground.values.get(chunk.sheet);
        List<String> row = new ArrayList<>(rows.get(chunk.start));
        if (row.isEmpty()) row.addAll(Collections.nCopies(chunk.width(), ""));
        row.set(0, value);
        rows.set(chunk.start, row);
    }
    synchronized Map<String,List<List<String>>> verifiedAiTables() throws JSONException { return foreground.verifiedTables(); }

    synchronized void fault(Fault fault) { nextAppend = fault; }
    synchronized int reads() { return reads; }
    synchronized int writes() { return writes; }
    synchronized int appends() { return appends; }
    synchronized int rosterWrites() { return rosterWrites; }
    synchronized int ledgerPageReads() { return ledgerPageReads; }
    synchronized int ledgerReadRequests() { return ledgerReadRequests; }
    private int ledgerRows() { return Math.max(allocatedLedgerRows, Math.max(2000, ledger.size())); }
    synchronized int ledgerPages() {
        return (ledgerRows() + R85HistoryRead.RAW_PAGE - 1) / R85HistoryRead.RAW_PAGE;
    }
    synchronized void seedBenchmarkLedger(List<List<String>> rows,int gridRows) {
        require(stage==null && foreground==null && ledger.size()==1 && rows.size()<=gridRows
            && SheetsSnapshot.HEADER.equals(rows.get(0)), "Invalid benchmark seed");
        ledger.clear(); ledger.addAll(rows); allocatedLedgerRows=gridRows; revision=234;
    }
    synchronized void seedWideLedgerFixture(List<List<String>> rows){
        require(TrackerBinding.PRIVATE_ACCEPTANCE&&foreground!=null&&observedRevisions&&ledger.size()==1&&rows.size()==25000
            &&SheetsSnapshot.HEADER.equals(rows.get(0)),"wide ledger fixture binding");
        ledger.clear();ledger.addAll(rows);allocatedLedgerRows=rows.size();revision=234;
    }
    synchronized R80BulkIndex seedCompactSource(ProvisionalUnitSnapshot snapshot,long at)throws IOException{
        require(TrackerBinding.PRIVATE_ACCEPTANCE&&foreground!=null&&observedRevisions&&at>revision,"compact source fixture");
        ledger.addAll(snapshot.rows());ledger.addAll(R86Membership.from(snapshot).rows());revision=at;
        R80BulkIndex index=new R80BulkIndex(snapshot.rows().get(0).get(1));
        PagedSheetRead.visit(ledger.size(),(first,last)->ledger.subList(first-1,last),index::observe);
        index.version(revision);roster=new ArrayList<>(index.projection());index.projectionProof(R88Projection.digest(roster));return index;
    }
    synchronized void expectCompactPublication(Map<?,?> candidate){
        require(TrackerBinding.PRIVATE_ACCEPTANCE&&foreground!=null&&foreground.compactFixture,"compact fixture only");foreground.compactExpected=candidate;
    }
    synchronized void installCompactPrior(AiCompactBundleTest.Book book)throws IOException{
        require(TrackerBinding.PRIVATE_ACCEPTANCE&&foreground!=null&&foreground.grids.size()==1&&foreground.pointer().isEmpty(),"compact initial fixture");
        for(AiCompactBundle.Grid g:book.grids)if(g.owner.startsWith("stage:")){
            AiStagePlan.Grid grid=new AiStagePlan.Grid(g.id,g.rows,g.cols,g.owner);foreground.add(grid);
            List<List<String>> rows=new ArrayList<>();book.data.get(g.id).read(0,g.rows,rows::add);foreground.values.put(g.id,rows);
        }
        foreground.compactFixture=true;replaceFixturePointer(AiCompactBundleTest.text(book.pointer));
    }
    synchronized Map<String,Object> installPackedLegacyPrior(Map<String,List<List<String>>> tables,String source,long at)throws IOException{
        return installPackedLegacyPrior(tables,source,at,false);
    }
    synchronized Map<String,Object> installPackedLegacyPrior(Map<String,List<List<String>>> tables,String source,long at,boolean schema)throws IOException{
        require(TrackerBinding.PRIVATE_ACCEPTANCE&&foreground!=null&&foreground.grids.size()==1&&foreground.pointer().isEmpty(),"packed initial fixture");
        List<Object> refs=new ArrayList<>();int id=20000;Map<String,String> meta=new HashMap<>();for(List<String> row:tables.get("Metadata"))meta.put(row.get(0),row.get(1));
        for(String name:AiStagePlan.NAMES){List<List<String>> rows=tables.get(name);AiStagePlan.Grid grid=new AiStagePlan.Grid(id++,rows.size(),rows.get(0).size(),"stage:legacy");foreground.add(grid);foreground.values.put(grid.id,new ArrayList<>(rows));
            refs.add(AiCompactBundleTest.obj("name",name,"sheetId",grid.id,"rows",grid.rows,"cols",grid.cols,"owner",grid.owner,"sha256",AiStagePlan.tableDigest(rows)));}
        Map<String,Object> pointer=AiCompactBundleTest.obj("schema",AiPackedBundle.LEGACY,"generation","legacy","proof_scope",schema?"FOREGROUND_CONFIRMED_LEDGER":"OFFLINE_SYNTHETIC_ONLY","source_revision",at,"source_sha256",source,"membership_sha256",meta.get("membership_sha256"),"roster_sha256",meta.get("roster_sha256"),"tables",refs);
        foreground.compactFixture=true;replaceFixturePointer(AiCompactBundleTest.text(pointer));return pointer;
    }
    // Production-shaped private fixture. Inactive filler is metadata-only;
    // no millions of blank mock rows are allocated in the app process.
    synchronized Map<String,Object> seedPackedScalePrior(byte[][] checkpoint)throws IOException{return seedPackedScalePrior(checkpoint,false);}
    synchronized Map<String,Object> seedPackedScalePrior(byte[][] checkpoint,boolean foregroundSchema)throws IOException{
        require(TrackerBinding.PRIVATE_ACCEPTANCE&&foreground!=null&&observedRevisions&&ledger.size()==1&&roster.isEmpty(),"packed scale fixture");
        int tailSize=R151PackedLedgerFixture.tail().size();ledger.clear();ledger.addAll(R151PackedLedgerFixture.prior(tailSize));
        allocatedLedgerRows=R151PackedLedgerFixture.GRID_ROWS;revision=R151PackedLedgerFixture.OLD_REVISION;productionHeapPolicy=true;
        R80BulkIndex index=R151PackedLedgerFixture.index(ledger,false);roster=new ArrayList<>(index.projection());
        while(roster.size()<R151PackedLedgerFixture.TOTAL+2)roster.add(R88Projection.blank());
        checkpoint[0]=index.encodeCheckpoint(TRACKER);Map<String,Object> pointer=installPackedLegacyPrior(AiInventorySnapshot.verifiedTables(index),AiStageJson.digest(checkpoint[0]),revision,foregroundSchema);
        long occupied=(long)allocatedLedgerRows*12+(long)roster.size()*R88Projection.WIDTH+4;
        for(AiStagePlan.Grid g:foreground.grids.values())occupied+=(long)g.rows*g.cols;
        require(occupied<R151PackedLedgerFixture.CELLS,"packed scale filler budget");packedScaleFiller=(int)(R151PackedLedgerFixture.CELLS-occupied);return pointer;
    }
    synchronized byte[] advancePackedScaleSource()throws IOException{
        require(TrackerBinding.PRIVATE_ACCEPTANCE&&packedScaleFiller>0&&revision==R151PackedLedgerFixture.OLD_REVISION,"packed scale transition");
        ledger.addAll(R151PackedLedgerFixture.tail());require(ledger.size()==R151PackedLedgerFixture.ROWS,"packed scale source rows");revision=R151PackedLedgerFixture.REVISION;
        R80BulkIndex index=R151PackedLedgerFixture.index(ledger,true);roster=new ArrayList<>(index.projection());return index.encodeCheckpoint(TRACKER);
    }
    synchronized Map<String,Object> seedCurrentScalePrior(byte[][] checkpoint)throws IOException{
        require(TrackerBinding.PRIVATE_ACCEPTANCE&&foreground!=null&&observedRevisions&&ledger.size()==1&&roster.isEmpty(),"current scale fixture");
        int tailSize=R223CurrentLedgerFixture.tail().size();ledger=new ScaleRows();ledger.addAll(R223CurrentLedgerFixture.prior(tailSize));
        allocatedLedgerRows=R223CurrentLedgerFixture.GRID_ROWS;revision=R223CurrentLedgerFixture.OLD_REVISION;productionHeapPolicy=true;
        R80BulkIndex index=R223CurrentLedgerFixture.index(ledger,revision);roster=new ArrayList<>(index.projection());
        while(roster.size()<R223CurrentLedgerFixture.TOTAL+2)roster.add(R88Projection.blank());
        checkpoint[0]=index.encodeCheckpoint(TRACKER);Map<String,Object> pointer=installPackedLegacyPrior(AiInventorySnapshot.verifiedTables(index),AiStageJson.digest(checkpoint[0]),revision,true);
        long occupied=(long)allocatedLedgerRows*12+(long)roster.size()*R88Projection.WIDTH+4;
        for(AiStagePlan.Grid g:foreground.grids.values())occupied+=(long)g.rows*g.cols;
        require(occupied<R223CurrentLedgerFixture.CELLS,"current scale filler budget");packedScaleFiller=(int)(R223CurrentLedgerFixture.CELLS-occupied);return pointer;
    }
    synchronized byte[] advanceCurrentScaleSource(boolean second)throws IOException{
        require(TrackerBinding.PRIVATE_ACCEPTANCE&&packedScaleFiller>0&&revision==(second?R223CurrentLedgerFixture.REVISION:R223CurrentLedgerFixture.OLD_REVISION),"current scale transition");
        if(ledger instanceof ScaleRows){
            // Previously committed grids are immutable. Leave new write targets and the pointer mutable.
            for(Map.Entry<Integer,List<List<String>>> e:foreground.values.entrySet()){
                if(e.getKey()==foreground.pointerId||e.getValue() instanceof ScaleRows||
                    e.getValue().size()<16||e.getValue().contains(Collections.emptyList()))continue;
                ScaleRows packed=new ScaleRows();
                packed.addAll(e.getValue());
                e.setValue(packed);
            }
        }
        ledger.addAll(second?R223CurrentLedgerFixture.secondTail():R223CurrentLedgerFixture.tail());
        require(ledger.size()<=allocatedLedgerRows&&(second||ledger.size()==R223CurrentLedgerFixture.ROWS),"current scale source rows");
        revision=second?490:R223CurrentLedgerFixture.REVISION;
        R80BulkIndex index=R223CurrentLedgerFixture.index(ledger,revision);roster=new ArrayList<>(index.projection());return index.encodeCheckpoint(TRACKER);
    }
    // Seed an already-published fictional generation; all subsequent reads
    // and writes go through the actual Android transport. No remote I/O.
    /** Metadata-only fixture: leave exactly the requested free physical cells. */
    synchronized void capacityFixtureHeadroom(int headroom){
        require(TrackerBinding.PRIVATE_ACCEPTANCE&&foreground!=null&&observedRevisions&&headroom>=0,"capacity fixture binding");
        long occupied=(long)ledgerRows()*12+(long)roster.size()*R88Projection.WIDTH+4;
        for(AiStagePlan.Grid g:foreground.grids.values())occupied+=(long)g.rows*g.cols;
        long filler=AiWorkbookCapacity.LIMIT-occupied-headroom;
        require(filler>0&&filler<=Integer.MAX_VALUE,"capacity fixture budget");packedScaleFiller=(int)filler;revision++;
    }
    synchronized void seedCombinedLedger() throws IOException {
        require(stage==null&&foreground!=null&&observedRevisions&&ledger.size()==1&&roster.isEmpty()
            &&foreground.grids.size()==1,"Combined fixture must start empty");
        ledger.clear();ledger.addAll(R103LedgerFixture.rows());allocatedLedgerRows=R103LedgerFixture.GRID_ROWS;
        revision=234;productionHeapPolicy=true;
        R80BulkIndex index=new R80BulkIndex(R103LedgerFixture.SCOPE);
        PagedSheetRead.visit(allocatedLedgerRows,R85HistoryRead.RAW_PAGE,
            (a,b)->a>ledger.size()?Collections.emptyList():ledger.subList(a-1,Math.min(b,ledger.size())),index::observe);
        R103LedgerFixture.checkIndex(index);
        index.version(revision);roster=new ArrayList<>(index.projection());index.projectionProof(R88Projection.digest(roster));
        Map<String,List<List<String>>> tables=AiInventorySnapshot.verifiedTables(index);
        List<AiStagePlan.Grid> layout=new ArrayList<>(foreground.grids.values());
        layout.add(new AiStagePlan.Grid(1,allocatedLedgerRows,12,"manual"));
        layout.add(new AiStagePlan.Grid(R88Projection.ID,roster.size(),R88Projection.WIDTH,"manual"));
        layout.add(new AiStagePlan.Grid(19,2,2,"manual"));
        Map<String,Integer> targets=new HashMap<>();
        int id=20000;
        for(String name:AiStagePlan.NAMES){
            List<List<String>> rows=tables.get(name);targets.put(name,id);
            AiStagePlan.Grid grid=new AiStagePlan.Grid(id++,rows.size(),rows.get(0).size(),"stage:fg-234-fixture");
            layout.add(grid);
        }
        AiStagePlan plan=AiStagePlan.foreground(tables,layout,targets,foreground.pointerId,"","fg-234-fixture",
            AiStageJson.digest(index.encodeCheckpoint(TRACKER)),revision,revision);
        for(AiStagePlan.Grid grid:layout)if(grid.owner.startsWith("stage:"))foreground.grids.put(grid.id,grid);
        for(String name:AiStagePlan.NAMES)foreground.values.put(targets.get(name),new ArrayList<>(tables.get(name)));
        replaceFixturePointer(plan.pointer.rows.get(0).get(0));
    }
    synchronized void groupedReadFaults(GroupedReadFault... faults) { readFaults.addAll(Arrays.asList(faults)); }
    synchronized int groupedFaults() { return groupedFaults; }
    synchronized long largestResponseBytes() { return largestResponseBytes; }
    synchronized void resetAiReadMeasurement() {
        measuredAiReadCells = 0;
        measuredAiReadBytes = 0;
        measuredAiReadHeap = 0;
        heapBeforeLedgerRead = 0;
    }
    synchronized int measuredAiReadCells() { return measuredAiReadCells; }
    synchronized int measuredAiReadBytes() { return measuredAiReadBytes; }
    synchronized long successfulAiResponseBytes(){return successfulAiResponseBytes;}
    synchronized long measuredAiReadHeap() { return measuredAiReadHeap; }
    synchronized long heapBeforeLedgerRead() { return heapBeforeLedgerRead; }
    synchronized String editFirstLevel(String level) {
        for (int i = 1; i < ledger.size(); i++) {
            if (!"level".equals(ledger.get(i).get(7))) continue;
            List<String> edited = new ArrayList<>(ledger.get(i));
            String previous = edited.set(8, level);
            ledger.set(i, edited);
            return previous;
        }
        throw new AssertionError("Fixture ledger has no level field");
    }
    synchronized List<List<String>> ledger() {
        if(ledger instanceof ScaleRows)return ((ScaleRows)ledger).snapshot();
        return new ArrayList<>(ledger);
    }

    // Keep the synthetic server's immutable rows out of the client's working set.
    // Partition at append boundaries and inflate at most one 256-row page per reader.
    private static final class ScaleRows extends java.util.AbstractList<List<String>> {
        private final java.util.TreeMap<Integer,byte[]> pages=new java.util.TreeMap<>();
        private int count,base=-1;
        private List<List<String>> cache=Collections.emptyList();
        @Override public int size(){return count;}
        synchronized List<List<String>> snapshot(){
            ScaleRows copy=new ScaleRows();
            copy.pages.putAll(pages);
            copy.count=count;
            return Collections.unmodifiableList(copy);
        }
        @Override public synchronized boolean addAll(java.util.Collection<? extends List<String>> input){
            if(input.isEmpty())return false;
            java.util.Iterator<? extends List<String>> iterator=input.iterator();
            try{
                while(iterator.hasNext()){
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                    int n=0;
                    try(java.io.DataOutputStream out=new java.io.DataOutputStream(
                            new java.io.BufferedOutputStream(new java.util.zip.GZIPOutputStream(bytes)))){
                        while(n<256&&iterator.hasNext()){
                            List<String> row=iterator.next();
                            out.writeInt(row.size());
                            for(String value:row){
                                byte[] utf=value.getBytes(StandardCharsets.UTF_8);
                                out.writeInt(utf.length);
                                out.write(utf);
                            }
                            n++;
                        }
                        out.writeInt(-1);
                    }
                    pages.put(count,bytes.toByteArray());
                    count+=n;
                }
                modCount++;
                return true;
            }catch(IOException ex){throw new AssertionError(ex);}
        }
        @Override public synchronized List<String> get(int i){
            if(i<0||i>=count)throw new IndexOutOfBoundsException();
            if(i<base||i>=base+cache.size()){
                Map.Entry<Integer,byte[]> entry=pages.floorEntry(i);
                List<List<String>> rows=new ArrayList<>();
                try(java.io.DataInputStream in=new java.io.DataInputStream(
                        new java.io.BufferedInputStream(new java.util.zip.GZIPInputStream(new ByteArrayInputStream(entry.getValue()))))){
                    for(int n;(n=in.readInt())!=-1;){
                        String[] row=new String[n];
                        for(int j=0;j<n;j++){
                            byte[] utf=new byte[in.readInt()];
                            in.readFully(utf);
                            row[j]=new String(utf,StandardCharsets.UTF_8);
                        }
                        rows.add(Collections.unmodifiableList(Arrays.asList(row)));
                    }
                    if(in.read()!=-1)throw new IOException("extra page bytes");
                }catch(IOException ex){throw new AssertionError(ex);}
                base=entry.getKey();cache=rows;
            }
            return cache.get(i-base);
        }
    }
    synchronized List<List<String>> roster() { return new ArrayList<>(roster); }

    AiStageSheetsBackend observedStage(AiStagePlan plan) throws Exception {
        revision = plan.sourceRevision;
        for (AiStagePlan.Grid grid : plan.grids) {
            if (grid.owner.startsWith("stage:")) foreground.add(grid);
        }
        byte[] legacy = plan.chunks.get(0).rawBytes();
        foreground.writeBatch(new JSONObject(new String(legacy, StandardCharsets.UTF_8)).getJSONArray("data"));
        foreground.revisionDuringMetadata = true;
        foreground.watchNextBatch = true;
        return new AiStageSheetsBackend(TRACKER, plan.source, new AiStageSheetsBackend.Sheets() {
            @Override public long revision() { return fixtureRevision(); }
            @Override public JSONObject metadata() throws IOException {
                try { return foreground.metadata(); }
                catch (JSONException e) { throw new IOException(e); }
            }
            @Override public JSONObject read(String range) throws IOException {
                return readRanges(Collections.singletonList(range));
            }
            @Override public JSONObject readRanges(List<String> ranges) throws IOException {
                try { return foreground.rawRanges(ranges); }
                catch (JSONException e) { throw new IOException(e); }
            }
            @Override public void write(byte[] body) throws IOException {
                if (foreground.fault.equals("background stopped")) {
                    foreground.fault = "";
                    throw new AiStagedPublisher.WorkStopped();
                }
                try {
                    JSONObject payload = new JSONObject(new String(body, StandardCharsets.UTF_8));
                    require("RAW".equals(payload.getString("valueInputOption")), "AI data must stay RAW");
                    writes++;
                    Reply reply = foreground.writeBatch(payload.getJSONArray("data"));
                    if (reply.code == 429) throw new SheetsRateLimit.Window(() -> 0, () -> 0).record("1");
                } catch (JSONException e) { throw new IOException(e); }
            }
            @Override public void verifySource(long at) throws IOException {
                if (at != revision) throw new AiStagedPublisher.ObservationMoved("Synthetic source revision");
                if (foreground.fault.equals("source mismatch")) throw new IOException("Literal source ledger mismatch");
            }
        }, true, true);
    }

    GoogleSheetsTransport transport() { return transport(false); }
    GoogleSheetsTransport transport(boolean readOnly) {
        // Advance the synthetic pacing clock without sleeping. The release constructor uses real pacing.
        long[] ticks = {0L};
        GoogleSheetsTransport result=new GoogleSheetsTransport(stage == null ? TRACKER : GoogleSheetsTransport.STAGED_TEST_WORKBOOK,
            () -> "synthetic-token", this,
            new R79BulkUpload.Pacer(() -> ticks[0], delay -> ticks[0] += delay), foreground != null, observedRevisions,readOnly);
        // Existing deterministic wire tests exercise the grouping path; the
        // production benchmark also explicitly tests low and actual headroom.
        if(!productionHeapPolicy)result.fixtureLedgerGrouping(()->true);
        return result;
    }

    @Override public HttpsURLConnection open(URL url) {
        return new HttpsURLConnection(url) {
            private final ByteArrayOutputStream body = new ByteArrayOutputStream();
            private Reply reply;

            @Override public int getResponseCode() throws IOException {
                if (reply == null) reply = respond(url, getRequestMethod(), body.toByteArray());
                return reply.code;
            }
            @Override public String getHeaderField(String name) {
                if (reply == null || !"Retry-After".equalsIgnoreCase(name)) return null;
                return reply.code == 429 ? "1" : reply.retryAfter;
            }
            @Override public InputStream getInputStream() throws IOException {
                getResponseCode();
                if(reply.oversize){
                    // Stream the oversized body rather than allocating it in the fixture.
                    // The actual transport must stop at its decompressed byte ceiling.
                    return new InputStream(){
                        int left=reply.oversizeBytes;
                        @Override public int read(){if(left==0)return -1;left--;return 32;}
                        @Override public int read(byte[] bytes,int off,int len){
                            if(len==0)return 0;if(left==0)return -1;
                            int n=Math.min(left,len);Arrays.fill(bytes,off,off+n,(byte)32);left-=n;return n;
                        }
                    };
                }
                if(reply.streamedBody!=null)return reply.streamedBody;
                byte[] encoded=reply.body.toString().getBytes(StandardCharsets.UTF_8);
                synchronized (SpreadsheetFixture.this) {
                    largestResponseBytes = Math.max(largestResponseBytes, encoded.length);
                    if (reply.aiCells > 0) {
                        successfulAiResponseBytes+=encoded.length;
                        Runtime runtime = Runtime.getRuntime();
                        measuredAiReadCells = Math.max(measuredAiReadCells, reply.aiCells);
                        measuredAiReadBytes = Math.max(measuredAiReadBytes, encoded.length);
                        measuredAiReadHeap = Math.max(measuredAiReadHeap, runtime.totalMemory() - runtime.freeMemory());
                    }
                }
                return new ByteArrayInputStream(encoded);
            }
            @Override public OutputStream getOutputStream() { return body; }
            @Override public void disconnect() {}
            @Override public boolean usingProxy() { return false; }
            @Override public void connect() { throw new AssertionError("Fixture must stay in-process"); }
            @Override public String getCipherSuite() { return "fixture"; }
            @Override public Certificate[] getLocalCertificates() { return null; }
            @Override public Certificate[] getServerCertificates() throws SSLPeerUnverifiedException {
                throw new SSLPeerUnverifiedException("In-process fixture");
            }
        };
    }

    private synchronized Reply respond(URL url, String method, byte[] payload) throws IOException {
        Uri uri = Uri.parse(url.toString());
        String path = uri.getPath();
        if (!"https".equals(uri.getScheme()) || path == null) throw new AssertionError("Unexpected fixture URL");
        try {
            if (stage != null) return stage.respond(uri, path, method, payload);
            if ("GET".equals(method)) {
                reads++;
                if ("www.googleapis.com".equals(uri.getHost()) && path.equals("/drive/v3/files/" + TRACKER)) {
                    if(foreground!=null && foreground.fault.equals("revision unavailable 503")){
                        foreground.fault="";return new Reply(503,new JSONObject());
                    }
                    return ok(new JSONObject().put("id", TRACKER).put("version", Long.toString(fixtureRevision())).put("trashed", false));
                }
                require("sheets.googleapis.com".equals(uri.getHost()), "Unexpected fixture GET host");
                if (unavailableReads > 0) {
                    unavailableReads--;
                    Reply unavailable = new Reply(503, new JSONObject());
                    unavailable.retryAfter = unavailableRetryAfter;
                    return unavailable;
                }
                if (path.equals(SHEETS)) {
                    List<String> ranges = uri.getQueryParameters("ranges");
                    if (foreground != null && (AiStageSheetsBackend.FOREGROUND_FIELDS.equals(uri.getQueryParameter("fields")) || "false".equals(uri.getQueryParameter("includeGridData")))) {
                        return ok(foreground.metadata());
                    }
                    if (foreground != null && !ranges.isEmpty() && foreground.range(ranges.get(0)).matches()) {
                        if(ranges.size()>1&&foreground.fault.equals("retained pair timeout")){
                            foreground.fault="";throw new SocketTimeoutException("Synthetic retained pair timeout");
                        }
                        if(ranges.size()>1&&foreground.fault.equals("retained pair oversize")){
                            foreground.fault="";Reply oversized=new Reply(200,new JSONObject(),true);
                            oversized.oversizeBytes=EvidenceStore.LIMIT+1;return oversized;
                        }
                        Reply reply = ledger instanceof ScaleRows ? foreground.pagedResponse(ranges)
                            : ok(foreground.rawRanges(ranges));
                        for (String range : ranges) {
                            Matcher selected = foreground.range(range);
                            require(selected.matches(), "AI read measurement range");
                            int width = 0;
                            for (char c : selected.group(3).toCharArray()) width = width * 26 + c - 'A' + 1;
                            reply.aiCells += (Integer.parseInt(selected.group(4)) - Integer.parseInt(selected.group(2)) + 1) * width;
                        }
                        measuredAiReadCells=Math.max(measuredAiReadCells,reply.aiCells);
                        return reply;
                    }
                    if(ranges.size()>1 && !readFaults.isEmpty() && SheetsSnapshot.TAB.equals(range(ranges.get(0)).group(1))){
                        GroupedReadFault fault=readFaults.removeFirst();groupedFaults++;ledgerReadRequests++;
                        if(fault==GroupedReadFault.TIMEOUT)throw new SocketTimeoutException("Synthetic grouped history timeout");
                        return new Reply(200,new JSONObject(),true);
                    }
                    // Avoid allocating a second server-side JSON object tree in
                    // the same 192 MiB emulator heap for a wide contiguous proof.
                    if(!ranges.isEmpty()){
                        Matcher r=range(ranges.get(0));
                        if(SheetsSnapshot.TAB.equals(r.group(1))&&
                            ((productionHeapPolicy&&ledger.size()>=R217HistoryScan.SEGMENTED_MIN_ROWS)||
                             (ranges.size()==1&&last(r)-first(r)+1>R85HistoryRead.RAW_PAGE)))
                            return streamedGrid(ranges,true);
                        if(R88Projection.TAB.equals(r.group(1))&&productionHeapPolicy)
                            return streamedGrid(ranges,false);
                    }
                    return ok(ranges.isEmpty() ? metadata() : raw(ranges));
                }
                if (path.startsWith(SHEETS + "/values/")) {
                    Matcher range = range(path.substring((SHEETS + "/values/").length()));
                    require(SheetsSnapshot.TAB.equals(range.group(1)), "Unexpected alternate read sheet");
                    return ok(new JSONObject().put("values", new JSONArray(page(ledger, first(range), last(range)))));
                }
            }
            if ("POST".equals(method) && "sheets.googleapis.com".equals(uri.getHost())) {
                writes++;
                JSONObject data = new JSONObject(new String(payload, StandardCharsets.UTF_8));
                if (path.equals(SHEETS + "/values/'" + SheetsSnapshot.TAB + "'!A:L:append")) {
                    require("RAW".equals(uri.getQueryParameter("valueInputOption")), "Ledger must stay RAW");
                    return append(data.getJSONArray("values"));
                }
                if (path.equals(SHEETS + ":batchUpdate")) {
                    JSONArray edits = data.getJSONArray("requests");
                    if (foreground != null && edits.length() > 1 && edits.getJSONObject(1).has("createDeveloperMetadata")) {
                        return foreground.create(edits);
                    }
                    return updateGrid(data);
                }
                if (path.equals(SHEETS + "/values:batchUpdateByDataFilter")) {
                    require("RAW".equals(data.getString("valueInputOption")), "Roster must stay RAW");
                    JSONArray entries = data.getJSONArray("data");
                    require(entries.length() > 0, "Expected managed grid");
                    JSONObject entry = entries.getJSONObject(0);
                    JSONObject target = entry.getJSONObject("dataFilter").getJSONObject("gridRange");
                    if (foreground != null && foreground.grids.containsKey(target.getInt("sheetId"))) {
                        return foreground.writeBatch(entries);
                    }
                    require(entries.length() == 1, "Unexpected roster grid count");
                    require(target.getInt("sheetId") == R88Projection.ID && target.getInt("startRowIndex") == 0
                        && target.getInt("endRowIndex") == roster.size(), "Wrong managed grid");
                    roster = rows(entry.getJSONArray("values"), R88Projection.WIDTH, false);
                    rosterWrites++;
                    if(postRosterRaceArmed){postRosterRaceArmed=false;postRosterRacePending=true;}
                    if (!observedRevisions) revision++;
                    return ok(new JSONObject());
                }
            }
            throw new AssertionError("Unmodeled simulated Sheets route: " + method + " " + path);
        } catch (JSONException e) {
            throw new AssertionError("Malformed simulated Sheets request or response", e);
        }
    }

    private Reply append(JSONArray values) throws IOException, JSONException {
        Fault fault = nextAppend;
        nextAppend = Fault.NONE;
        if (fault == Fault.SHEETS_429) return new Reply(429, new JSONObject());
        if (fault == Fault.UNCOMMITTED_TIMEOUT) throw new SocketTimeoutException("Synthetic interruption before commit");
        List<List<String>> batch = rows(values, 12, false);
        require(!batch.isEmpty(), "Empty ledger append");
        int start = ledger.size() + 1;
        ledger.addAll(batch);
        appends++;
        if (!observedRevisions || appends <= 2) revision++;
        String cells = "A" + start + ":L" + ledger.size();
        if (fault == Fault.CORRUPT_APPEND_READBACK) corruptRange = "'" + SheetsSnapshot.TAB + "'!" + cells;
        return ok(new JSONObject().put("updates", new JSONObject()
            .put("updatedRange", "'" + SheetsSnapshot.TAB + "'!" + cells).put("updatedRows", batch.size())));
    }

    private Reply updateGrid(JSONObject body) throws JSONException {
        JSONArray requests = body.getJSONArray("requests");
        for (int i = 0; i < requests.length(); i++) {
            JSONObject request = requests.getJSONObject(i);
            if (request.has("addSheet")) {
                JSONObject properties = request.getJSONObject("addSheet").getJSONObject("properties");
                require(roster.isEmpty() && properties.getInt("sheetId") == R88Projection.ID
                    && R88Projection.TAB.equals(properties.getString("title")), "Invalid managed grid creation");
            } else if (request.has("appendDimension")) {
                JSONObject grow = request.getJSONObject("appendDimension");
                require(grow.getInt("sheetId") == R88Projection.ID && !roster.isEmpty(), "Wrong grid expansion");
                roster.addAll(Collections.nCopies(grow.getInt("length"), R88Projection.blank()));
            } else if (request.has("updateCells")) {
                JSONObject update = request.getJSONObject("updateCells");
                require(update.getJSONObject("range").getInt("sheetId") == R88Projection.ID, "Wrong roster sheet");
                JSONArray nativeRows = update.getJSONArray("rows");
                JSONArray values = new JSONArray();
                for (int j = 0; j < nativeRows.length(); j++) values.put(nativeRows.getJSONObject(j).getJSONArray("values"));
                roster = rows(values, R88Projection.WIDTH, true);
                rosterWrites++;
            } else throw new AssertionError("Unmodeled roster request");
        }
        if (!observedRevisions) revision++;
        return ok(new JSONObject());
    }

    private JSONObject metadata() throws JSONException {
        JSONArray sheets = new JSONArray().put(new JSONObject().put("properties",
            properties(SheetsSnapshot.TAB, 1, 12, ledgerRows())));
        if (!roster.isEmpty()) sheets.put(new JSONObject().put("properties",
            properties(R88Projection.TAB, R88Projection.ID, R88Projection.WIDTH, roster.size())));
        return new JSONObject().put("spreadsheetId", TRACKER).put("sheets", sheets);
    }

    private void recordLedgerRead(int logicalPages){
            if (heapBeforeLedgerRead == 0) {
                Runtime runtime = Runtime.getRuntime();
                heapBeforeLedgerRead = runtime.totalMemory() - runtime.freeMemory();
            }
            ledgerPageReads += logicalPages;
            ledgerReadRequests++;
            if(postRosterRacePending){postRosterRacePending=false;postRosterRevisionRaces++;revision++;}
            if(allocationSourceRace){allocationSourceRace=false;publicationRaceCount++;revision++;}
            if (advanceOnNextLedgerPage) {
                advanceOnNextLedgerPage = false;
                revision++;
            }
    }
    private Reply streamedGrid(List<String> ranges,boolean isLedger)throws JSONException,IOException{
        String tab=isLedger?SheetsSnapshot.TAB:R88Projection.TAB;
        List<List<String>> rows=isLedger?ledger:roster;
        int pages=0;
        for(String cells:ranges){Matcher r=range(cells);require(tab.equals(r.group(1)),"Mixed grid read");
            if(last(r)>1)pages+=(last(r)-first(r)+R85HistoryRead.RAW_PAGE)/R85HistoryRead.RAW_PAGE;}
        if(isLedger&&pages>0)recordLedgerRead(pages);
        // Freeze the selected row references at response time. Serialize only the
        // current row when read, avoiding whole-response growth and copy buffers.
        final List<List<List<String>>> blocks=new ArrayList<>();
        final List<Integer> starts=new ArrayList<>();
        for(String cells:ranges){
            Matcher r=range(cells);
            int begin=first(r),end=Math.min(last(r),rows.size());
            starts.add(begin-1);
            if(rows instanceof ScaleRows&&!cells.equals(corruptRange)){
                blocks.add(begin>end?Collections.emptyList():((ScaleRows)rows).snapshot().subList(begin-1,end));
                continue;
            }
            List<List<String>> block=new ArrayList<>();
            for(int row=begin;row<=end;row++){
                List<String> values=rows.get(row-1);
                if(row==begin&&cells.equals(corruptRange)){
                    corruptRange=null;values=new ArrayList<>(values);values.set(0,"synthetic mismatch");
                }
                block.add(values);
            }
            blocks.add(block);
        }
        final String prefix="{\"spreadsheetId\":"+JSONObject.quote(TRACKER)+",\"sheets\":[{\"properties\":"+
            properties(tab,isLedger?1:R88Projection.ID,isLedger?12:R88Projection.WIDTH,
                isLedger?ledgerRows():roster.size()).toString()+",\"data\":[";
        Reply result=ok(new JSONObject());
        result.streamedBody=new InputStream(){
            int block=0,row=-1,offset;
            byte[] chunk=prefix.getBytes(StandardCharsets.UTF_8);
            long size=chunk.length;
            private String next()throws JSONException{
                if(block>blocks.size())return null;
                if(block==blocks.size()){block++;return "]}]}";}
                if(row<0){
                    row=0;
                    return (block==0?"":",")+"{\"startRow\":"+starts.get(block)+",\"startColumn\":0,\"rowData\":[";
                }
                if(row==blocks.get(block).size()){block++;row=-1;return "]}";}
                JSONArray literal=new JSONArray();
                for(String value:blocks.get(block).get(row))
                    literal.put(value.isEmpty()?new JSONObject():new JSONObject().put("userEnteredValue",
                        new JSONObject().put("stringValue",value)));
                return (row++==0?"":",")+new JSONObject().put("values",literal).toString();
            }
            private boolean ready()throws IOException{
                if(offset<chunk.length)return true;
                try{
                    String part=next();
                    if(part==null)return false;
                    chunk=part.getBytes(StandardCharsets.UTF_8);offset=0;size+=chunk.length;
                    synchronized(SpreadsheetFixture.this){
                        largestResponseBytes=Math.max(largestResponseBytes,size);
                    }
                    return true;
                }catch(JSONException e){throw new IOException(e);}
            }
            @Override public int read()throws IOException{return ready()?chunk[offset++]&255:-1;}
            @Override public int read(byte[] buf,int off,int len)throws IOException{
                if(off<0||len<0||len>buf.length-off)throw new IndexOutOfBoundsException();
                if(len==0)return 0;
                if(!ready())return -1;
                int n=Math.min(len,chunk.length-offset);
                System.arraycopy(chunk,offset,buf,off,n);offset+=n;return n;
            }
        };
        return result;
    }

    private JSONObject raw(List<String> ranges) throws JSONException {
        String tab = range(ranges.get(0)).group(1);
        boolean isLedger = SheetsSnapshot.TAB.equals(tab);
        if (isLedger && last(range(ranges.get(0))) > 1) recordLedgerRead(ranges.size());
        require(isLedger || R88Projection.TAB.equals(tab), "Unknown RAW grid");
        JSONArray data = new JSONArray();
        for (String cells : ranges) {
            Matcher requested = range(cells);
            require(tab.equals(requested.group(1)), "Mixed grid read");
            List<List<String>> selected = page(isLedger ? ledger : roster, first(requested), last(requested));
            if (cells.equals(corruptRange)) {
                corruptRange = null;
                List<String> corrupted = new ArrayList<>(selected.get(0));
                corrupted.set(0, "synthetic mismatch");
                selected.set(0, corrupted);
            }
            JSONArray nativeRows = new JSONArray();
            for (List<String> row : selected) {
                JSONArray values = new JSONArray();
                for (String value : row) values.put(value.isEmpty() ? new JSONObject()
                    : new JSONObject().put("userEnteredValue", new JSONObject().put("stringValue", value)));
                nativeRows.put(new JSONObject().put("values", values));
            }
            data.put(new JSONObject().put("startRow", first(requested) - 1).put("startColumn", 0).put("rowData", nativeRows));
        }
        JSONObject sheet = new JSONObject().put("properties",
            properties(tab, isLedger ? 1 : R88Projection.ID, isLedger ? 12 : R88Projection.WIDTH,
                isLedger ? ledgerRows() : roster.size())).put("data", data);
        return new JSONObject().put("spreadsheetId", TRACKER).put("sheets", new JSONArray().put(sheet));
    }

    private static JSONObject properties(String title, int id, int width, int height) throws JSONException {
        return new JSONObject().put("title", title).put("sheetId", id).put("sheetType", "GRID")
            .put("gridProperties", new JSONObject().put("rowCount", height).put("columnCount", width));
    }

    private final class Foreground {
        private final int pointerId = 901;
        boolean compactFixture;Map<?,?> compactExpected;
        private final Pattern range = Pattern.compile("'(BF AI [^']+)'!A([1-9][0-9]*):([A-Z]+)([1-9][0-9]*)");
        private final Map<Integer, AiStagePlan.Grid> grids = new HashMap<>();
        private final Map<Integer, List<List<String>>> values = new HashMap<>();
        int valueWrites, pointerWrites, allocations, literalReads, writesAtFirstPointer, metadataRaces, literalReadsAtNextBatch;
        boolean revisionDuringMetadata, watchNextBatch;
        String fault = "";

        Foreground() { add(new AiStagePlan.Grid(pointerId, 1, 1, "pointer")); }

        private void add(AiStagePlan.Grid grid) {
            grids.put(grid.id, grid);
            values.put(grid.id, new ArrayList<>(Collections.nCopies(grid.rows, Collections.emptyList())));
        }

        String pointer() {
            List<String> row = values.get(pointerId).get(0);
            return row.isEmpty() ? "" : row.get(0);
        }

        private String title(AiStagePlan.Grid grid) {
            return grid.id == pointerId ? AiStageSheetsBackend.POINTER_TITLE
                : AiStageSheetsBackend.stageTitle(grid.id, grid.owner);
        }

        Matcher range(String value) { return range.matcher(value); }

        JSONObject metadata() throws JSONException {
            JSONObject book = SpreadsheetFixture.this.metadata();
            JSONArray tabs = book.getJSONArray("sheets");
            tabs.put(new JSONObject().put("properties", properties("Manual notes", 19, 2, 2)));
            if(packedScaleFiller>0)tabs.put(new JSONObject().put("properties",properties("Fictional occupied capacity",20,1,packedScaleFiller)));
            for (AiStagePlan.Grid grid : grids.values()) {
                JSONObject location = new JSONObject().put("sheetId", grid.id);
                JSONObject marker = new JSONObject().put("metadataKey", AiStageSheetsBackend.OWNER_KEY)
                    .put("metadataValue", grid.owner).put("location", location);
                tabs.put(new JSONObject().put("properties", properties(title(grid), grid.id, grid.cols, grid.rows)
                    .put("hidden", grid.id != pointerId))
                    .put("developerMetadata", new JSONArray().put(marker)));
            }
            if (fault.equals("stale revision")) { revision++; fault = ""; }
            if(postAllocationRace){postAllocationRace=false;publicationRaceCount++;revision++;}
            if (revisionDuringMetadata) {
                revisionDuringMetadata = false;
                revision++;
                metadataRaces++;
            }
            JSONObject marker = new JSONObject().put("metadataKey", AiStageSheetsBackend.WORKBOOK_KEY)
                .put("metadataValue", AiStageSheetsBackend.WORKBOOK_VERSION)
                .put("location", new JSONObject().put("spreadsheet", true));
            if (!fault.equals("no workbook approval")) book.put("developerMetadata", new JSONArray().put(marker));
            return book;
        }

        Reply create(JSONArray requests) throws JSONException, IOException {
            List<AiStagePlan.Grid> additions = new ArrayList<>();
            for (int i = 0; i < requests.length(); i += 2) {
                JSONObject tab = requests.getJSONObject(i).getJSONObject("addSheet").getJSONObject("properties");
                JSONObject shape = tab.getJSONObject("gridProperties");
                JSONObject marker = requests.getJSONObject(i + 1).getJSONObject("createDeveloperMetadata")
                    .getJSONObject("developerMetadata");
                int id = tab.getInt("sheetId");
                require(id >= 20_000 && !grids.containsKey(id) && tab.getBoolean("hidden"), "AI grid ownership");
                require(marker.getJSONObject("location").getInt("sheetId") == id
                    && AiStageSheetsBackend.OWNER_KEY.equals(marker.getString("metadataKey")), "AI grid marker identity");
                AiStagePlan.Grid grid = new AiStagePlan.Grid(id, shape.getInt("rowCount"), shape.getInt("columnCount"),
                    marker.getString("metadataValue"));
                require(title(grid).equals(tab.getString("title")), "AI grid title");
                additions.add(grid);
            }
            if(packedScaleFiller>0){long occupied=(long)allocatedLedgerRows*12+(long)roster.size()*R88Projection.WIDTH+4+packedScaleFiller;for(AiStagePlan.Grid g:grids.values())occupied+=(long)g.rows*g.cols;long added=0;for(AiStagePlan.Grid g:additions)added+=(long)g.rows*g.cols;AiWorkbookCapacity.require(occupied,added);}
            if(fault.equals("uncommitted allocation")){fault="";throw new SocketTimeoutException("Synthetic allocation response lost before commit");}
            for (AiStagePlan.Grid grid : additions) add(grid);
            allocations++;
            if(publicationRaces)postAllocationRace=true;
            if (!observedRevisions) revision++;
            if (fault.equals("lost allocation")) {
                fault = "";
                throw new SocketTimeoutException("Synthetic allocation response lost after commit");
            }
            return ok(new JSONObject());
        }

        Reply writeBatch(JSONArray entries) throws JSONException, IOException {
            if (watchNextBatch) {
                literalReadsAtNextBatch = literalReads;
                watchNextBatch = false;
            }
            if (fault.equals("quota")) { fault = ""; return new Reply(429, new JSONObject()); }
            if (fault.equals("uncommitted write") || (fault.equals("uncommitted pointer")
                    && entries.length() == 1 && entries.getJSONObject(0).getJSONObject("dataFilter")
                        .getJSONObject("gridRange").getInt("sheetId") == pointerId)) {
                fault = "";
                throw new SocketTimeoutException("Synthetic response lost before commit");
            }
            require(entries.length() <= AiStagePlan.BATCH_CHUNKS, "AI write group size");
            boolean pointer = false;
            for (int i = 0; i < entries.length(); i++) {
                JSONObject entry = entries.getJSONObject(i);
                JSONObject target = entry.getJSONObject("dataFilter").getJSONObject("gridRange");
                if (write(target, entry.getJSONArray("values"))) {
                    require(entries.length() == 1, "Pointer must have its own POST");
                    pointer = true;
                }
            }
            if(publicationRaces){
                if(pointer)pointerReadbackRace=true;
                else if(dataRaceArmed){dataRaceArmed=false;dataReadbackRace=true;}
            }
            if (!observedRevisions) revision++;
            if (fault.equals("coalesced write")) { revision += 2; fault = ""; }
            if (fault.equals("delayed metadata revision")) { revisionDuringMetadata = true; fault = ""; }
            if (fault.equals("unversioned ledger edit") && !pointer) {
                editFirstLevel("149");
                fault = "";
            }
            if (fault.equals("lost write")) {
                fault = "";
                throw new SocketTimeoutException("Synthetic AI values response lost after commit");
            }
            if(fault.equals("unavailable after write")){
                fault="";return new Reply(503,new JSONObject());
            }
            return ok(new JSONObject());
        }

        private boolean write(JSONObject target, JSONArray payload) throws JSONException, IOException {
            AiStagePlan.Grid grid = grids.get(target.getInt("sheetId"));
            require(grid != null, "Unexpected AI write target");
            int start = target.getInt("startRowIndex"), end = target.getInt("endRowIndex");
            List<List<String>> data = values.get(grid.id);
            require(target.getInt("startColumnIndex") == 0 && target.getInt("endColumnIndex") == grid.cols
                && start >= 0 && end <= grid.rows && end - start == payload.length(), "AI write bounds");
            List<List<String>> input = rows(payload, grid.cols, false);
            for (int i = 0; i < input.size(); i++) {
                require(grid.id == pointerId || data.get(start + i).isEmpty(), "Repeated or nonblank staged write");
                data.set(start + i, input.get(i));
            }
            if (grid.id == pointerId) {
                if (pointerWrites == 0) writesAtFirstPointer = valueWrites;
                pointerWrites++;
                if(compactFixture){
                    require(compactExpected!=null&&AiCompactBundleTest.text(compactExpected).equals(pointer()),"unexpected compact pointer");
                    List<AiCompactBundle.Grid> layout=new ArrayList<>();for(AiStagePlan.Grid g:grids.values())layout.add(new AiCompactBundle.Grid(g.id,g.rows,g.cols,g.owner));
                    AiCompactBundle.Backend proof=new AiCompactBundle.Backend(){
                        public AiCompactBundle.Observation inspect()throws IOException{return new AiCompactBundle.Observation(pointer(),(String)compactExpected.get("source_sha256"),revision,layout);}
                        public AiCompactDetails.Rows rows(int id)throws IOException{List<List<String>> rows=values.get(id);if(rows==null)throw new IOException("fixture missing grid");return AiCompactDetailsTest.memory(rows);}
                        public AiPackedDetails.Decoder packedDecoder(){return AiPackedAndroidDecoder::group;}
                        public boolean foregroundSchema(){return AiCompactPublication.foregroundCandidate(compactExpected);}
                    };
                    if(AiSegmentedBundle.isPacked(compactExpected.get("schema")))AiPackedBundle.verify(compactExpected,proof);else AiCompactBundle.verify(compactExpected,proof);
                }else verifiedTables();
            } else valueWrites++;
            return grid.id == pointerId;
        }

        JSONObject rawRanges(List<String> ranges) throws JSONException, IOException {
            beforeRead(ranges);
            return rawResponse(ranges);
        }

        void beforeRead(List<String> ranges) throws IOException {
            if (fault.equals("wide literal response timeout") && ranges.size() > AiStagePlan.BATCH_CHUNKS) {
                fault = "";
                throw new SocketTimeoutException("Synthetic grouped read exceeded server time");
            }
            literalReads++;
            // One revision at planning pointer read, one during allocation source proof.
            // The schedule is armed only after a durable source has been prepared by the test.
            if(publicationRaces&&planningRaceArmed&&ranges.size()==1&&range(ranges.get(0)).matches()
                    &&ranges.get(0).contains(AiStageSheetsBackend.POINTER_TITLE)){
                planningRaceArmed=false;publicationRaceCount++;revision++;allocationSourceRace=true;
            }
            if(publicationRaces&&prewriteRaceArmed&&!planningRaceArmed&&!allocationSourceRace&&!postAllocationRace&&ranges.size()>1
                    &&ranges.stream().anyMatch(s->s.contains(AiStageSheetsBackend.POINTER_TITLE))){
                prewriteRaceArmed=false;revisionReadsUntilMove=2;
            }
            if(dataReadbackRace){dataReadbackRace=false;publicationRaceCount++;revision++;}
            if(pointerReadbackRace){pointerReadbackRace=false;publicationRaceCount++;revision++;publicationRaces=false;}
        }

        // Synthetic wide-grid reads follow the same reversed tab/range order as rawResponse.
        Reply pagedResponse(List<String> ranges)throws IOException,JSONException{
            beforeRead(ranges);
            Map<Integer,List<int[]>> requests=new java.util.LinkedHashMap<>();
            for(int i=ranges.size()-1;i>=0;i--){
                Matcher m=range(ranges.get(i));
                require(m.matches(),"AI raw range");
                AiStagePlan.Grid grid=null;
                for(AiStagePlan.Grid g:grids.values())if(title(g).equals(m.group(1)))grid=g;
                require(grid!=null,"AI read requested unmanaged grid");
                int start=Integer.parseInt(m.group(2))-1,end=Integer.parseInt(m.group(4)),width=0;
                for(char c:m.group(3).toCharArray())width=26*width+c-'A'+1;
                require(start>=0&&start<end&&end<=grid.rows&&width==grid.cols,"AI read bounds");
                requests.computeIfAbsent(grid.id,k->new ArrayList<>()).add(new int[]{start,end});
            }
            Reply reply=ok(new JSONObject());
            // Keep only compressed wire bytes after each row is serialized.
            ByteArrayOutputStream compressed=new ByteArrayOutputStream();
            long bytes=0;
            try(java.util.zip.GZIPOutputStream gzip=new java.util.zip.GZIPOutputStream(compressed)){
                class Wire {
                    long size;
                    void write(String s)throws IOException{
                        byte[] utf=s.getBytes(StandardCharsets.UTF_8);
                        size+=utf.length;gzip.write(utf);
                    }
                }
                Wire out=new Wire();
                out.write("{\"spreadsheetId\":"+JSONObject.quote(TRACKER)+",\"sheets\":[");
                boolean firstSheet=true;
                for(Map.Entry<Integer,List<int[]>> entry:requests.entrySet()){
                    if(!firstSheet)out.write(",");
                    firstSheet=false;
                    out.write("{\"properties\":{\"sheetId\":"+entry.getKey()+"},\"data\":[");
                    boolean firstBlock=true;
                    for(int[] bounds:entry.getValue()){
                        if(!firstBlock)out.write(",");
                        firstBlock=false;
                        out.write("{\"startRow\":"+bounds[0]+",\"startColumn\":0,\"rowData\":[");
                        for(int i=bounds[0];i<bounds[1];i++){
                            if(i>bounds[0])out.write(",");
                            StringBuilder row=new StringBuilder("{\"values\":[");
                            boolean firstCell=true;
                            for(String value:values.get(entry.getKey()).get(i)){
                                if(!firstCell)row.append(',');
                                firstCell=false;
                                if(value.isEmpty())row.append("{}");
                                else row.append("{\"userEnteredValue\":{\"stringValue\":").append(JSONObject.quote(value)).append("}}");
                            }
                            out.write(row.append("]}").toString());
                        }
                        out.write("]}");
                    }
                    out.write("]}");
                }
                out.write("]}");
                bytes=out.size;
            }
            largestResponseBytes=Math.max(largestResponseBytes,bytes);
            successfulAiResponseBytes+=bytes;
            measuredAiReadBytes=Math.max(measuredAiReadBytes,(int)bytes);
            Runtime runtime=Runtime.getRuntime();
            measuredAiReadHeap=Math.max(measuredAiReadHeap,runtime.totalMemory()-runtime.freeMemory());
            reply.streamedBody=new java.util.zip.GZIPInputStream(new ByteArrayInputStream(compressed.toByteArray()));
            return reply;
        }

        JSONObject rawResponse(List<String> ranges)throws JSONException{
            Map<Integer, JSONObject> byId = new java.util.LinkedHashMap<>();
            // GridData may be grouped by tab and returned in a different order.
            for (int i = ranges.size() - 1; i >= 0; i--) {
                JSONObject tab = raw(ranges.get(i)).getJSONArray("sheets").getJSONObject(0);
                int id = tab.getJSONObject("properties").getInt("sheetId");
                JSONObject prior = byId.putIfAbsent(id, tab);
                if (prior != null) prior.getJSONArray("data").put(tab.getJSONArray("data").getJSONObject(0));
            }
            return new JSONObject().put("spreadsheetId", TRACKER).put("sheets", new JSONArray(byId.values()));
        }

        JSONObject raw(String a1) throws JSONException {
            Matcher selected = range(a1);
            require(selected.matches(), "AI raw range");
            AiStagePlan.Grid grid = null;
            for (AiStagePlan.Grid candidate : grids.values()) {
                if (title(candidate).equals(selected.group(1))) grid = candidate;
            }
            require(grid != null, "AI read requested unmanaged grid");
            int start = Integer.parseInt(selected.group(2)) - 1, end = Integer.parseInt(selected.group(4));
            int columns = 0;
            for (char c : selected.group(3).toCharArray()) columns = columns * 26 + c - 'A' + 1;
            require(columns == grid.cols && end <= grid.rows, "AI read bounds");
            JSONArray nativeRows = new JSONArray();
            for (List<String> data : values.get(grid.id).subList(start, end)) {
                JSONArray cells = new JSONArray();
                for (String value : data) {
                    JSONObject cell = new JSONObject();
                    if (!value.isEmpty()) cell.put("userEnteredValue", new JSONObject().put("stringValue", value));
                    cells.put(cell);
                }
                nativeRows.put(new JSONObject().put("values", cells));
            }
            JSONObject block = new JSONObject().put("startRow", start).put("startColumn", 0).put("rowData", nativeRows);
            JSONObject tab = new JSONObject().put("properties", new JSONObject().put("sheetId", grid.id))
                .put("data", new JSONArray().put(block));
            return new JSONObject().put("spreadsheetId", TRACKER).put("sheets", new JSONArray().put(tab));
        }

        Map<String,List<List<String>>> verifiedTables() throws JSONException {
            JSONArray active = new JSONObject(pointer()).getJSONArray("tables");
            Map<String,List<List<String>>> result = new HashMap<>();
            for (int i = 0; i < active.length(); i++) {
                JSONObject table = active.getJSONObject(i);
                AiStagePlan.Grid grid = grids.get(table.getInt("sheetId"));
                List<List<String>> literal = values.get(grid.id);
                require(grid.rows == table.getInt("rows") && grid.cols == table.getInt("cols")
                    && grid.owner.equals(table.getString("owner"))
                    && AiStagePlan.tableDigest(literal).equals(table.getString("sha256")), "Published table is incomplete or differs");
                result.put(table.getString("name"), new ArrayList<>(literal));
            }
            require(result.keySet().equals(new java.util.HashSet<>(AiStagePlan.NAMES)), "All eight AI tables are required");
            return result;
        }
    }

    private final class Stage {
        private final String workbook = GoogleSheetsTransport.STAGED_TEST_WORKBOOK;
        private final String workbookPath = "/v4/spreadsheets/" + workbook;
        private final AiStagePlan plan;
        private final List<AiStagePlan.Chunk> order;
        private final Map<String, AiStagePlan.Chunk> ranges = new HashMap<>();
        private final Map<AiStagePlan.Chunk, List<List<String>>> written = new HashMap<>();
        int commits, metadataReads;
        String pointer, fault = "";

        Stage(AiStagePlan plan) {
            this.plan = plan;
            pointer = plan.oldPointer;
            order = new ArrayList<>(plan.chunks);
            order.add(plan.pointer);
            List<AiStagePlan.Chunk> readable = new ArrayList<>(order);
            readable.addAll(plan.retained);
            for (AiStagePlan.Chunk chunk : plan.retained) written.put(chunk, chunk.rows);
            for (AiStagePlan.Chunk chunk : readable) {
                int width = chunk.width(), start = chunk.start + 1;
                String column = width > 26 ? "" + (char) ('A' + (width - 1) / 26 - 1) : "";
                column += (char) ('A' + (width - 1) % 26);
                ranges.put("'AI''s " + chunk.sheet + "'!A" + start + ":" + column
                    + (chunk.start + chunk.rows.size()), chunk);
            }
        }

        Reply respond(Uri uri, String path, String method, byte[] payload) throws IOException, JSONException {
            if (method.equals("GET")) {
                reads++;
                if ("www.googleapis.com".equals(uri.getHost()) && path.equals("/drive/v3/files/" + workbook)) {
                    return ok(new JSONObject().put("id", workbook).put("version", Long.toString(revision))
                        .put("trashed", false));
                }
                require("sheets.googleapis.com".equals(uri.getHost()) && path.equals(workbookPath), "Unexpected AI read endpoint");
                String range = uri.getQueryParameter("ranges");
                String fields = uri.getQueryParameter("fields");
                if (range == null) {
                    require(AiStageSheetsBackend.METADATA_FIELDS.equals(fields), "Unexpected AI metadata fields");
                    metadataReads++;
                    return ok(metadata());
                }
                require(AiStageSheetsBackend.READ_FIELDS.equals(fields), "Unexpected AI readback fields");
                return ok(raw(range));
            }
            require("POST".equals(method) && "sheets.googleapis.com".equals(uri.getHost())
                && path.equals(workbookPath + "/values:batchUpdateByDataFilter"), "Unexpected AI write endpoint");
            writes++;
            require(commits < order.size(), "Repeated AI write after completion");
            AiStagePlan.Chunk next = order.get(commits);
            require(Arrays.equals(next.rawBytes(), payload), "AI write bytes, bounds or order changed");
            if (fault.equals("quota")) { fault = ""; return new Reply(429, new JSONObject()); }
            written.put(next, next.rows);
            if (next == plan.pointer) pointer = next.rows.get(0).get(0);
            commits++;
            revision++;
            if (fault.equals("lost acknowledgement")) {
                fault = "";
                throw new SocketTimeoutException("Synthetic interruption after commit");
            }
            return ok(new JSONObject());
        }

        private JSONObject metadata() throws JSONException {
            JSONArray tabs = new JSONArray();
            for (AiStagePlan.Grid grid : plan.grids) {
                JSONObject tab = new JSONObject().put("properties", properties("AI's " + grid.id, grid.id, grid.cols, grid.rows));
                if (!grid.owner.equals("manual") && !(fault.equals("ownership") && grid.id == plan.pointer.sheet)) {
                    tab.put("developerMetadata", new JSONArray().put(new JSONObject()
                        .put("metadataKey", AiStageSheetsBackend.OWNER_KEY).put("metadataValue", grid.owner)
                        .put("location", new JSONObject().put("sheetId", grid.id))));
                }
                tabs.put(tab);
            }
            return new JSONObject().put("spreadsheetId", workbook).put("sheets", tabs);
        }

        private JSONObject raw(String range) throws JSONException {
            AiStagePlan.Chunk chunk = ranges.get(range);
            require(chunk != null, "Unbounded staged read");
            JSONArray nativeRows = new JSONArray();
            if (chunk == plan.pointer || written.containsKey(chunk)) {
                List<List<String>> selected = chunk == plan.pointer
                    ? Collections.singletonList(Collections.singletonList(pointer)) : written.get(chunk);
                for (List<String> row : selected) {
                    JSONArray values = new JSONArray();
                    for (String value : row) {
                        JSONObject cell = new JSONObject();
                        if (fault.equals("corrupt retained") && chunk == plan.retained.get(0)
                            && nativeRows.length() == 0 && values.length() == 0) value = "external change";
                        if (!value.isEmpty()) cell.put("userEnteredValue", new JSONObject().put("stringValue", value));
                        values.put(cell);
                    }
                    nativeRows.put(new JSONObject().put("values", values));
                }
            }
            if (chunk == plan.chunks.get(0) && fault.equals("annotated")) {
                nativeRows.put(new JSONObject().put("values", new JSONArray().put(new JSONObject().put("note", "manual"))));
            }
            if (chunk == plan.chunks.get(0) && fault.equals("formula")) {
                JSONObject formula = new JSONObject().put("userEnteredValue", new JSONObject().put("formulaValue", "=1"));
                nativeRows.put(new JSONObject().put("values", new JSONArray().put(formula)));
            }
            JSONObject block = new JSONObject().put("startRow", chunk.start).put("startColumn", 0);
            if (nativeRows.length() > 0) block.put("rowData", nativeRows);
            JSONObject tab = new JSONObject().put("properties", new JSONObject().put("sheetId", chunk.sheet))
                .put("data", new JSONArray().put(block));
            return new JSONObject().put("spreadsheetId", workbook).put("sheets", new JSONArray().put(tab));
        }
    }

    private static List<List<String>> rows(JSONArray input, int width, boolean nativeCells) throws JSONException {
        List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i < input.length(); i++) {
            JSONArray cells = input.getJSONArray(i);
            require(cells.length() == width, "Wrong literal row width");
            List<String> row = new ArrayList<>();
            for (int j = 0; j < width; j++) {
                Object value = nativeCells ? cells.getJSONObject(j).optJSONObject("userEnteredValue") : cells.get(j);
                if (nativeCells) value = value == null ? "" : ((JSONObject) value).get("stringValue");
                require(value instanceof String, "Unexpected nonliteral cell");
                row.add((String) value);
            }
            rows.add(row);
        }
        return rows;
    }

    private static Matcher range(String value) {
        Matcher match = RANGE.matcher(value);
        require(match.matches(), "Unexpected fixture range");
        return match;
    }

    private static int first(Matcher range) { return Integer.parseInt(range.group(2)); }
    private static int last(Matcher range) { return Integer.parseInt(range.group(4)); }
    private static List<List<String>> page(List<List<String>> data, int start, int end) {
        return start > data.size() ? Collections.emptyList()
            : new ArrayList<>(data.subList(start - 1, Math.min(end, data.size())));
    }
    private static Reply ok(JSONObject body) { return new Reply(200, body); }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

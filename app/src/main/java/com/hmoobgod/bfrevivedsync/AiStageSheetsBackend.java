package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import static com.hmoobgod.bfrevivedsync.AiStageJson.require;

/** Exact grid and literal-readback adapter for the staged publisher. */
final class AiStageSheetsBackend implements AiStagedPublisher.Backend {
    static final String OWNER_KEY = "bf_revived_ai_grid_owner";
    static final String WORKBOOK_KEY = "bf_revived_ai_workbook";
    static final String WORKBOOK_VERSION = "foreground-v1";
    static final String POINTER_TITLE = "BF AI Pointer";
    static String stageTitle(int id, String owner) { return "BF AI " + id + " " + owner.substring(6); }
    static final String METADATA_FIELDS = "spreadsheetId,sheets(properties(sheetId,title,sheetType,hidden,"
        + "gridProperties(rowCount,columnCount)),developerMetadata(metadataKey,metadataValue,location(sheetId)))";
    static final String READ_FIELDS = "spreadsheetId,sheets(properties(sheetId),data(startRow,startColumn,"
        + "rowData(values(userEnteredValue,note,dataValidation))))";
    static final String FOREGROUND_FIELDS = METADATA_FIELDS + ",developerMetadata(metadataKey,metadataValue,location(spreadsheet))";
    private static final JSONArray EMPTY = new JSONArray();

    interface Sheets {
        long revision() throws IOException;
        JSONObject metadata() throws IOException;
        JSONObject read(String range) throws IOException;
        default JSONObject readRanges(List<String> ranges) throws IOException {
            require(ranges.size() == 1, "Grouped AI readback unavailable");
            return read(ranges.get(0));
        }
        // Legacy simulated adapters can keep the object decoder. Live transport
        // supplies compact literal pages through the same inspected ranges.
        default List<List<List<String>>> readLiteralRanges(List<String> ranges,List<R115LiteralStream.AiRange> specs)throws IOException{return null;}
        void write(byte[] payload) throws IOException;
        default void verifySource(long revision) throws IOException {}
    }

    private final String tracker;
    private final String source;
    private final boolean foreground;
    private final boolean reconcileMetadata;
    private final Sheets sheets;
    private final java.util.function.BooleanSupplier retainedGrouping;
    private long metadataRevision = -1;
    private List<AiStagePlan.Grid> grids;
    private Map<Integer, String> names;

    AiStageSheetsBackend(String tracker, AiStagePlan plan, Sheets sheets) {
        this(tracker, plan.source, sheets, false);
    }

    AiStageSheetsBackend(String tracker, String source, Sheets sheets, boolean foreground) {
        this(tracker, source, sheets, foreground, false);
    }

    AiStageSheetsBackend(String tracker, String source, Sheets sheets, boolean foreground, boolean reconcileMetadata) {
        this(tracker,source,sheets,foreground,reconcileMetadata,R89ReadBatch::canGroupHistory);
    }

    AiStageSheetsBackend(String tracker,String source,Sheets sheets,boolean foreground,boolean reconcileMetadata,
            java.util.function.BooleanSupplier retainedGrouping){
        this.tracker=tracker;
        this.source=source;
        this.sheets=sheets;
        this.foreground=foreground;
        this.reconcileMetadata=reconcileMetadata;
        this.retainedGrouping=java.util.Objects.requireNonNull(retainedGrouping);
    }

    @Override public AiStagedPublisher.Inspection inspect() throws IOException {
        return inspect(false);
    }

    @Override public AiStagedPublisher.Inspection inspectFresh() throws IOException {
        return inspect(true);
    }

    @Override public void verifySource(long revision) throws IOException {
        sheets.verifySource(revision);
    }

    @Override public long observedRevision() throws IOException { return sheets.revision(); }

    private AiStagedPublisher.Inspection inspect(boolean fresh) throws IOException {
        long revision = sheets.revision();
        require(revision > 0, "AI Sheets revision unavailable");
        if (fresh || revision != metadataRevision) {
            metadataRevision = -1;
            for (int attempt = 0; attempt < 3; attempt++) {
                loadMetadata();
                long after = sheets.revision();
                if (after == revision) {
                    metadataRevision = revision;
                    return new AiStagedPublisher.Inspection(revision, source, grids);
                }
                if (!reconcileMetadata) throw new IOException("AI Sheets changed during metadata read");
                require(after > revision, "AI revision regressed");
                revision = after;
            }
            throw new AiStagedPublisher.RevisionNotSettled();
        }
        return new AiStagedPublisher.Inspection(revision, source, grids);
    }

    private void loadMetadata() throws IOException { loadMetadata(sheets.metadata()); }

    void verifyCleanupMetadata(JSONObject document,List<AiStagePlan.Grid> expected)throws IOException {
        loadMetadata(document);
        require(grids.equals(expected),"cleanup native metadata ownership or layout moved");
    }

    private void loadMetadata(JSONObject document) throws IOException {
        try {
            JSONArray tabs = sheets(document);
            if (foreground) require(workbookApproved(document), "Workbook is not configured for AI publication");
            List<AiStagePlan.Grid> observed = new ArrayList<>();
            Map<Integer, String> titles = new HashMap<>();
            for (int i = 0; i < tabs.length(); i++) {
                JSONObject tab = tabs.getJSONObject(i);
                JSONObject props = tab.getJSONObject("properties");
                require("GRID".equals(props.opt("sheetType")), "Unsupported AI workbook tab type");
                int id = integer(props, "sheetId");
                Object title = props.get("title");
                require(title instanceof String && !((String) title).isEmpty()
                    && !titles.containsValue(title) && titles.put(id, (String) title) == null,
                    "Invalid AI workbook tab identity");
                JSONObject shape = props.getJSONObject("gridProperties");
                String role = owner(tab, id);
                if (foreground && (SheetsSnapshot.TAB.equals(title) || R88Projection.TAB.equals(title))) {
                    require("manual".equals(role), "Ledger and roster cannot be AI publication grids");
                }
                if (foreground && !"manual".equals(role)) {
                    require(("pointer".equals(role) ? POINTER_TITLE : stageTitle(id, role)).equals(title),
                        "AI role is not attached to a managed title");
                    require("pointer".equals(role) != props.optBoolean("hidden"), "AI grid visibility changed");
                }
                observed.add(new AiStagePlan.Grid(id, integer(shape, "rowCount"), integer(shape, "columnCount"), role));
            }
            grids = AiStagePlan.sortedGrids(observed);
            names = titles;
        } catch (JSONException e) {
            throw new IOException("Invalid AI Sheets metadata", e);
        }
    }

    private static boolean workbookApproved(JSONObject book) throws JSONException {
        JSONArray entries = optionalArray(book, "developerMetadata");
        boolean found = false;
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.getJSONObject(i);
            if (!WORKBOOK_KEY.equals(entry.opt("metadataKey"))) continue;
            if (found || !WORKBOOK_VERSION.equals(entry.opt("metadataValue"))
                || !Boolean.TRUE.equals(entry.getJSONObject("location").opt("spreadsheet"))) return false;
            found = true;
        }
        return found;
    }

    private static String owner(JSONObject tab, int id) throws IOException, JSONException {
        JSONArray entries = optionalArray(tab, "developerMetadata");
        String found = null;
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.getJSONObject(i);
            if (!OWNER_KEY.equals(entry.opt("metadataKey"))) continue;
            Object value = entry.get("metadataValue");
            require(found == null && value instanceof String && integer(entry.getJSONObject("location"), "sheetId") == id,
                "Invalid AI grid ownership marker");
            found = (String) value;
            require(found.equals("pointer") || found.matches("stage:[A-Za-z0-9_-]{1,64}"),
                "Invalid AI grid ownership role");
        }
        return found == null ? "manual" : found;
    }

    @Override public List<List<String>> read(AiStagePlan.Chunk chunk) throws IOException {
        return readCells(chunk.sheet, chunk.start, chunk.rows.size(), chunk.width());
    }

    String pointer(int sheet) throws IOException { return readCells(sheet, 0, 1, 1).get(0).get(0); }

    private List<List<String>> readCells(int id, int start, int count, int width) throws IOException {
        try {
            String cells=range(id,start,count,width);
            List<List<List<String>>> literal=sheets.readLiteralRanges(java.util.Collections.singletonList(cells),
                java.util.Collections.singletonList(new R115LiteralStream.AiRange(id,start,count,width)));
            if(literal!=null){require(literal.size()==1,"Incomplete AI readback ranges");return literal.get(0);}
            JSONArray tabs = sheets(sheets.read(cells));
            require(tabs.length() == 1, "Unexpected AI readback tabs");
            JSONObject tab = tabs.getJSONObject(0);
            require(integer(tab.getJSONObject("properties"), "sheetId") == id, "Wrong AI readback tab");
            JSONArray blocks = tab.getJSONArray("data");
            require(blocks.length() == 1, "Unexpected AI readback ranges");
            return cells(blocks.getJSONObject(0), start, count, width);
        } catch (JSONException e) {
            throw new IOException("Invalid AI Sheets readback", e);
        }
    }

    /** Experimental compact-reader adapter. Not called by the V95 publisher.
     * A caller must still verify the complete pointer and source ledger before/after all grids. */
    AiCompactSpool spoolCompactSource(java.io.File privateDir, AiStagePlan.Grid expected,
            String sha, long revision) throws IOException {
        AiStagedPublisher.Inspection before=inspectFresh();
        require(expected!=null&&expected.cols==6&&expected.owner.matches("stage:[A-Za-z0-9_-]{1,64}")
            &&before.revision==revision&&before.grids.contains(expected),"Compact source ownership/revision");
        AiCompactSpool spool=AiCompactSpool.capture(privateDir,new AiCompactDetails.Source(expected.rows,sha),
            (start,count)->readCells(expected.id,start,count,6));
        boolean success=false;
        try{
            AiStagedPublisher.Inspection after=inspectFresh();
            require(after.revision==before.revision&&after.grids.equals(before.grids)&&after.source.equals(before.source),"Compact source observation moved");
            success=true;return spool;
        }finally{if(!success)spool.close();}
    }

    /** Explicit synthetic-only compact read session. Production foreground paths cannot
     * opt in accidentally; no writes or pointer migration. Close releases private spools. */
    CompactReadSession compactSyntheticReader(java.io.File privateDir,int pointerId)throws IOException{
        require(!foreground && GoogleSheetsTransport.STAGED_TEST_WORKBOOK.equals(tracker),"compact synthetic workbook required");
        return new CompactReadSession(privateDir,pointerId);
    }
    /** Read-only foreground-format preview. This session exposes no allocation,
     * journal or pointer mutation operation. Source and ownership are proven by
     * the same configured foreground backend used by the existing sync path. */
    CompactReadSession compactForegroundPreviewReader(java.io.File privateDir,int pointerId)throws IOException{
        require(foreground&&reconcileMetadata&&TrackerBinding.APPROVED.equals(tracker)&&TrackerBinding.permits(tracker),"foreground preview binding");
        return new CompactReadSession(privateDir,pointerId,true);
    }
    class CompactReadSession implements AiCompactBundle.Backend, java.io.Closeable {
        private final java.io.File dir;
        private final int pointerId;
        private final List<AiCompactSpool> spools=new ArrayList<>();
        private AiStagedPublisher.Inspection observed;
        private boolean closed;private final boolean foregroundSchema;
        CompactReadSession(java.io.File dir,int pointerId){this(dir,pointerId,false);}
        CompactReadSession(java.io.File dir,int pointerId,boolean foregroundSchema){this.dir=dir;this.pointerId=pointerId;this.foregroundSchema=foregroundSchema;}
        @Override public boolean foregroundSchema(){return foregroundSchema;}
        void verifyBoundSource(AiCompactBundle.Observation at)throws IOException{
            require(foregroundSchema&&!closed&&source.equals(at.source),"foreground preview source binding");
            require(at.same(inspect()),"foreground preview observation changed");
            sheets.verifySource(at.revision);
            require(at.same(inspect()),"foreground preview source changed");
        }
        @Override public AiCompactBundle.Observation inspect()throws IOException{
            require(!closed,"compact session closed");
            AiStagedPublisher.Inspection fresh=inspectFresh();
            require(fresh.grids.contains(new AiStagePlan.Grid(pointerId,1,1,"pointer")),"compact pointer ownership");
            String value=pointer(pointerId);
            R112StableRead.sameRevision(fresh.revision,sheets.revision());
            List<AiCompactBundle.Grid> layout=new ArrayList<>();
            for(AiStagePlan.Grid g:fresh.grids)layout.add(new AiCompactBundle.Grid(g.id,g.rows,g.cols,g.owner));
            observed=fresh;return new AiCompactBundle.Observation(value,fresh.source,fresh.revision,layout);
        }
        private AiStagePlan.Grid retainedGrid(int sheet)throws IOException{
            require(!closed&&observed!=null,"compact observation required");
            AiStagePlan.Grid selected=null;for(AiStagePlan.Grid g:observed.grids)if(g.id==sheet)selected=g;
            require(selected!=null&&selected.owner.matches("stage:[A-Za-z0-9_-]{1,64}"),"compact read ownership");
            return selected;
        }
        @Override public AiCompactDetails.Rows rows(int sheet)throws IOException{
            final AiStagePlan.Grid grid=retainedGrid(sheet);
            return (start,count,sink)->{
                require(!closed&&start>=0&&count>0&&(long)start+count<=grid.rows&&count<=AiStagePlan.MAX_ROWS&&(long)count*grid.cols<=AiStagePlan.MAX_CELLS,"compact literal page");
                List<List<String>> rows=readCells(sheet,start,count,grid.cols);require(rows.size()==count,"compact literal page count");
                for(List<String> row:rows)sink.row(row);
            };
        }
        @Override public void compareRetained(List<AiStagePlan.Chunk> chunks)throws IOException{
            require(!chunks.isEmpty()&&chunks.size()<=2,"retained group size");
            for(AiStagePlan.Chunk c:chunks){
                AiStagePlan.Grid grid=retainedGrid(c.sheet);
                require(c.start>=0&&!c.rows.isEmpty()&&(long)c.start+c.rows.size()<=grid.rows&&c.width()==grid.cols
                    &&c.rows.size()<=AiStagePlan.MAX_ROWS&&(long)c.rows.size()*grid.cols<=AiStagePlan.MAX_CELLS,"compact retained range");
            }
            // Reuse the existing exact bounded readback and timeout/size split.
            // On smaller heaps use the original sequential read path.
            if(chunks.size()>1&&retainedGrouping.getAsBoolean())AiStageSheetsBackend.this.comparePublished(chunks);
            else AiCompactBundle.Backend.super.compareRetained(chunks);
        }
        @Override public AiPackedDetails.Decoder packedDecoder(){return AiPackedAndroidDecoder::group;}
        @Override public AiCompactDetails.Rows physical(AiCompactBundle.Grid grid,String sha)throws IOException{
            require(!closed&&observed!=null,"compact observation required");
            AiCompactSpool spool=spoolCompactSource(dir,new AiStagePlan.Grid(grid.id,grid.rows,grid.cols,grid.owner),sha,observed.revision);
            spools.add(spool);return spool;
        }
        void releaseSpools()throws IOException{
            IOException error=null;for(AiCompactSpool spool:spools)try{spool.close();}catch(IOException e){if(error==null)error=e;else error.addSuppressed(e);}spools.clear();if(error!=null)throw error;
        }
        @Override public void close()throws IOException{closed=true;releaseSpools();}
    }

    interface CompactAllocator { void allocate(List<AiCompactBundle.Grid> additions)throws IOException; }
    interface CompactSourceCheck { void verify(long revision,String sha)throws IOException; }
    /** Only the fictional in-process workbook may exercise this writer. Allocation
     * and ledger proof are mandatory explicit fixture adapters, not live authorization. */
    CompactWriteSession compactSyntheticWriter(java.io.File dir,int pointerId,CompactAllocator allocator,CompactSourceCheck proof)throws IOException{
        require(!foreground && GoogleSheetsTransport.STAGED_TEST_WORKBOOK.equals(tracker)&&allocator!=null&&proof!=null,"compact synthetic writer required");
        return new CompactWriteSession(dir,pointerId,allocator,proof);
    }
    // Only the explicitly injected fictional private acceptance transport can
    // acquire this adapter. Production V95 never enables compact publication.
    CompactWriteSession compactForegroundFixtureWriter(java.io.File dir,int pointerId,CompactAllocator allocator)throws IOException{
        require(foreground&&reconcileMetadata&&TrackerBinding.PRIVATE_ACCEPTANCE&&"BFRevivedAcceptanceFixture".equals(tracker)&&allocator!=null,"compact foreground fixture required");
        return new CompactWriteSession(dir,pointerId,allocator,(at,sha)->sheets.verifySource(at));
    }
    CompactWriteSession compactForegroundFixtureWriter(java.io.File dir,int pointerId,CompactAllocator allocator,boolean schema)throws IOException{
        require(foreground&&reconcileMetadata&&TrackerBinding.PRIVATE_ACCEPTANCE&&"BFRevivedAcceptanceFixture".equals(tracker)&&allocator!=null,"compact foreground fixture required");
        return new CompactWriteSession(dir,pointerId,allocator,(at,sha)->sheets.verifySource(at),schema);
    }
    final class CompactWriteSession extends CompactReadSession implements AiCompactPublication.Backend {
        private final CompactAllocator allocator;private final CompactSourceCheck proof;
        private CompactWriteSession(java.io.File dir,int pointerId,CompactAllocator allocator,CompactSourceCheck proof){this(dir,pointerId,allocator,proof,false);}
        private CompactWriteSession(java.io.File dir,int pointerId,CompactAllocator allocator,CompactSourceCheck proof,boolean schema){super(dir,pointerId,schema);this.allocator=allocator;this.proof=proof;}
        @Override public boolean allowsForegroundPublication(){return foregroundSchema()&&TrackerBinding.PRIVATE_ACCEPTANCE&&"BFRevivedAcceptanceFixture".equals(tracker);}
        @Override public void verifySource(long revision,String sha)throws IOException{require(source.equals(sha),"compact source binding");proof.verify(revision,sha);}
        @Override public void allocate(List<AiCompactBundle.Grid> additions)throws IOException{allocator.allocate(additions);}
        @Override public void write(AiStagePlan.Chunk chunk)throws IOException{AiStageSheetsBackend.this.write(chunk);}
        @Override public void releaseProof()throws IOException{releaseSpools();}
        @Override public boolean packedBatchSupported(){return true;}
        @Override public void writeBatch(List<AiStagePlan.Chunk> chunks)throws IOException{AiStageSheetsBackend.this.writeBatch(chunks);}
        @Override public void compareBatch(List<AiStagePlan.Chunk> chunks,boolean blank)throws IOException{
            comparePacked(chunks,blank);
        }

    }

    // The established literal grouped reader verifies sheet/range identity and
    // exact cells. Split only on bounded transport failures, never on a mismatch.
    // Limit simultaneous response/row allocations even below the write budget.
    private void comparePacked(List<AiStagePlan.Chunk> chunks,boolean blank)throws IOException{
        require(!chunks.isEmpty()&&chunks.size()<=AiStagePlan.BATCH_CHUNKS,"packed readback batch size");
        if(chunks.size()>2){int mid=chunks.size()/2;comparePacked(chunks.subList(0,mid),blank);comparePacked(chunks.subList(mid,chunks.size()),blank);return;}
        List<List<List<String>>> expected=new ArrayList<>(chunks.size());
        for(AiStagePlan.Chunk c:chunks)expected.add(blank?Collections.nCopies(c.rows.size(),Collections.nCopies(c.width(),"")):c.rows);
        try{compare(chunks,expected,AiStagePlan.BATCH_CHUNKS,AiStagePlan.BATCH_CELLS);}
        catch(SocketTimeoutException|PagedSheetRead.TooLarge bounded){
            if(chunks.size()==1)throw bounded;
            comparePacked(chunks.subList(0,1),blank);comparePacked(chunks.subList(1,chunks.size()),blank);
        }
    }

    private String range(int id, int start, int count, int width) throws IOException {
        String sheet = names == null ? null : names.get(id);
        require(sheet != null, "AI range has no inspected tab");
        return "'" + sheet.replace("'", "''") + "'!A" + (start + 1) + ":" + column(width) + (start + count);
    }

    @Override public void compare(List<AiStagePlan.Chunk> chunks, List<List<List<String>>> expected) throws IOException {
        compare(chunks, expected, AiStagePlan.BATCH_CHUNKS + 1, AiStagePlan.BATCH_CELLS + 1);
    }

    @Override public void comparePublished(List<AiStagePlan.Chunk> chunks) throws IOException {
        R89ReadBatch.compareBounded(chunks,group->{
            List<List<List<String>>> expected = new ArrayList<>(group.size());
            for(AiStagePlan.Chunk chunk:group)expected.add(chunk.rows);
            compare(group,expected,AiStagePlan.VERIFY_CHUNKS,AiStagePlan.VERIFY_CELLS);
        });
    }

    private void compare(List<AiStagePlan.Chunk> chunks, List<List<List<String>>> expected,
            int rangeLimit, int cellLimit) throws IOException {
        require(chunks.size() == expected.size() && !chunks.isEmpty()
            && chunks.size() <= rangeLimit, "AI readback batch size");
        try {
            List<String> ranges = new ArrayList<>(chunks.size());
            Map<Long, Integer> pending = new HashMap<>();
            List<R115LiteralStream.AiRange> specs=new ArrayList<>(chunks.size());
            int count = 0;
            for (AiStagePlan.Chunk chunk : chunks) {
                require(pending.put(rangeKey(chunk.sheet, chunk.start), ranges.size()) == null, "Duplicate AI readback range");
                ranges.add(range(chunk.sheet, chunk.start, chunk.rows.size(), chunk.width()));
                specs.add(new R115LiteralStream.AiRange(chunk.sheet,chunk.start,chunk.rows.size(),chunk.width()));
                count += chunk.rows.size() * chunk.width();
            }
            require(count <= cellLimit, "AI readback cell budget");
            List<List<List<String>>> literal=sheets.readLiteralRanges(ranges,specs);
            if(literal!=null){
                require(literal.size()==expected.size(),"Incomplete AI readback ranges");
                for(int i=0;i<literal.size();i++)require(literal.get(i).equals(expected.get(i)),"literal readback mismatch");
                return;
            }
            JSONArray tabs = sheets(sheets.readRanges(ranges));
            Set<Integer> seen = new HashSet<>();
            for (int i = 0; i < tabs.length(); i++) {
                JSONObject tab = tabs.getJSONObject(i);
                int id = integer(tab.getJSONObject("properties"), "sheetId");
                require(seen.add(id), "Duplicate AI readback tab");
                JSONArray blocks = tab.getJSONArray("data");
                require(blocks.length() > 0, "Unexpected AI readback ranges");
                for (int j = 0; j < blocks.length(); j++) {
                    JSONObject block = blocks.getJSONObject(j);
                    int start = offset(block, "startRow");
                    Integer slot = pending.remove(rangeKey(id, start));
                    require(slot != null, "Unexpected AI readback range");
                    AiStagePlan.Chunk chunk = chunks.get(slot);
                    require(cells(block, start, chunk.rows.size(), chunk.width()).equals(expected.get(slot)),
                        "literal readback mismatch");
                }
            }
            require(pending.isEmpty(), "Incomplete AI readback ranges");
        } catch (JSONException e) {
            throw new IOException("Invalid AI Sheets grouped readback", e);
        }
    }

    private static long rangeKey(int id, int start) { return ((long) id << 32) | start; }

    private static List<List<String>> cells(JSONObject block, int start, int count, int width)
            throws IOException, JSONException {
        require(offset(block, "startRow") == start && offset(block, "startColumn") == 0,
            "Wrong AI readback offsets");
        JSONArray data = optionalArray(block, "rowData");
        require(data.length() <= count, "Extra AI readback rows");
        List<List<String>> rows = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            JSONArray values = i < data.length() ? optionalArray(data.getJSONObject(i), "values") : EMPTY;
            require(values.length() <= width, "Extra AI readback cells");
            List<String> row = new ArrayList<>(width);
            for (int j = 0; j < width; j++) row.add(j < values.length() ? literalCell(values.getJSONObject(j)) : "");
            rows.add(row);
        }
        return rows;
    }

    @Override public void write(AiStagePlan.Chunk chunk) throws IOException {
        writeRaw(chunk.rawBytes());
    }

    @Override public void writeBatch(List<AiStagePlan.Chunk> chunks) throws IOException {
        writeRaw(AiStagePlan.rawBatch(chunks));
    }

    private void writeRaw(byte[] bytes) throws IOException {
        try {
            sheets.write(bytes);
        } catch (SheetsRateLimit limited) {
            long seconds = limited.remainingSeconds;
            throw new AiStagedPublisher.QuotaRejected(Math.min(seconds, Long.MAX_VALUE / 1_000) * 1_000);
        }
    }

    private JSONArray sheets(JSONObject response) throws IOException, JSONException {
        require(tracker.equals(response.opt("spreadsheetId")), "Wrong AI workbook");
        return response.getJSONArray("sheets");
    }

    private static String literalCell(JSONObject cell) throws IOException, JSONException {
        require(!cell.has("note") && !cell.has("dataValidation"), "Annotated AI cell");
        if (!cell.has("userEnteredValue")) return "";
        JSONObject entered = cell.getJSONObject("userEnteredValue");
        if (entered.length() == 0) return "";
        Object text = entered.opt("stringValue");
        require(entered.length() == 1 && text instanceof String, "Nonliteral AI cell");
        return (String) text;
    }

    private static JSONArray optionalArray(JSONObject value, String key) throws JSONException {
        return value.has(key) ? value.getJSONArray(key) : EMPTY;
    }

    private static int offset(JSONObject value, String key) throws IOException, JSONException {
        return value.has(key) ? integer(value, key) : 0;
    }

    private static int integer(JSONObject value, String key) throws IOException, JSONException {
        Object number = value.get(key);
        require(number instanceof Integer || number instanceof Long, "Invalid AI sheet coordinate");
        long integer = ((Number) number).longValue();
        require(integer >= 0 && integer <= Integer.MAX_VALUE, "Invalid AI sheet coordinate");
        return (int) integer;
    }

    private static String column(int width) {
        StringBuilder name = new StringBuilder();
        while (width > 0) {
            width--;
            name.append((char) ('A' + width % 26));
            width /= 26;
        }
        return name.reverse().toString();
    }
}

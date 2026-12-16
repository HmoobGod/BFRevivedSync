package com.hmoobgod.bfrevivedsync;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static com.hmoobgod.bfrevivedsync.AiStageJson.*;

/** Exact-grid planner for an already verified, offline eight-table inventory export. */
final class AiStagePlan {
    static final int MAX_BYTES = 450_000;
    static final int MAX_ROWS = 1_200;
    static final int MAX_CELLS = 20_000;
    static final int BATCH_CHUNKS = 4;
    static final int BATCH_CELLS = 45_000;
    static final int BATCH_RAW_BYTES = 1_800_000;
    static final int VERIFY_CHUNKS = 8;
    static final int VERIFY_CELLS = 90_000;
    private static final long BOOK_CELLS = AiWorkbookCapacity.LIMIT;
    private static final String SCHEMA = "bf-ai-stage-v1";
    private static final String INCREMENTAL_SCHEMA = "bf-ai-stage-v2";
    private static final Pattern COPY_ID = Pattern.compile("[1-9][0-9]{0,31}");
    static final List<String> NAMES = Collections.unmodifiableList(Arrays.asList(
        "Current roster", "Equipment", "Metadata", "Sphere availability", "Sphere catalog",
        "Squads", "Unit builds", "Unit details"));

    static final class Grid implements Comparable<Grid> {
        final int id, rows, cols;
        final String owner;

        Grid(int id, int rows, int cols, String owner) {
            this.id = id;
            this.rows = rows;
            this.cols = cols;
            this.owner = owner;
        }

        @Override public int compareTo(Grid other) { return Integer.compare(id, other.id); }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Grid)) return false;
            Grid grid = (Grid) other;
            return id == grid.id && rows == grid.rows && cols == grid.cols && owner.equals(grid.owner);
        }

        @Override public int hashCode() { return Objects.hash(id, rows, cols, owner); }
    }

    static final class Chunk {
        final int sheet, start;
        final List<List<String>> rows;
        private final byte[] bytes;

        private Chunk(int sheet, int start, List<List<String>> rows, byte[] bytes) {
            this.sheet = sheet;
            this.start = start;
            this.rows = rows;
            this.bytes = bytes;
        }

        int width() { return rows.get(0).size(); }
        byte[] rawBytes() { return Objects.requireNonNull(bytes, "Read-only retained chunk").clone(); }
        int rawLength() { return Objects.requireNonNull(bytes, "Read-only retained chunk").length; }
        String rawDigest() { return digest(Objects.requireNonNull(bytes, "Read-only retained chunk")); }
    }

    final String generation, source, oldPointer, fingerprint;
    final long sourceRevision, revision;
    final List<Grid> grids;
    final List<Chunk> chunks;
    final List<Chunk> retained;
    final Chunk pointer;
    final boolean foreground;

    private AiStagePlan(String generation, String source, long sourceRevision, long revision, List<Grid> grids,
            String oldPointer, List<Chunk> chunks, List<Chunk> retained, Chunk pointer, boolean foreground) {
        this.generation = generation;
        this.source = source;
        this.revision = revision;
        this.grids = Collections.unmodifiableList(grids);
        this.oldPointer = oldPointer;
        this.chunks = Collections.unmodifiableList(chunks);
        this.retained = Collections.unmodifiableList(retained);
        this.pointer = pointer;
        this.foreground = foreground;
        this.sourceRevision = sourceRevision;
        List<List<Object>> allocation = new ArrayList<>();
        for (Grid grid : grids) allocation.add(Arrays.asList(grid.id, grid.rows, grid.cols, grid.owner));
        List<String> chunkHashes = new ArrayList<>();
        for (Chunk chunk : chunks) chunkHashes.add(digest(chunk.bytes));
        fingerprint = digest(encode(Arrays.asList(generation, source, revision, allocation, oldPointer,
            chunkHashes, digest(pointer.bytes))));
    }

    static AiStagePlan create(Map<String, List<List<String>>> tables, List<Grid> grids,
            Map<String, Integer> targets, int pointerId, String oldPointer,
            String generation, String source, long revision) throws IOException {
        return create(tables, grids, targets, pointerId, oldPointer, generation, source, revision, revision, false, false, true);
    }

    static AiStagePlan incremental(Map<String, List<List<String>>> tables, List<Grid> grids,
            Map<String, Integer> targets, int pointerId, String oldPointer,
            String generation, String source, long revision) throws IOException {
        return create(tables, grids, targets, pointerId, oldPointer, generation, source, revision, revision, true, false, true);
    }

    static AiStagePlan foreground(Map<String, List<List<String>>> tables, List<Grid> grids,
            Map<String, Integer> targets, int pointerId, String oldPointer, String generation,
            String source, long sourceRevision, long destinationRevision) throws IOException {
        return create(tables, grids, targets, pointerId, oldPointer, generation, source,
            sourceRevision, destinationRevision, true, true, true);
    }

    /** Reuses the foreground verifier's own immutable rows for a read-only plan. */
    static AiStagePlan foregroundReadback(Map<String, List<List<String>>> immutableTables, List<Grid> grids,
            int pointerId, String oldPointer, String generation, String source,
            long sourceRevision, long destinationRevision) throws IOException {
        return create(immutableTables, grids, Collections.emptyMap(), pointerId, oldPointer, generation,
            source, sourceRevision, destinationRevision, true, true, false);
    }

    private static AiStagePlan create(Map<String, List<List<String>>> tables, List<Grid> grids,
            Map<String, Integer> targets, int pointerId, String oldPointer, String generation,
            String source, long sourceRevision, long revision, boolean incremental, boolean foreground,
            boolean copyTables) throws IOException {
        Set<String> names = new HashSet<>(NAMES);
        require(tables.keySet().equals(names) && (incremental ? names.containsAll(targets.keySet())
            : targets.keySet().equals(names)), "eight table contract");
        require(generation != null && generation.matches("[A-Za-z0-9_-]{1,64}"), "generation ID");
        require(validHash(source) && sourceRevision > 0 && revision >= sourceRevision
            && revision < Long.MAX_VALUE - 9_999, "source proof");
        require(literal(oldPointer), "old pointer shape");

        List<Grid> allocation = sortedGrids(grids);
        Map<Integer, Grid> byId = new HashMap<>();
        long booked = 0;
        for (Grid grid : allocation) {
            booked += (long) grid.rows * grid.cols;
            require(booked <= BOOK_CELLS, "workbook allocated cell cap");
            byId.put(grid.id, grid);
        }
        Set<Integer> destinations = new HashSet<>(targets.values());
        destinations.add(pointerId);
        require(destinations.size() == targets.size() + 1 && !destinations.contains(null)
            && new Grid(pointerId, 1, 1, "pointer").equals(byId.get(pointerId)), "pointer grid ownership");
        Map<String, ActiveTable> prior = verifyActive(oldPointer, generation, byId, destinations, incremental);

        List<Chunk> chunks = new ArrayList<>();
        List<Chunk> retained = new ArrayList<>();
        List<Map<String, Object>> manifest = new ArrayList<>();
        Map<String, List<List<String>>> clean = new HashMap<>();
        long cells = 0;
        long[] exportBytes = {1L + NAMES.size()};
        for (String name : NAMES) {
            List<List<String>> rows = tables.get(name);
            require(rows != null && !rows.isEmpty() && rows.get(0) != null, "table shape");
            int width = rows.get(0).size();
            require(width > 0 && width <= 128, "table width");
            cells += (long) rows.size() * width;
            require(cells <= AiExport.MAX_CELLS, "export cell cap");
            List<List<String>> immutable = copyTables ? copyLiterals(rows, width) : validateImmutableLiterals(rows, width);
            require(new HashSet<>(immutable.get(0)).size() == width && !immutable.get(0).contains(""),
                "header shape");
            clean.put(name, immutable);
            exportBytes[0] += encode(name).length + 2L + rows.size();
            ActiveTable previous = incremental ? prior.get(name) : null;
            List<Chunk> unchanged = new ArrayList<>();
            boolean matchingShape = previous != null && previous.grid.rows == rows.size() && previous.grid.cols == width;
            String tableHash = matchingShape ? split(previous.grid.id, immutable, unchanged, exportBytes, false) : null;
            Grid destination;
            if (matchingShape && previous.sha256.equals(tableHash)) {
                destination = previous.grid;
                retained.addAll(unchanged);
            } else {
                Integer sheet = targets.get(name);
                require(sheet != null, "changed table needs an inactive grid");
                destination = new Grid(sheet, rows.size(), width, "stage:" + generation);
                require(destination.equals(byId.get(sheet)), "inactive exact grid ownership");
                tableHash = split(sheet, immutable, chunks, matchingShape ? new long[]{0} : exportBytes, true);
            }
            Map<String, Object> entry = new TreeMap<>();
            entry.put("name", name);
            entry.put("sheetId", destination.id);
            entry.put("rows", rows.size());
            entry.put("cols", width);
            entry.put("sha256", tableHash);
            if (incremental) entry.put("owner", destination.owner);
            manifest.add(entry);
        }
        Map<String, String> proof = proof(clean, sourceRevision);
        Map<String, Object> pointerValue = new TreeMap<>();
        pointerValue.put("schema", incremental ? INCREMENTAL_SCHEMA : SCHEMA);
        pointerValue.put("generation", generation);
        pointerValue.put("source_sha256", source);
        pointerValue.put("source_revision", sourceRevision);
        pointerValue.put("proof_scope", foreground ? "FOREGROUND_CONFIRMED_LEDGER" : "OFFLINE_SYNTHETIC_ONLY");
        pointerValue.put("membership_sha256", proof.get("membership_sha256"));
        pointerValue.put("roster_sha256", proof.get("roster_sha256"));
        pointerValue.put("tables", manifest);
        String value = new String(encode(pointerValue), StandardCharsets.UTF_8);
        require(literal(value), "pointer cell limit");
        List<Chunk> pointer = new ArrayList<>();
        split(pointerId, Collections.singletonList(Collections.singletonList(value)), pointer, new long[]{0}, true);
        return new AiStagePlan(generation, source, sourceRevision, revision, allocation, oldPointer, chunks, retained, pointer.get(0), foreground);
    }

    static List<Grid> sortedGrids(List<Grid> original) throws IOException {
        require(original != null, "grid metadata");
        List<Grid> sorted = new ArrayList<>(original);
        Set<Integer> ids = new HashSet<>();
        for (Grid grid : sorted) {
            require(grid != null && grid.id >= 0 && grid.rows > 0 && grid.cols > 0
                && literal(grid.owner) && ids.add(grid.id), "grid metadata");
        }
        Collections.sort(sorted);
        return sorted;
    }

    static final class ActiveTable {
        final Grid grid;
        final String sha256;

        ActiveTable(Grid grid, String sha256) { this.grid = grid; this.sha256 = sha256; }
    }

    static Map<String, ActiveTable> active(String value, List<Grid> grids) throws IOException {
        require(literal(value), "old pointer shape");
        Map<Integer, Grid> byId = new HashMap<>();
        for (Grid grid : sortedGrids(grids)) byId.put(grid.id, grid);
        return verifyActive(value, "", byId, Collections.emptySet(), true);
    }

    static String tableDigest(List<List<String>> rows) {
        MessageDigest hash = sha256();
        hash.update((byte) '[');
        boolean first = true;
        for (List<String> row : rows) {
            if (!first) hash.update((byte) ',');
            hash.update(encode(row));
            first = false;
        }
        hash.update((byte) ']');
        return R90Fast.hex(hash.digest());
    }

    private static Map<String, ActiveTable> verifyActive(String value, String generation, Map<Integer, Grid> byId,
            Set<Integer> destinations, boolean incremental) throws IOException {
        if (value.isEmpty()) return Collections.emptyMap();
        String schema = null, activeGeneration = null;
        List<Map<String, Object>> manifest = new ArrayList<>();
        try (JsonReader in = new JsonReader(new StringReader(value))) {
            in.beginObject();
            while (in.hasNext()) {
                switch (in.nextName()) {
                    case "schema": schema = readString(in); break;
                    case "generation": activeGeneration = readString(in); break;
                    case "tables":
                        manifest.clear();
                        in.beginArray();
                        while (in.hasNext()) {
                            require(manifest.size() < 8, "old pointer table manifest");
                            manifest.add(readTable(in));
                        }
                        in.endArray();
                        break;
                    default: in.skipValue();
                }
            }
            in.endObject();
            require(in.peek() == JsonToken.END_DOCUMENT, "old pointer malformed");
        } catch (IllegalStateException | StackOverflowError e) {
            throw new IOException("old pointer malformed", e);
        }
        boolean mixed = incremental && INCREMENTAL_SCHEMA.equals(schema);
        require((SCHEMA.equals(schema) || mixed) && activeGeneration != null && !generation.equals(activeGeneration),
            "active generation cannot be staged");
        require(manifest.size() == 8, "old pointer table manifest");
        Map<String, ActiveTable> tables = new HashMap<>();
        Set<Integer> ids = new HashSet<>();
        for (Map<String, Object> table : manifest) {
            Integer sheet = (Integer) table.get("sheetId");
            Integer rows = (Integer) table.get("rows");
            Integer cols = (Integer) table.get("cols");
            String name = (String) table.get("name"), sha = (String) table.get("sha256");
            String owner = mixed ? (String) table.get("owner") : "stage:" + activeGeneration;
            require(sheet != null && rows != null && cols != null && validHash(sha),
                "old pointer table manifest");
            require(owner != null && (!mixed || (owner.matches("stage:[A-Za-z0-9_-]{1,64}")
                && !owner.equals("stage:" + generation))), "old pointer table owner");
            require(ids.add(sheet), "old pointer table identity");
            require(!destinations.contains(sheet), "active grid overlap");
            Grid grid = new Grid(sheet, rows, cols, owner);
            require(grid.equals(byId.get(sheet)), "active grid ownership");
            require(tables.put(name, new ActiveTable(grid, sha)) == null, "old pointer table identity");
        }
        require(tables.keySet().equals(new HashSet<>(NAMES)), "old pointer table identity");
        return tables;
    }

    private static Map<String, Object> readTable(JsonReader in) throws IOException {
        Map<String, Object> table = new HashMap<>();
        in.beginObject();
        while (in.hasNext()) {
            String key = in.nextName();
            switch (key) {
                case "name":
                case "sha256":
                    table.put(key, readString(in));
                    break;
                case "owner":
                    if (in.peek() == JsonToken.STRING) table.put(key, readString(in));
                    else in.skipValue();
                    break;
                case "sheetId":
                case "rows":
                case "cols":
                    long value = readInteger(in);
                    require(value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE, "old pointer table integer");
                    table.put(key, (int) value);
                    break;
                default: in.skipValue();
            }
        }
        in.endObject();
        return table;
    }

    static String readString(JsonReader in) throws IOException {
        require(in.peek() == JsonToken.STRING, "expected JSON string");
        return in.nextString();
    }

    static long readInteger(JsonReader in) throws IOException {
        require(in.peek() == JsonToken.NUMBER, "expected JSON integer");
        try {
            return Long.parseLong(in.nextString());
        } catch (NumberFormatException e) {
            throw new IOException("expected JSON integer", e);
        }
    }

    private static List<List<String>> copyLiterals(List<? extends List<?>> rows, int width) throws IOException {
        List<List<String>> copy = new ArrayList<>(rows.size());
        for (List<?> row : rows) {
            require(row != null && row.size() == width, "literal table shape");
            List<String> values = new ArrayList<>(width);
            for (Object value : row) {
                require(literal(value), "literal table shape");
                values.add((String) value);
            }
            copy.add(Collections.unmodifiableList(values));
        }
        return Collections.unmodifiableList(copy);
    }

    private static List<List<String>> validateImmutableLiterals(List<List<String>> rows, int width) throws IOException {
        for (List<String> row : rows) {
            require(row != null && row.size() == width, "literal table shape");
            for (Object value : row) require(literal(value), "literal table shape");
        }
        return rows;
    }

    private static Map<String, String> proof(Map<String, List<List<String>>> tables, long revision)
            throws IOException {
        List<List<String>> metadata = tables.get("Metadata");
        require(metadata.get(0).equals(Arrays.asList("key", "value")), "metadata keys");
        Map<String, String> result = new HashMap<>();
        for (int i = 1; i < metadata.size(); i++) {
            List<String> row = metadata.get(i);
            require(result.put(row.get(0), row.get(1)) == null, "metadata keys");
        }
        String version = Long.toString(revision);
        require("OFFLINE_FINAL_COMPARISON_MATCH".equals(result.get("comparison_status"))
            && version.equals(result.get("ledger_revision")) && version.equals(result.get("final_revision")),
            "final offline proof required");
        require(validHash(result.get("membership_sha256")) && validHash(result.get("roster_sha256")),
            "membership proof");
        Set<String> ids = copyIds(tables.get("Current roster"));
        require(ids.equals(copyIds(tables.get("Unit builds")))
            && Integer.toString(ids.size()).equals(result.get("membership_count")), "membership count mismatch");
        return result;
    }

    private static Set<String> copyIds(List<List<String>> rows) throws IOException {
        require("copy_id".equals(rows.get(0).get(0)), "copy ID header");
        require(rows.size() > 1 && rows.size() <= 5_001, "copy membership shape");
        Set<String> ids = new HashSet<>();
        for (int i = 1; i < rows.size(); i++) {
            String id = rows.get(i).get(0);
            require(COPY_ID.matcher(id).matches() && ids.add(id), "copy membership shape");
        }
        return ids;
    }

    private static final byte[] RAW_SUFFIX =
        "]}],\"includeValuesInResponse\":false,\"valueInputOption\":\"RAW\"}".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] RAW_ARRAY_PREFIX = "{\"data\":[".getBytes(StandardCharsets.US_ASCII);

    // Exact preflight without building a second full request payload. Only
    // canonical immutable Chunk instances can supply the individual entries.
    static int rawBatchLength(List<Chunk> chunks) throws IOException {
        require(chunks != null && !chunks.isEmpty() && chunks.size() <= BATCH_CHUNKS, "AI RAW batch size");
        long length = RAW_ARRAY_PREFIX.length + RAW_SUFFIX.length - 2L;
        for (int i = 0; i < chunks.size(); i++) {
            byte[] bytes = chunks.get(i).bytes;
            require(bytes != null, "Read-only retained chunk");
            int entryLength = bytes.length - RAW_ARRAY_PREFIX.length - RAW_SUFFIX.length + 2;
            require(entryLength > 0, "AI RAW batch entry");
            length += entryLength + (i == 0 ? 0 : 1);
        }
        require(length <= BATCH_RAW_BYTES, "AI RAW batch payload");
        return (int)length;
    }

    static byte[] rawBatch(List<Chunk> chunks) throws IOException {
        byte[] out = new byte[rawBatchLength(chunks)];
        System.arraycopy(RAW_ARRAY_PREFIX, 0, out, 0, RAW_ARRAY_PREFIX.length);
        int pos = RAW_ARRAY_PREFIX.length;
        for (int i = 0; i < chunks.size(); i++) {
            byte[] bytes = chunks.get(i).bytes;
            if (i > 0) out[pos++] = ',';
            int entryLength = bytes.length - RAW_ARRAY_PREFIX.length - RAW_SUFFIX.length + 2;
            System.arraycopy(bytes, RAW_ARRAY_PREFIX.length, out, pos, entryLength);
            pos += entryLength;
        }
        System.arraycopy(RAW_SUFFIX, 2, out, pos, RAW_SUFFIX.length - 2);
        require(pos + RAW_SUFFIX.length - 2 == out.length, "AI RAW batch length");
        return out;
    }

    static int batchEnd(List<Chunk> chunks, int start) {
        return groupEnd(chunks, start, BATCH_CHUNKS, BATCH_CELLS);
    }

    static int groupEnd(List<Chunk> chunks, int start, int maxChunks, int maxCells) {
        int end = start, cells = 0;
        while (end < chunks.size() && end - start < maxChunks) {
            Chunk chunk = chunks.get(end);
            int size = chunk.rows.size() * chunk.width();
            if (cells + size > maxCells) break;
            cells += size;
            end++;
        }
        return end;
    }

    private static byte[] rawPrefix(int sheet, int start, int end, int width) {
        return ("{\"data\":[{\"dataFilter\":{\"gridRange\":{\"endColumnIndex\":" + width + ",\"endRowIndex\":" + end
            + ",\"sheetId\":" + sheet + ",\"startColumnIndex\":0,\"startRowIndex\":" + start
            + "}},\"majorDimension\":\"ROWS\",\"values\":[").getBytes(StandardCharsets.US_ASCII);
    }

    /** One bounded RAW chunk at a physical offset; shared with compact publication. */
    /** Read-only range: no RAW payload is constructed or permitted. */
    static Chunk retainedReadChunk(int sheet, int start, int width, List<List<String>> rows) throws IOException {
        require(sheet >= 0 && start >= 0 && width > 0 && width <= 128 && rows != null
            && !rows.isEmpty() && rows.size() <= MAX_ROWS && (long) rows.size()*width <= MAX_CELLS
            && (long)start+rows.size() <= Integer.MAX_VALUE, "retained literal range");
        return new Chunk(sheet,start,validateImmutableLiterals(rows,width),null);
    }

    static Chunk compactChunk(int sheet, int start, int width, List<List<String>> rows) throws IOException {
        require(sheet >= 0 && start >= 0 && width > 0 && width <= 128 && rows != null
            && !rows.isEmpty() && rows.size() <= MAX_ROWS && (long) rows.size()*width <= MAX_CELLS
            && (long)start+rows.size() <= Integer.MAX_VALUE, "compact RAW range");
        List<List<String>> clean = copyLiterals(rows, width);
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        raw.write(rawPrefix(sheet,start,start+clean.size(),width));
        for (int i=0;i<clean.size();i++) {
            if (i>0) raw.write(',');
            byte[] row=encode(clean.get(i));
            require((long)raw.size()+row.length+RAW_SUFFIX.length<=MAX_BYTES,"compact RAW bytes");
            raw.write(row);
        }
        raw.write(RAW_SUFFIX);
        return new Chunk(sheet,start,clean,raw.toByteArray());
    }

    static int compactBodyBudget(int sheet,int start,int width) {
        return MAX_BYTES-rawPrefix(sheet,start,Integer.MAX_VALUE,width).length-RAW_SUFFIX.length;
    }

    private static int decimalDigits(int number) {
        int digits = 1;
        while (number >= 10) {
            number /= 10;
            digits++;
        }
        return digits;
    }

    private static String split(int sheet, List<List<String>> rows, List<Chunk> chunks, long[] exportBytes,
            boolean writable)
            throws IOException {
        MessageDigest hash = sha256();
        hash.update((byte) '[');
        int width = rows.get(0).size();
        int limit = Math.min(MAX_ROWS, MAX_CELLS / width);
        ByteArrayOutputStream encoded = writable ? new ByteArrayOutputStream() : null;
        int start = 0;
        while (start < rows.size()) {
            if (encoded != null) encoded.reset();
            // Only the decimal end row changes while this ASCII header is being sized.
            int fixedBytes = rawPrefix(sheet, start, 0, width).length - 1 + RAW_SUFFIX.length;
            int end = start;
            int length = 0;
            while (end < rows.size() && end - start < limit) {
                byte[] row = encode(rows.get(end));
                int separator = end == start ? 0 : 1;
                int size = fixedBytes + decimalDigits(end + 1) + length + row.length + separator;
                if (size > MAX_BYTES) break;
                exportBytes[0] += row.length;
                require(exportBytes[0] <= AiExport.MAX_BYTES, "export byte cap");
                if (encoded != null) {
                    if (separator != 0) encoded.write(',');
                    encoded.write(row);
                }
                length += row.length + separator;
                if (end != 0) hash.update((byte) ',');
                hash.update(row);
                end++;
            }
            require(end > start, "single row exceeds RAW budget");
            byte[] bytes = null;
            if (encoded != null) {
                byte[] prefix = rawPrefix(sheet, start, end, width);
                ByteArrayOutputStream raw = new ByteArrayOutputStream(prefix.length + length + RAW_SUFFIX.length);
                raw.write(prefix);
                encoded.writeTo(raw);
                raw.write(RAW_SUFFIX);
                bytes = raw.toByteArray();
            }
            chunks.add(new Chunk(sheet, start, rows.subList(start, end), bytes));
            start = end;
        }
        hash.update((byte) ']');
        return R90Fast.hex(hash.digest());
    }
}

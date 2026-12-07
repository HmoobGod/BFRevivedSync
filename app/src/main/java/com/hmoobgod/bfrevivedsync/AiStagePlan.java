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
    private static final long BOOK_CELLS = 10_000_000;
    private static final String SCHEMA = "bf-ai-stage-v1";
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
        byte[] rawBytes() { return bytes.clone(); }
    }

    final String generation, source, oldPointer, fingerprint;
    final long revision;
    final List<Grid> grids;
    final List<Chunk> chunks;
    final Chunk pointer;

    private AiStagePlan(String generation, String source, long revision, List<Grid> grids,
            String oldPointer, List<Chunk> chunks, Chunk pointer) {
        this.generation = generation;
        this.source = source;
        this.revision = revision;
        this.grids = Collections.unmodifiableList(grids);
        this.oldPointer = oldPointer;
        this.chunks = Collections.unmodifiableList(chunks);
        this.pointer = pointer;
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
        Set<String> names = new HashSet<>(NAMES);
        require(tables.keySet().equals(names) && targets.keySet().equals(names), "eight table contract");
        require(generation != null && generation.matches("[A-Za-z0-9_-]{1,64}"), "generation ID");
        require(validHash(source) && revision > 0 && revision < Long.MAX_VALUE - 9_999, "source proof");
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
        require(destinations.size() == 9 && !destinations.contains(null)
            && new Grid(pointerId, 1, 1, "pointer").equals(byId.get(pointerId)), "pointer grid ownership");
        verifyActive(oldPointer, generation, byId, destinations);

        List<Chunk> chunks = new ArrayList<>();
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
            int sheet = targets.get(name);
            require(new Grid(sheet, rows.size(), width, "stage:" + generation).equals(byId.get(sheet)),
                "inactive exact grid ownership");
            List<List<String>> immutable = copyLiterals(rows, width);
            require(new HashSet<>(immutable.get(0)).size() == width && !immutable.get(0).contains(""),
                "header shape");
            clean.put(name, immutable);
            exportBytes[0] += encode(name).length + 2L + rows.size();
            String tableHash = split(sheet, immutable, chunks, exportBytes);
            Map<String, Object> entry = new TreeMap<>();
            entry.put("name", name);
            entry.put("sheetId", sheet);
            entry.put("rows", rows.size());
            entry.put("cols", width);
            entry.put("sha256", tableHash);
            manifest.add(entry);
        }
        Map<String, String> proof = proof(clean, revision);
        Map<String, Object> pointerValue = new TreeMap<>();
        pointerValue.put("schema", SCHEMA);
        pointerValue.put("generation", generation);
        pointerValue.put("source_sha256", source);
        pointerValue.put("source_revision", revision);
        pointerValue.put("proof_scope", "OFFLINE_SYNTHETIC_ONLY");
        pointerValue.put("membership_sha256", proof.get("membership_sha256"));
        pointerValue.put("roster_sha256", proof.get("roster_sha256"));
        pointerValue.put("tables", manifest);
        String value = new String(encode(pointerValue), StandardCharsets.UTF_8);
        require(literal(value), "pointer cell limit");
        List<Chunk> pointer = new ArrayList<>();
        split(pointerId, Collections.singletonList(Collections.singletonList(value)), pointer, new long[]{0});
        return new AiStagePlan(generation, source, revision, allocation, oldPointer, chunks, pointer.get(0));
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

    private static void verifyActive(String value, String generation, Map<Integer, Grid> byId,
            Set<Integer> destinations) throws IOException {
        if (value.isEmpty()) return;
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
        require(SCHEMA.equals(schema) && activeGeneration != null && !generation.equals(activeGeneration),
            "active generation cannot be staged");
        require(manifest.size() == 8, "old pointer table manifest");
        Set<String> names = new HashSet<>();
        Set<Integer> ids = new HashSet<>();
        for (Map<String, Object> table : manifest) {
            Integer sheet = (Integer) table.get("sheetId");
            Integer rows = (Integer) table.get("rows");
            Integer cols = (Integer) table.get("cols");
            require(sheet != null && rows != null && cols != null && validHash((String) table.get("sha256")),
                "old pointer table manifest");
            require(names.add((String) table.get("name")) && ids.add(sheet), "old pointer table identity");
            require(!destinations.contains(sheet), "active grid overlap");
            require(new Grid(sheet, rows, cols, "stage:" + activeGeneration).equals(byId.get(sheet)),
                "active grid ownership");
        }
        require(names.equals(new HashSet<>(NAMES)), "old pointer table identity");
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
        List<List<String>> copy = new ArrayList<>();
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

    private static byte[] rawPrefix(int sheet, int start, int end, int width) {
        return ("{\"data\":[{\"dataFilter\":{\"gridRange\":{\"endColumnIndex\":" + width + ",\"endRowIndex\":" + end
            + ",\"sheetId\":" + sheet + ",\"startColumnIndex\":0,\"startRowIndex\":" + start
            + "}},\"majorDimension\":\"ROWS\",\"values\":[").getBytes(StandardCharsets.US_ASCII);
    }

    private static String split(int sheet, List<List<String>> rows, List<Chunk> chunks, long[] exportBytes)
            throws IOException {
        MessageDigest hash = sha256();
        hash.update((byte) '[');
        int width = rows.get(0).size();
        int limit = Math.min(MAX_ROWS, MAX_CELLS / width);
        int start = 0;
        while (start < rows.size()) {
            ByteArrayOutputStream encoded = new ByteArrayOutputStream();
            int end = start;
            while (end < rows.size() && end - start < limit) {
                byte[] row = encode(rows.get(end));
                int size = rawPrefix(sheet, start, end + 1, width).length + encoded.size() + row.length
                    + RAW_SUFFIX.length + (end == start ? 0 : 1);
                if (size > MAX_BYTES) break;
                exportBytes[0] += row.length;
                require(exportBytes[0] <= AiExport.MAX_BYTES, "export byte cap");
                if (end != start) encoded.write(',');
                if (end != 0) hash.update((byte) ',');
                encoded.write(row);
                hash.update(row);
                end++;
            }
            require(end > start, "single row exceeds RAW budget");
            byte[] prefix = rawPrefix(sheet, start, end, width);
            ByteArrayOutputStream raw = new ByteArrayOutputStream(prefix.length + encoded.size() + RAW_SUFFIX.length);
            raw.write(prefix);
            encoded.writeTo(raw);
            raw.write(RAW_SUFFIX);
            chunks.add(new Chunk(sheet, start, rows.subList(start, end), raw.toByteArray()));
            start = end;
        }
        hash.update((byte) ']');
        return R90Fast.hex(hash.digest());
    }
}

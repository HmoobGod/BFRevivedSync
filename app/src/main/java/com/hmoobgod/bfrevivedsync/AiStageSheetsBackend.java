package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import static com.hmoobgod.bfrevivedsync.AiStageJson.require;

/** Exact grid and literal-readback adapter for the staged publisher. */
final class AiStageSheetsBackend implements AiStagedPublisher.Backend {
    static final String OWNER_KEY = "bf_revived_ai_grid_owner";
    static final String METADATA_FIELDS = "spreadsheetId,sheets(properties(sheetId,title,sheetType,"
        + "gridProperties(rowCount,columnCount)),developerMetadata(metadataKey,metadataValue,location(sheetId)))";
    static final String READ_FIELDS = "spreadsheetId,sheets(properties(sheetId),data(startRow,startColumn,"
        + "rowData(values(userEnteredValue,note,dataValidation))))";
    private static final JSONArray EMPTY = new JSONArray();

    interface Sheets {
        long revision() throws IOException;
        JSONObject metadata() throws IOException;
        JSONObject read(String range) throws IOException;
        void write(byte[] payload) throws IOException;
    }

    private final String tracker;
    private final AiStagePlan plan;
    private final Sheets sheets;
    private long metadataRevision = -1;
    private List<AiStagePlan.Grid> grids;
    private Map<Integer, String> names;

    AiStageSheetsBackend(String tracker, AiStagePlan plan, Sheets sheets) {
        this.tracker = tracker;
        this.plan = plan;
        this.sheets = sheets;
    }

    @Override public AiStagedPublisher.Inspection inspect() throws IOException {
        long revision = sheets.revision();
        require(revision > 0, "AI Sheets revision unavailable");
        if (revision != metadataRevision) {
            loadMetadata();
            if (sheets.revision() != revision) {
                metadataRevision = -1;
                throw new IOException("AI Sheets changed during metadata read");
            }
            metadataRevision = revision;
        }
        return new AiStagedPublisher.Inspection(revision, plan.source, grids);
    }

    private void loadMetadata() throws IOException {
        try {
            JSONArray tabs = sheets(sheets.metadata());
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
                observed.add(new AiStagePlan.Grid(id, integer(shape, "rowCount"), integer(shape, "columnCount"),
                    owner(tab, id)));
            }
            grids = AiStagePlan.sortedGrids(observed);
            names = titles;
        } catch (JSONException e) {
            throw new IOException("Invalid AI Sheets metadata", e);
        }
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
        try {
            String sheet = names == null ? null : names.get(chunk.sheet);
            require(sheet != null, "AI range has no inspected tab");
            String range = "'" + sheet.replace("'", "''") + "'!A" + (chunk.start + 1) + ":"
                + column(chunk.width()) + (chunk.start + chunk.rows.size());
            JSONArray tabs = sheets(sheets.read(range));
            require(tabs.length() == 1, "Unexpected AI readback tabs");
            JSONObject tab = tabs.getJSONObject(0);
            require(integer(tab.getJSONObject("properties"), "sheetId") == chunk.sheet, "Wrong AI readback tab");
            JSONArray blocks = tab.getJSONArray("data");
            require(blocks.length() == 1, "Unexpected AI readback ranges");
            JSONObject block = blocks.getJSONObject(0);
            require(offset(block, "startRow") == chunk.start && offset(block, "startColumn") == 0,
                "Wrong AI readback offsets");
            JSONArray data = optionalArray(block, "rowData");
            require(data.length() <= chunk.rows.size(), "Extra AI readback rows");
            List<List<String>> rows = new ArrayList<>(chunk.rows.size());
            for (int i = 0; i < chunk.rows.size(); i++) {
                JSONArray values = i < data.length() ? optionalArray(data.getJSONObject(i), "values") : EMPTY;
                require(values.length() <= chunk.width(), "Extra AI readback cells");
                List<String> row = new ArrayList<>(chunk.width());
                for (int j = 0; j < chunk.width(); j++) {
                    row.add(j < values.length() ? literalCell(values.getJSONObject(j)) : "");
                }
                rows.add(row);
            }
            return rows;
        } catch (JSONException e) {
            throw new IOException("Invalid AI Sheets readback", e);
        }
    }

    @Override public void write(AiStagePlan.Chunk chunk) throws IOException {
        try {
            sheets.write(chunk.rawBytes());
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

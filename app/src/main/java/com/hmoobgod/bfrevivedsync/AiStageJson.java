package com.hmoobgod.bfrevivedsync;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Compact, sorted, UTF-8 JSON matching the Python staging protocol. */
final class AiStageJson {
    private static final String HEX = "0123456789abcdef";

    static byte[] encode(Object value) {
        StringBuilder json = new StringBuilder();
        append(json, value);
        return json.toString().getBytes(StandardCharsets.UTF_8);
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    static String digest(byte[] bytes) {
        return R90Fast.hex(sha256().digest(bytes));
    }

    static boolean validHash(String value) {
        return value != null && value.length() == 64 && value.matches("[0-9a-f]{64}");
    }

    static boolean literal(Object value) {
        if (!(value instanceof String)) return false;
        String cell = (String) value;
        if (cell.codePointCount(0, cell.length()) > 20_000) return false;
        for (int i = 0; i < cell.length(); i++) {
            char c = cell.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (++i == cell.length() || !Character.isLowSurrogate(cell.charAt(i))) return false;
            } else if (Character.isLowSurrogate(c)) {
                return false;
            }
        }
        return true;
    }

    static void require(boolean valid, String message) throws IOException {
        if (!valid) throw new IOException(message);
    }

    private static void append(StringBuilder json, Object value) {
        if (value instanceof String) {
            quote(json, (String) value);
        } else if (value instanceof Integer || value instanceof Long || value instanceof Boolean) {
            json.append(value);
        } else if (value instanceof List) {
            json.append('[');
            boolean first = true;
            for (Object item : (List<?>) value) {
                if (!first) json.append(',');
                append(json, item);
                first = false;
            }
            json.append(']');
        } else if (value instanceof Map) {
            Map<String, Object> sorted = new TreeMap<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                sorted.put((String) entry.getKey(), entry.getValue());
            }
            json.append('{');
            boolean first = true;
            for (Map.Entry<String, Object> entry : sorted.entrySet()) {
                if (!first) json.append(',');
                quote(json, entry.getKey());
                json.append(':');
                append(json, entry.getValue());
                first = false;
            }
            json.append('}');
        } else {
            throw new IllegalArgumentException("Unsupported canonical JSON value");
        }
    }

    private static void quote(StringBuilder json, String value) {
        json.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': json.append("\\\""); break;
                case '\\': json.append("\\\\"); break;
                case '\b': json.append("\\b"); break;
                case '\t': json.append("\\t"); break;
                case '\n': json.append("\\n"); break;
                case '\f': json.append("\\f"); break;
                case '\r': json.append("\\r"); break;
                default:
                    if (c < 32) json.append("\\u00").append(HEX.charAt(c >> 4)).append(HEX.charAt(c & 15));
                    else json.append(c);
            }
        }
        json.append('"');
    }
}

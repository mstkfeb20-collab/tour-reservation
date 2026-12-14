package com.example.application.outbound;

/** JSON payload builder for persisted email requests. */
public final class OutboundMailPayload {

    private OutboundMailPayload() {
    }

    public static String json(Object... fields) {
        if (fields.length % 2 != 0) {
            throw new IllegalArgumentException("メール要求の項目が正しくありません");
        }
        StringBuilder json = new StringBuilder("{");
        for (int i = 0; i < fields.length; i += 2) {
            if (i > 0) {
                json.append(',');
            }
            appendString(json, fields[i].toString());
            json.append(':');
            Object value = fields[i + 1];
            if (value instanceof Number) {
                json.append(value);
            } else {
                appendString(json, String.valueOf(value));
            }
        }
        return json.append('}').toString();
    }

    private static void appendString(StringBuilder json, String value) {
        json.append('"');
        value.codePoints().forEach(codePoint -> {
            switch (codePoint) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\b' -> json.append("\\b");
                case '\f' -> json.append("\\f");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                case '\t' -> json.append("\\t");
                default -> {
                    if (Character.isISOControl(codePoint)) {
                        json.append(String.format("\\u%04x", codePoint));
                    } else {
                        json.appendCodePoint(codePoint);
                    }
                }
            }
        });
        json.append('"');
    }
}

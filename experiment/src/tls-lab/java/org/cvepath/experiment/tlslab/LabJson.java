package org.cvepath.experiment.tlslab;

import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;

/**
 * Минимальный JSON-построитель для вывода результатов TLS-лаборатории.
 *
 * <p>Раннер выполняется в изолированном classpath без Jackson, поэтому JSON
 * собирается вручную. Значения контролируются лабораторным кодом (имена классов,
 * hostname, сообщения исключений), escaping реализован для строк со стеками и
 * сообщениями.</p>
 */
final class LabJson {

    private final List<String> entries = new ArrayList<>();

    LabJson put(String key, String value) {
        entries.add("\"" + escape(key) + "\":" + (value == null ? "null" : "\"" + escape(value) + "\""));
        return this;
    }

    LabJson put(String key, int value) {
        entries.add("\"" + escape(key) + "\":" + value);
        return this;
    }

    LabJson put(String key, boolean value) {
        entries.add("\"" + escape(key) + "\":" + value);
        return this;
    }

    LabJson putArray(String key, List<String> values) {
        StringBuilder sb = new StringBuilder();
        sb.append('"').append(escape(key)).append("\":");
        if (values == null) {
            sb.append("null");
        } else {
            sb.append('[');
            for (int i = 0; i < values.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append('"').append(escape(values.get(i))).append('"');
            }
            sb.append(']');
        }
        entries.add(sb.toString());
        return this;
    }

    String toJson() {
        return "{" + String.join(",", entries) + "}";
    }

    private static String escape(String value) {
        if (value == null) {
            return "null";
        }
        StringWriter out = new StringWriter(value.length() + 8);
        try {
            escapeInto(value, out);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toString();
    }

    private static void escapeInto(String value, Writer out) throws IOException {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.write("\\\"");
                case '\\' -> out.write("\\\\");
                case '\n' -> out.write("\\n");
                case '\r' -> out.write("\\r");
                case '\t' -> out.write("\\t");
                case '\b' -> out.write("\\b");
                case '\f' -> out.write("\\f");
                default -> {
                    if (c < 0x20) {
                        out.write(String.format("\\u%04x", (int) c));
                    } else {
                        out.write(c);
                    }
                }
            }
        }
    }

    static String trimToSize(String value, int maxChars) {
        if (value == null || value.length() <= maxChars) {
            return value;
        }
        return value.substring(0, maxChars) + "...(обрезано, всего " + value.length() + " символов)";
    }
}

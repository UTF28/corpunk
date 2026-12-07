package dev.utf28.corpunk.util;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * JSON as text rather than as an object tree, so the bytes are decided by us.
 *
 * <p>Both writers that matter - {@code shape.ShapeDumpWriter} and the datagen providers - produce files
 * that get committed, and a committed file is only useful if a rerun leaves it alone. Gson's pretty
 * printer is stable enough but escapes {@code <}, {@code >}, {@code &} and {@code =} as unicode
 * sequences by default, which turns a tooltip containing an arrow into a diff nobody made, and its map
 * iteration follows insertion order, which turns a {@code HashMap} into a shuffle. Controlling the
 * writer is cheaper than controlling both of those.
 */
public final class JsonText {

    public static final String NL = "\n";

    private JsonText() {
    }

    /** Two-space indent, matching the hand-written files already in the repository. */
    public static String indent(int depth) {
        return " ".repeat(depth * 2);
    }

    /** A {@code "key": value} line at the given depth, without a trailing comma. */
    public static String entry(int depth, String body) {
        return indent(depth) + body;
    }

    /** {@code { ... }} with each entry already indented one level deeper. */
    public static String object(int depth, Collection<String> entries) {
        if (entries.isEmpty()) return indent(depth) + "{}";
        StringBuilder sb = new StringBuilder(128);
        sb.append(indent(depth)).append('{').append(NL);
        sb.append(String.join("," + NL, entries)).append(NL);
        sb.append(indent(depth)).append('}');
        return sb.toString();
    }

    /**
     * The same block without its own indentation, so it can be the value of an entry:
     * {@code entry(1, "\"target\": " + objectInline(2, rows))}.
     */
    public static String objectInline(int depth, Collection<String> entries) {
        if (entries.isEmpty()) return "{}";
        StringBuilder sb = new StringBuilder(128);
        sb.append('{').append(NL);
        sb.append(String.join("," + NL, entries)).append(NL);
        sb.append(indent(depth)).append('}');
        return sb.toString();
    }

    /** One string per line inside an array; empty input prints {@code []}. */
    public static String linesArray(int depth, Collection<String> values) {
        if (values.isEmpty()) return indent(depth) + "[]";
        StringBuilder sb = new StringBuilder(128);
        sb.append(indent(depth)).append('[').append(NL);
        int last = values.size() - 1;
        int at = 0;
        for (String value : values) {
            sb.append(indent(depth + 1)).append(value);
            sb.append(at++ < last ? "," : "").append(NL);
        }
        sb.append(indent(depth)).append(']');
        return sb.toString();
    }

    /** {@code ["a", "b"]} on one line, sorted and de-duplicated because the file is committed. */
    public static String inlineArray(Collection<String> values) {
        return inlineRaw(new TreeSet<>(values));
    }

    /** Same, for values already quoted and ordered. */
    public static String inlineRaw(Collection<String> quoted) {
        return quoted.isEmpty() ? "[]" : "[" + String.join(", ", quoted) + "]";
    }

    /** Quoted strings, sorted, on one line. */
    public static String strings(Collection<String> values) {
        List<String> quoted = new ArrayList<>(values.size());
        for (String v : new TreeSet<>(values)) quoted.add(string(v));
        return inlineRaw(quoted);
    }

    /** A {@code [1, 6, 1]} vector, printed in the order given. */
    public static String ints(Collection<Integer> values) {
        List<String> out = new ArrayList<>(values.size());
        for (Integer v : values) out.add(Integer.toString(v));
        return inlineRaw(out);
    }

    /**
     * A {@code [-0.31, 1.28, 0.0]} vector. {@link Double#toString} is locale-free, round-trips, and keeps
     * the {@code .0} that tells a reader the field is a length rather than a count.
     */
    public static String numbers(Collection<Double> values) {
        List<String> out = new ArrayList<>(values.size());
        for (Double v : values) out.add(Double.toString(v));
        return inlineRaw(out);
    }

    /**
     * A JSON string literal. Control characters go to {@code \\uXXXX} and nothing above {@code 0x7E} is
     * escaped, so Chinese rows stay readable in a diff.
     */
    public static String string(String raw) {
        if (raw == null) return "null";
        StringBuilder sb = new StringBuilder(raw.length() + 8);
        sb.append('"');
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }
}

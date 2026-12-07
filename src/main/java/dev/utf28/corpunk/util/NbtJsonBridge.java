package dev.utf28.corpunk.util;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.ShortTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * NBT &lt;-&gt; JSON that keeps the tag type, so a round trip is byte-identical rather than
 * merely equal, and reports failures with a JSON pointer instead of a bare field name.
 *
 * <p>JSON numbers carry no width, so {@code 3} could be BYTE, SHORT, INT or LONG on the way back
 * in. A {@link Schema} answers that question. Unknown fields are typed by inspection, which is
 * good enough for hand-written datapack files and never good enough for stored state.
 *
 * <p>Keys are sorted on write: two runs over the same data must produce the same bytes, otherwise
 * {@code runData} diffs are never empty.
 *
 * <p>SNBT ({@code NbtUtils.stringToTag}) is the better format for debug output and worse for
 * tooling, so this bridge exists alongside it rather than replacing it.
 */
public final class NbtJsonBridge {

    private NbtJsonBridge() {
    }

    /** The NBT types this bridge can materialise. {@link #UNKNOWN} means "guess from the literal". */
    public enum Kind {
        UNKNOWN(-1),
        BYTE(Tag.TAG_BYTE),
        SHORT(Tag.TAG_SHORT),
        INT(Tag.TAG_INT),
        LONG(Tag.TAG_LONG),
        FLOAT(Tag.TAG_FLOAT),
        DOUBLE(Tag.TAG_DOUBLE),
        /** Stored as a 0/1 ByteTag, spoken as a JSON boolean. */
        BOOL(Tag.TAG_BYTE),
        STRING(Tag.TAG_STRING),
        BYTE_ARRAY(Tag.TAG_BYTE_ARRAY),
        INT_ARRAY(Tag.TAG_INT_ARRAY),
        LONG_ARRAY(Tag.TAG_LONG_ARRAY),
        LIST(Tag.TAG_LIST),
        COMPOUND(Tag.TAG_COMPOUND);

        private final int tagId;

        Kind(int tagId) {
            this.tagId = tagId;
        }

        public int tagId() {
            return tagId;
        }
    }

    /** Anything a reader could have fixed: missing field, wrong type, number out of range. */
    public static final class BridgeException extends RuntimeException {

        private final String pointer;

        public BridgeException(String pointer, String message) {
            super(pointer + ": " + message);
            this.pointer = pointer;
        }

        /** RFC 6901 style path into the document, e.g. {@code /Slots/0/P}. */
        public String pointer() {
            return pointer;
        }
    }

    /**
     * Field-name -&gt; {@link Kind} for one JSON object shape.
     *
     * <p>Two kinds of nesting, because a limb document has two kinds of unknown key:
     * {@link #schema(String, Schema)} types the children of a field whose keys are known
     * ({@code Org} holds {@code E/U/D/G}); {@link #values(String, Schema)} types the children of a
     * field whose keys are data ({@code Attr} holds arbitrary attribute ids). A list's element
     * typing is one level per schema ({@link #elements(Schema)}), which is enough while no shape
     * nests two different compound lists.
     */
    public static final class Schema {

        private static final Schema GENERIC = new Schema(Map.of(), Map.of(), Map.of(), Kind.UNKNOWN, null);

        private final Map<String, Kind> fields;
        private final Map<String, Schema> schemas;
        private final Map<String, Schema> dataFields;
        private final Kind unknown;
        private final Schema elements;

        Schema(Map<String, Kind> fields, Map<String, Schema> schemas, Map<String, Schema> dataFields,
               Kind unknown, Schema elements) {
            this.fields = fields;
            this.schemas = schemas;
            this.dataFields = dataFields;
            this.unknown = unknown;
            this.elements = elements;
        }

        /** Types nothing; every scalar is guessed from the JSON literal. */
        public static Schema generic() {
            return GENERIC;
        }

        public Schema unknownIs(Kind kind) {
            return new Schema(fields, schemas, dataFields, kind, elements);
        }

        public Schema field(String name, Kind kind) {
            return withFields(merged(fields, name, kind));
        }

        public Schema fields(Kind kind, String... names) {
            Schema s = this;
            for (String name : names) {
                s = s.field(name, kind);
            }
            return s;
        }

        /** Names the children of {@code name}, which must therefore be a compound or a list. */
        public Schema schema(String name, Schema child) {
            return new Schema(fields, merged(schemas, name, child), dataFields, unknown, elements);
        }

        /**
         * Declares that {@code name}'s keys are values rather than field names, so they are typed by
         * {@code valueSchema} instead of by this schema's own field list.
         */
        public Schema values(String name, Schema valueSchema) {
            return new Schema(fields, schemas, merged(dataFields, name, valueSchema), unknown, elements);
        }

        public Schema elements(Schema elementSchema) {
            return new Schema(fields, schemas, dataFields, unknown, elementSchema);
        }

        private Schema withFields(Map<String, Kind> nextFields) {
            return new Schema(nextFields, schemas, dataFields, unknown, elements);
        }

        private static <V> Map<String, V> merged(Map<String, V> source, String key, V value) {
            Map<String, V> next = new LinkedHashMap<>(source);
            next.put(key, value);
            return Map.copyOf(next);
        }

        /** {@code null} at the document root, where there is no field name to look up. */
        Kind kindOf(String field) {
            return field == null ? unknown : fields.getOrDefault(field, unknown);
        }

        /**
         * Typing for the children of a compound. An explicit {@link #schema} wins, then a
         * {@link #values} map, then the shape repeats itself - never a blanket fallback, because an
         * undeclared sibling of {@code Attr} is still a field of this document.
         */
        Schema childSchema(String field) {
            if (field == null) {
                return this;
            }
            Schema declared = schemas.get(field);
            if (declared != null) {
                return declared;
            }
            Schema data = dataFields.get(field);
            return data != null ? data : this;
        }

        Schema elementSchema() {
            return elements != null ? elements : GENERIC;
        }
    }

    public static JsonObject toJson(CompoundTag tag, Schema schema) {
        return (JsonObject) encode(tag, "", schema);
    }

    public static JsonObject toJson(CompoundTag tag) {
        return toJson(tag, Schema.generic());
    }

    public static String stringify(CompoundTag tag, Schema schema) {
        return toJson(tag, schema).toString();
    }

    public static CompoundTag fromJson(JsonElement element, Schema schema) {
        if (element == null || !element.isJsonObject()) {
            throw new BridgeException("", "expected a JSON object at the document root");
        }
        return (CompoundTag) decode(element, "", schema);
    }

    public static CompoundTag fromJson(JsonElement element) {
        return fromJson(element, Schema.generic());
    }

    public static CompoundTag parse(String json, Schema schema) {
        JsonElement element;
        try {
            element = JsonParser.parseString(json);
        } catch (RuntimeException e) {
            throw new BridgeException("", "not parseable as JSON (" + e.getMessage() + ")");
        }
        return fromJson(element, schema);
    }

    public static CompoundTag parse(String json) {
        return parse(json, Schema.generic());
    }

    private static JsonElement encode(Tag tag, String pointer, Schema schema) {
        switch (tag.getId()) {
            case Tag.TAG_END:
                return JsonNull.INSTANCE;
            case Tag.TAG_BYTE: {
                byte value = ((NumericTag) tag).getAsByte();
                Kind kind = schema.kindOf(lastSegment(pointer));
                return kind == Kind.BOOL ? new JsonPrimitive(value != 0) : new JsonPrimitive(value);
            }
            case Tag.TAG_SHORT:
                return new JsonPrimitive(((NumericTag) tag).getAsShort());
            case Tag.TAG_INT:
                return new JsonPrimitive(((NumericTag) tag).getAsInt());
            case Tag.TAG_LONG:
                return new JsonPrimitive(((NumericTag) tag).getAsLong());
            // Widening float to double is exact, so nothing is lost on the way back.
            case Tag.TAG_FLOAT:
                return new JsonPrimitive(((NumericTag) tag).getAsFloat());
            case Tag.TAG_DOUBLE:
                return new JsonPrimitive(((NumericTag) tag).getAsDouble());
            case Tag.TAG_STRING:
                return new JsonPrimitive(((StringTag) tag).getAsString());
            case Tag.TAG_BYTE_ARRAY: {
                JsonArray out = new JsonArray();
                for (byte b : ((ByteArrayTag) tag).getAsByteArray()) {
                    out.add(b);
                }
                return out;
            }
            case Tag.TAG_INT_ARRAY: {
                JsonArray out = new JsonArray();
                for (int i : ((IntArrayTag) tag).getAsIntArray()) {
                    out.add(i);
                }
                return out;
            }
            case Tag.TAG_LONG_ARRAY: {
                JsonArray out = new JsonArray();
                for (long l : ((LongArrayTag) tag).getAsLongArray()) {
                    out.add(l);
                }
                return out;
            }
            case Tag.TAG_LIST: {
                ListTag list = (ListTag) tag;
                Schema elementSchema = schema.elementSchema();
                JsonArray out = new JsonArray();
                for (int i = 0; i < list.size(); i++) {
                    out.add(encode(list.get(i), pointer + "/" + i, elementSchema));
                }
                return out;
            }
            case Tag.TAG_COMPOUND: {
                CompoundTag compound = (CompoundTag) tag;
                Map<String, Tag> sorted = new TreeMap<>();
                for (String key : compound.getAllKeys()) {
                    sorted.put(key, compound.get(key));
                }
                JsonObject out = new JsonObject();
                for (Map.Entry<String, Tag> entry : sorted.entrySet()) {
                    out.add(entry.getKey(), encode(entry.getValue(), pointer + "/" + entry.getKey(),
                            schema.childSchema(entry.getKey())));
                }
                return out;
            }
            default:
                throw new BridgeException(pointer, "unknown tag type " + tag.getId());
        }
    }

    private static Tag decode(JsonElement element, String pointer, Schema schema) {
        if (element == null || element.isJsonNull()) {
            throw new BridgeException(pointer, "null has no NBT representation");
        }
        Kind kind = schema.kindOf(lastSegment(pointer));
        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            CompoundTag out = new CompoundTag();
            List<String> keys = new ArrayList<>(obj.keySet());
            keys.sort(String::compareTo);
            for (String key : keys) {
                out.put(key, decode(obj.get(key), pointer + "/" + key, schema.childSchema(key)));
            }
            return out;
        }
        if (element.isJsonArray()) {
            JsonArray arr = element.getAsJsonArray();
            if (kind == Kind.INT_ARRAY || kind == Kind.BYTE_ARRAY || kind == Kind.LONG_ARRAY) {
                return decodeArray(arr, pointer, kind);
            }
            ListTag out = new ListTag();
            Schema elementSchema = schema.elementSchema();
            for (int i = 0; i < arr.size(); i++) {
                out.add(decode(arr.get(i), pointer + "/" + i, elementSchema));
            }
            return out;
        }
        JsonPrimitive prim = element.getAsJsonPrimitive();
        if (prim.isBoolean()) {
            return ByteTag.valueOf((byte) (prim.getAsBoolean() ? 1 : 0));
        }
        if (prim.isString()) {
            String text = prim.getAsString();
            if (kind == Kind.INT || kind == Kind.SHORT || kind == Kind.LONG) {
                // Quoted numbers are a courtesy to hand-editors; the schema still decides the type.
                return decodeNumber(new JsonPrimitive(parseQuoted(text, pointer, kind)), pointer, kind);
            }
            if (kind == Kind.DOUBLE || kind == Kind.FLOAT) {
                return decodeNumber(new JsonPrimitive(parseQuotedDouble(text, pointer, kind)), pointer, kind);
            }
            return StringTag.valueOf(text);
        }
        if (kind == Kind.UNKNOWN) {
            kind = guess(prim);
        }
        return decodeNumber(prim, pointer, kind);
    }

    private static Kind guess(JsonPrimitive prim) {
        String raw = prim.getAsString();
        if (raw.indexOf('.') >= 0 || raw.indexOf('e') >= 0 || raw.indexOf('E') >= 0) {
            return Kind.DOUBLE;
        }
        try {
            long value = Long.parseLong(raw);
            if (value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE) {
                return Kind.INT;
            }
            return Kind.LONG;
        } catch (NumberFormatException e) {
            return Kind.DOUBLE;
        }
    }

    private static long parseQuoted(String text, String pointer, Kind kind) {
        try {
            return Long.parseLong(text.trim());
        } catch (NumberFormatException e) {
            throw new BridgeException(pointer, "'" + text + "' is not an integer for a " + kind + " field");
        }
    }

    private static double parseQuotedDouble(String text, String pointer, Kind kind) {
        try {
            return Double.parseDouble(text.trim());
        } catch (NumberFormatException e) {
            throw new BridgeException(pointer, "'" + text + "' is not a number for a " + kind + " field");
        }
    }

    private static Tag decodeNumber(JsonPrimitive prim, String pointer, Kind kind) {
        try {
            return switch (kind) {
                // Gson narrows without complaining (getAsShort() of 70000 is 144), so the width has
                // to be checked here: a hand-edited file must fail loudly rather than store a slug.
                case BYTE -> ByteTag.valueOf((byte) bounded(prim, pointer, kind, Byte.MIN_VALUE, Byte.MAX_VALUE));
                case SHORT -> ShortTag.valueOf((short) bounded(prim, pointer, kind, Short.MIN_VALUE, Short.MAX_VALUE));
                case INT -> IntTag.valueOf((int) bounded(prim, pointer, kind, Integer.MIN_VALUE, Integer.MAX_VALUE));
                case BOOL -> ByteTag.valueOf((byte) (prim.getAsBoolean() ? 1 : 0));
                case LONG -> LongTag.valueOf(prim.getAsLong());
                case FLOAT -> FloatTag.valueOf(prim.getAsFloat());
                case DOUBLE -> DoubleTag.valueOf(prim.getAsDouble());
                case STRING -> StringTag.valueOf(prim.getAsString());
                default -> throw new BridgeException(pointer, kind + " cannot come from a JSON number");
            };
        } catch (NumberFormatException | UnsupportedOperationException e) {
            throw new BridgeException(pointer,
                    "'" + prim.getAsString() + "' does not fit a " + kind + " (" + e.getMessage() + ")");
        }
    }

    /** Whole-number check plus range, both of which Gson skips. */
    private static long bounded(JsonPrimitive prim, String pointer, Kind kind, long min, long max) {
        double value = prim.getAsDouble();
        if (!Double.isFinite(value)) {
            throw new BridgeException(pointer, "'" + prim.getAsString() + "' is not a finite " + kind);
        }
        if (value != Math.rint(value)) {
            throw new BridgeException(pointer, "'" + prim.getAsString() + "' is not a whole " + kind);
        }
        if (value < min || value > max) {
            throw new BridgeException(pointer, "'" + prim.getAsString() + "' is outside the " + kind
                    + " range " + min + ".." + max);
        }
        return (long) value;
    }

    private static Tag decodeArray(JsonArray arr, String pointer, Kind kind) {
        try {
            return switch (kind) {
                case BYTE_ARRAY -> {
                    byte[] out = new byte[arr.size()];
                    for (int i = 0; i < out.length; i++) {
                        out[i] = arr.get(i).getAsByte();
                    }
                    yield new ByteArrayTag(out);
                }
                case INT_ARRAY -> {
                    int[] out = new int[arr.size()];
                    for (int i = 0; i < out.length; i++) {
                        out[i] = arr.get(i).getAsInt();
                    }
                    yield new IntArrayTag(out);
                }
                case LONG_ARRAY -> {
                    long[] out = new long[arr.size()];
                    for (int i = 0; i < out.length; i++) {
                        out[i] = arr.get(i).getAsLong();
                    }
                    yield new LongArrayTag(out);
                }
                default -> throw new BridgeException(pointer, kind + " is not an array kind");
            };
        } catch (UnsupportedOperationException e) {
            throw new BridgeException(pointer, "array element is not a " + kind + " (" + e.getMessage() + ")");
        }
    }

    // ---- strict typed NBT readers, so callers get a pointer instead of a ClassCastException ----

    public static int reqInt(CompoundTag tag, String field, String pointer) {
        return numeric(tag, field, pointer).getAsInt();
    }

    public static short reqShort(CompoundTag tag, String field, String pointer) {
        return numeric(tag, field, pointer).getAsShort();
    }

    public static long reqLong(CompoundTag tag, String field, String pointer) {
        return numeric(tag, field, pointer).getAsLong();
    }

    public static float reqFloat(CompoundTag tag, String field, String pointer) {
        return numeric(tag, field, pointer).getAsFloat();
    }

    public static double reqDouble(CompoundTag tag, String field, String pointer) {
        return numeric(tag, field, pointer).getAsDouble();
    }

    private static NumericTag numeric(CompoundTag tag, String field, String pointer) {
        Tag raw = tag.get(field);
        if (raw == null) {
            throw new BridgeException(at(pointer, field), "missing required numeric field");
        }
        if (!(raw instanceof NumericTag numeric)) {
            throw new BridgeException(at(pointer, field), "expected a number, got " + typeName(raw.getId()));
        }
        return numeric;
    }

    public static String reqString(CompoundTag tag, String field, String pointer) {
        Tag raw = tag.get(field);
        if (raw == null) {
            throw new BridgeException(at(pointer, field), "missing required string field");
        }
        if (raw.getId() != Tag.TAG_STRING) {
            throw new BridgeException(at(pointer, field), "expected a string, got " + typeName(raw.getId()));
        }
        return raw.getAsString();
    }

    /** Absent means empty; that is the reading a caller always wants for a list of entries. */
    public static ListTag reqList(CompoundTag tag, String field, String pointer) {
        Tag raw = tag.get(field);
        if (raw == null) {
            return new ListTag();
        }
        if (raw.getId() != Tag.TAG_LIST) {
            throw new BridgeException(at(pointer, field), "expected a list, got " + typeName(raw.getId()));
        }
        return (ListTag) raw;
    }

    /**
     * 1.20.1 returns an empty array rather than null when the key is missing, so a caller cannot
     * tell "no cells" from "no field" without asking {@code contains} first. Hence the explicit
     * {@code required} flag: {@code VolumeGrid} treats the bitset as authoritative and needs the
     * difference reported, not papered over.
     */
    public static int[] reqIntArray(CompoundTag tag, String field, String pointer, int expectedWords,
                                    boolean required) {
        Tag raw = tag.get(field);
        if (raw == null) {
            if (required) {
                throw new BridgeException(at(pointer, field), "missing required int array");
            }
            return new int[0];
        }
        if (raw.getId() != Tag.TAG_INT_ARRAY) {
            throw new BridgeException(at(pointer, field), "expected an int array, got " + typeName(raw.getId()));
        }
        int[] values = ((IntArrayTag) raw).getAsIntArray();
        if (expectedWords >= 0 && values.length != expectedWords) {
            throw new BridgeException(at(pointer, field),
                    "int array holds " + values.length + " words, expected " + expectedWords);
        }
        return values;
    }

    public static CompoundTag reqCompound(CompoundTag tag, String field, String pointer) {
        Tag raw = tag.get(field);
        if (raw == null) {
            return new CompoundTag();
        }
        if (raw.getId() != Tag.TAG_COMPOUND) {
            throw new BridgeException(at(pointer, field), "expected a compound, got " + typeName(raw.getId()));
        }
        return (CompoundTag) raw;
    }

    public static String at(String pointer, String field) {
        return pointer + "/" + field;
    }

    private static String lastSegment(String pointer) {
        int slash = pointer.lastIndexOf('/');
        return slash < 0 || slash == pointer.length() - 1 ? null : pointer.substring(slash + 1);
    }

    static String typeName(int id) {
        return switch (id) {
            case Tag.TAG_END -> "END";
            case Tag.TAG_BYTE -> "BYTE";
            case Tag.TAG_SHORT -> "SHORT";
            case Tag.TAG_INT -> "INT";
            case Tag.TAG_LONG -> "LONG";
            case Tag.TAG_FLOAT -> "FLOAT";
            case Tag.TAG_DOUBLE -> "DOUBLE";
            case Tag.TAG_BYTE_ARRAY -> "BYTE_ARRAY";
            case Tag.TAG_STRING -> "STRING";
            case Tag.TAG_LIST -> "LIST";
            case Tag.TAG_COMPOUND -> "COMPOUND";
            case Tag.TAG_INT_ARRAY -> "INT_ARRAY";
            case Tag.TAG_LONG_ARRAY -> "LONG_ARRAY";
            default -> "type " + id;
        };
    }
}

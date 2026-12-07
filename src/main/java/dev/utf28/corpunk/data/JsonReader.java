package dev.utf28.corpunk.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Strict {@link JsonObject} field access that always knows where it is.
 *
 * <p>Two deliberate refusals. A JSON string where a number belongs is a <b>type</b> error, not something
 * to coerce: Gson happily reads {@code "8"} as 8, and a pack that "works" because of that breaks the
 * moment the field moves to a typed reader. And a fractional number where an integer belongs is
 * reported rather than truncated - {@code 70000} becoming {@code 144} is exactly the failure
 * {@code NbtJsonBridgeTest} pins on the NBT side, and here it is caught while the file can still be
 * dropped instead of after the damage is saved.
 */
public final class JsonReader {

    private final String family;

    /** @param family validation-code letter for this document kind: {@code A}, {@code S}, ... */
    public JsonReader(String family) {
        this.family = family;
    }

    public String code(String suffix) {
        return family + suffix;
    }

    public JsonDataException error(String suffix, String pointer, String message) {
        return new JsonDataException(code(suffix), pointer, message);
    }

    public void warn(List<ValidationIssue> into, String sourceId, String suffix, String pointer,
                     String message) {
        into.add(ValidationIssue.warn(code(suffix), sourceId, pointer, message));
    }

    public static String at(String pointer, String key) {
        return pointer + "/" + key;
    }

    public static String at(String pointer, int index) {
        return pointer + "/" + index;
    }

    public boolean has(JsonObject obj, String key) {
        return present(obj.get(key));
    }

    private static boolean present(JsonElement el) {
        return el != null && !el.isJsonNull();
    }

    public JsonObject object(JsonElement el, String pointer) {
        if (el == null || !el.isJsonObject()) throw error(JsonCodes.WRONG_TYPE, pointer,
                "expected an object, found " + typeName(el));
        return el.getAsJsonObject();
    }

    public JsonObject requireObject(JsonObject parent, String key, String pointer) {
        String here = at(pointer, key);
        if (!has(parent, key)) throw error(JsonCodes.MISSING, here, "required object is absent");
        return object(parent.get(key), here);
    }

    public String string(JsonObject parent, String key, String pointer, String fallback) {
        String here = at(pointer, key);
        JsonElement el = parent.get(key);
        if (!present(el)) return fallback;
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            throw error(JsonCodes.WRONG_TYPE, here, "expected a string, found " + typeName(el));
        }
        String value = el.getAsString();
        if (value.isBlank()) throw error(JsonCodes.OUT_OF_RANGE, here, "must not be blank");
        return value;
    }

    /**
     * As {@link #string}, except that an explicitly written {@code ""} counts as absent. Packs author
     * {@code "fallback": ""} to mean "this spec is the root of the ladder", and a meaningful empty value
     * must not cost a file its load; a field that genuinely cannot be empty uses {@link #requireString}.
     */
    public String optionalString(JsonObject parent, String key, String pointer, String fallback) {
        String here = at(pointer, key);
        JsonElement el = parent.get(key);
        if (!present(el)) return fallback;
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            throw error(JsonCodes.WRONG_TYPE, here, "expected a string, found " + typeName(el));
        }
        String value = el.getAsString();
        return value.isBlank() ? fallback : value;
    }

    public String requireString(JsonObject parent, String key, String pointer) {
        String here = at(pointer, key);
        if (!has(parent, key)) throw error(JsonCodes.MISSING, here, "required string is absent");
        return string(parent, key, pointer, null);
    }

    public boolean bool(JsonObject parent, String key, String pointer, boolean fallback) {
        String here = at(pointer, key);
        JsonElement el = parent.get(key);
        if (!present(el)) return fallback;
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isBoolean()) {
            throw error(JsonCodes.WRONG_TYPE, here, "expected a boolean, found " + typeName(el));
        }
        return el.getAsBoolean();
    }

    public int integer(JsonObject parent, String key, String pointer, int fallback) {
        String here = at(pointer, key);
        JsonElement el = parent.get(key);
        if (!present(el)) return fallback;
        return toInt(el, here);
    }

    public int requireInteger(JsonObject parent, String key, String pointer) {
        String here = at(pointer, key);
        if (!has(parent, key)) throw error(JsonCodes.MISSING, here, "required number is absent");
        return toInt(parent.get(key), here);
    }

    public int rangedInt(JsonObject parent, String key, String pointer, int min, int max, int fallback) {
        String here = at(pointer, key);
        int value = integer(parent, key, pointer, fallback);
        if (value < min || value > max) {
            throw error(JsonCodes.OUT_OF_RANGE, here, value + " is outside " + min + ".." + max);
        }
        return value;
    }

    public double real(JsonObject parent, String key, String pointer, double fallback) {
        String here = at(pointer, key);
        JsonElement el = parent.get(key);
        if (!present(el)) return fallback;
        return toDouble(el, here);
    }

    /** A fixed-length vector of numbers, e.g. {@code "dims": [5, 8, 4]}. */
    public List<Integer> intVector(JsonObject parent, String key, String pointer, int size) {
        String here = at(pointer, key);
        JsonArray array = requireArray(parent, key, pointer);
        if (array.size() != size) {
            throw error(JsonCodes.OUT_OF_RANGE, here, "needs exactly " + size + " numbers, found "
                    + array.size());
        }
        List<Integer> out = new ArrayList<>(size);
        for (int i = 0; i < array.size(); i++) out.add(toInt(array.get(i), at(here, i)));
        return out;
    }

    public List<Double> realVector(JsonObject parent, String key, String pointer, int size) {
        String here = at(pointer, key);
        JsonArray array = requireArray(parent, key, pointer);
        if (array.size() != size) {
            throw error(JsonCodes.OUT_OF_RANGE, here, "needs exactly " + size + " numbers, found "
                    + array.size());
        }
        List<Double> out = new ArrayList<>(size);
        for (int i = 0; i < array.size(); i++) out.add(toDouble(array.get(i), at(here, i)));
        return out;
    }

    public JsonArray requireArray(JsonObject parent, String key, String pointer) {
        String here = at(pointer, key);
        JsonElement el = parent.get(key);
        if (!present(el)) throw error(JsonCodes.MISSING, here, "required array is absent");
        if (!el.isJsonArray()) throw error(JsonCodes.WRONG_TYPE, here, "expected an array, found "
                + typeName(el));
        return el.getAsJsonArray();
    }

    public List<String> stringList(JsonObject parent, String key, String pointer, List<String> fallback) {
        if (!has(parent, key)) return fallback;
        JsonArray array = requireArray(parent, key, pointer);
        String here = at(pointer, key);
        List<String> out = new ArrayList<>(array.size());
        for (int i = 0; i < array.size(); i++) {
            JsonElement el = array.get(i);
            if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
                throw error(JsonCodes.WRONG_TYPE, at(here, i), "expected a string, found " + typeName(el));
            }
            out.add(el.getAsString());
        }
        return out;
    }

    public Set<String> stringSet(JsonObject parent, String key, String pointer) {
        return new LinkedHashSet<>(stringList(parent, key, pointer, List.of()));
    }

    /** Object whose values are all numbers: {@code "base_attributes": {"corpunk:mass": 3.1}}. */
    public Set<String> keys(JsonObject parent, String key, String pointer) {
        if (!has(parent, key)) return Set.of();
        return new TreeSet<>(object(parent.get(key), at(pointer, key)).keySet());
    }

    public Map<String, Double> numbers(JsonObject parent, String key, String pointer) {
        String here = at(pointer, key);
        if (!has(parent, key)) return Map.of();
        JsonObject obj = object(parent.get(key), here);
        java.util.LinkedHashMap<String, Double> out = new java.util.LinkedHashMap<>();
        for (String k : new TreeSet<>(obj.keySet())) out.put(k, toDouble(obj.get(k), at(here, k)));
        return out;
    }

    public <E extends Enum<E>> E enumValue(Class<E> type, JsonObject parent, String key, String pointer,
                                           E fallback) {
        String here = at(pointer, key);
        String raw = string(parent, key, pointer, null);
        if (raw == null) return fallback;
        for (E constant : type.getEnumConstants()) {
            if (constant.name().equalsIgnoreCase(raw.replace('-', '_'))) return constant;
        }
        throw error(JsonCodes.UNKNOWN_TOKEN, here, "'" + raw + "' is not one of " + names(type));
    }

    /**
     * Keys nobody asked for are almost always a typo, and a typo that loads silently is worse than one
     * that is refused: {@code "voxel_per_block"} would otherwise mean "use the default".
     */
    public void warnUnknownKeys(JsonObject obj, String pointer, Set<String> known,
                                List<ValidationIssue> warnings, String sourceId) {
        for (String key : new TreeSet<>(obj.keySet())) {
            if (known.contains(key)) continue;
            warn(warnings, sourceId, JsonCodes.UNKNOWN_TOKEN, at(pointer, key),
                    "unrecognised field, expected one of " + new TreeSet<>(known));
        }
    }

    private static <E extends Enum<E>> List<String> names(Class<E> type) {
        List<String> out = new ArrayList<>();
        for (E e : type.getEnumConstants()) out.add(e.name().toLowerCase());
        return out;
    }

    private int toInt(JsonElement el, String pointer) {
        double value = toDouble(el, pointer);
        if (value != Math.rint(value) || Double.isInfinite(value) || Double.isNaN(value)) {
            throw error(JsonCodes.WRONG_TYPE, pointer, "needs a whole number, found " + value);
        }
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw error(JsonCodes.OUT_OF_RANGE, pointer, value + " does not fit an int");
        }
        return (int) value;
    }

    private double toDouble(JsonElement el, String pointer) {
        if (el == null || !el.isJsonPrimitive()) {
            throw error(JsonCodes.WRONG_TYPE, pointer, "expected a number, found " + typeName(el));
        }
        JsonPrimitive p = el.getAsJsonPrimitive();
        if (!p.isNumber()) {
            throw error(JsonCodes.WRONG_TYPE, pointer, "expected a number, found " + typeName(el)
                    + " - quote it only if the format says so");
        }
        return p.getAsDouble();
    }

    private static String typeName(JsonElement el) {
        if (el == null) return "nothing";
        if (el.isJsonNull()) return "null";
        if (el.isJsonObject()) return "an object";
        if (el.isJsonArray()) return "an array";
        JsonPrimitive p = el.getAsJsonPrimitive();
        if (p.isNumber()) return "the number " + el;
        if (p.isBoolean()) return "the boolean " + el;
        return "the string " + el;
    }
}

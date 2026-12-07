package dev.utf28.corpunk.core.limb;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/** Immutable string-keyed attribute bag carried by a limb instance. */
public final class LimbAttributes {

    public static final LimbAttributes EMPTY = new LimbAttributes(Map.of());

    private final Map<String, Double> values;

    private LimbAttributes(Map<String, Double> values) {
        this.values = values;
    }

    public static LimbAttributes of(Map<String, Double> raw) {
        TreeMap<String, Double> sorted = new TreeMap<>();
        if (raw != null) {
            raw.forEach((k, v) -> {
                if (k != null && v != null && Double.isFinite(v)) sorted.put(k, v);
            });
        }
        return new LimbAttributes(Collections.unmodifiableMap(sorted));
    }

    public Map<String, Double> asMap() {
        return values;
    }

    public double get(String key, double fallback) {
        Double v = values.get(key);
        return v == null ? fallback : v;
    }

    public boolean has(String key) {
        return values.containsKey(key);
    }

    public int size() {
        return values.size();
    }

    public LimbAttributes with(String key, double value) {
        TreeMap<String, Double> next = new TreeMap<>(values);
        next.put(key, value);
        return new LimbAttributes(Collections.unmodifiableMap(next));
    }

    public LimbAttributes merged(LimbAttributes other) {
        if (other == null || other.values.isEmpty()) return this;
        TreeMap<String, Double> next = new TreeMap<>(values);
        next.putAll(other.values);
        return new LimbAttributes(Collections.unmodifiableMap(next));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof LimbAttributes other && values.equals(other.values);
    }

    @Override
    public int hashCode() {
        return values.hashCode();
    }

    @Override
    public String toString() {
        return values.toString();
    }
}

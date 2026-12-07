package dev.utf28.corpunk.core.limb;

/** A limb type id as written in datapack JSON, e.g. {@code corpunk:left_arm}. */
public record LimbId(String namespace, String path) implements Comparable<LimbId> {

    public static LimbId parse(String raw) {
        if (raw == null || raw.isBlank()) throw new IllegalArgumentException("empty limb id");
        String s = raw.trim();
        int colon = s.indexOf(':');
        if (colon < 0) return new LimbId("minecraft", s);
        return new LimbId(s.substring(0, colon), s.substring(colon + 1));
    }

    public String asString() {
        return namespace + ":" + path;
    }

    @Override
    public String toString() {
        return asString();
    }

    @Override
    public int compareTo(LimbId o) {
        int c = namespace.compareTo(o.namespace);
        return c != 0 ? c : path.compareTo(o.path);
    }
}

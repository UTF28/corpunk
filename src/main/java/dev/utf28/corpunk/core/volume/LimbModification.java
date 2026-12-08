package dev.utf28.corpunk.core.volume;

import java.util.Arrays;
import java.util.Locale;

/**
 * One thing that happened to a limb, recorded rather than baked into geometry.
 *
 * <p>A limb that was cut, burned or left to rot does not get its own stored shape: it keeps the preset
 * it came from plus the list of what was done to it, and the shape is derived on read. Storing the
 * derived shape would cost one copy of the geometry per wound, and the whole point of the generated
 * limb model is that a limb's volume stays the size of its deltas.
 *
 * <p>Cells are packed one per int as {@code x | y << 10 | z << 20}, which is the compact form the
 * storage layer wants and still covers any grid a server can configure. A coordinate outside that
 * window is refused rather than truncated: a silently shifted wound is worse than a rejected save.
 *
 * <p>Order is meaningful between modifications but not within one: a burn over a cut is not a cut over
 * a burn, while the cells of a single cut are a set. Cells are therefore sorted and de-duplicated here,
 * which is also what makes {@link #digest()} reproducible.
 */
public final class LimbModification {

    /** What was done. M1 ships the four a harvested limb plausibly carries; surgery extends the set. */
    public enum Kind {
        /** A blade opened the surface. */
        CUT,
        /** Heat damaged the tissue. */
        BURN,
        /** Part of the limb is gone. */
        MISSING,
        /** Decay from time, environment or poor storage. */
        ROT
    }

    public static final int CELL_BITS = 10;
    public static final int MAX_CELL = (1 << CELL_BITS) - 1;

    private final Kind kind;
    private final Precision precision;
    private final int[] cells;
    private final long seed;
    private final String digest;

    public LimbModification(Kind kind, Precision precision, int[] cells, long seed) {
        if (kind == null) throw new IllegalArgumentException("modification kind required");
        if (precision == null) throw new IllegalArgumentException("modification precision required");
        if (cells == null || cells.length == 0) {
            throw new IllegalArgumentException("modification " + kind + " names no cells");
        }
        int[] sorted = cells.clone();
        for (int packed : sorted) {
            if (packed < 0 || (packed >>> (3 * CELL_BITS)) != 0) {
                throw new IllegalArgumentException("packed cell " + packed + " is outside the "
                        + CELL_BITS + "-bit-per-axis window");
            }
        }
        Arrays.sort(sorted);
        int unique = 1;
        for (int i = 1; i < sorted.length; i++) {
            if (sorted[i] != sorted[unique - 1]) sorted[unique++] = sorted[i];
        }
        this.kind = kind;
        this.precision = precision;
        this.cells = Arrays.copyOf(sorted, unique);
        this.seed = seed;
        this.digest = computeDigest();
    }

    public static int pack(int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0 || x > MAX_CELL || y > MAX_CELL || z > MAX_CELL) {
            throw new IllegalArgumentException("cell " + x + "," + y + "," + z
                    + " does not fit the packed form");
        }
        return x | (y << CELL_BITS) | (z << (2 * CELL_BITS));
    }

    public static int cellX(int packed) {
        return packed & MAX_CELL;
    }

    public static int cellY(int packed) {
        return (packed >>> CELL_BITS) & MAX_CELL;
    }

    public static int cellZ(int packed) {
        return (packed >>> (2 * CELL_BITS)) & MAX_CELL;
    }

    public Kind kind() {
        return kind;
    }

    public Precision precision() {
        return precision;
    }

    /** Packed cells, ascending and de-duplicated. A copy: the value type must not be mutable from outside. */
    public int[] cells() {
        return cells.clone();
    }

    public int cellCount() {
        return cells.length;
    }

    public boolean touches(int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0 || x > MAX_CELL || y > MAX_CELL || z > MAX_CELL) return false;
        return Arrays.binarySearch(cells, pack(x, y, z)) >= 0;
    }

    /** Noise seed for whatever procedural detail this modification implies; never read as a position. */
    public long seed() {
        return seed;
    }

    /** Content hash over kind, precision, cells and seed. Stable across JVMs; excludes nothing. */
    public String digest() {
        return digest;
    }

    private String computeDigest() {
        StringBuilder sb = new StringBuilder(48 + cells.length * 6);
        sb.append(kind.name()).append('|').append(precision.name()).append('|');
        for (int c : cells) sb.append(c).append(';');
        sb.append('|').append(seed);
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < sb.length(); i++) {
            h ^= sb.charAt(i);
            h *= 0x100000001b3L;
        }
        return String.format(Locale.ROOT, "%016x", h);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof LimbModification other
                && kind == other.kind
                && precision == other.precision
                && seed == other.seed
                && Arrays.equals(cells, other.cells);
    }

    @Override
    public int hashCode() {
        int h = kind.hashCode() * 31 + precision.hashCode();
        h = h * 31 + Arrays.hashCode(cells);
        return h * 31 + Long.hashCode(seed);
    }

    @Override
    public String toString() {
        return "LimbModification[" + kind + "@" + precision + " n=" + cells.length + " " + digest + "]";
    }
}

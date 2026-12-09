package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.volume.Voxel;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * A limb described as a rule plus a seed instead of as layers: the {@code template} / {@code seed} /
 * {@code noise} spelling {@code data/ShapeJson} reads alongside {@code layers}, {@code cells} and
 * {@code boxes}.
 *
 * <p><b>Same seed, same cells - that is the whole contract.</b> The ordering and the knockout are derived
 * from an FNV-1a hash of the seed and the cell, never from a {@code Random}, a hash-code or an iteration
 * order, so a server and a client two builds apart derive the same limb from the same file. A shape whose
 * digest changed because a JVM changed its hash seed would look exactly like a corrupted save.
 *
 * <p><b>Knockout never breaks the limb in two.</b> Candidates are tried in seeded order and a cell is only
 * removed if what is left stays 6-connected, so the result is always a shape the reader would accept.
 * Refusing the whole knockout instead would make a noise level useless the moment it happened to hit a
 * joint, and dropping cells without the check would produce a file that cannot load.
 *
 * <p>Game-free: geometry is the half of the limb model that does not need a game to be tested.
 */
public final class ShapeTemplate {

    /** A filled box; the baseline every other template is a variation of. */
    public static final String BOX = "box";
    /** A box whose footprint narrows towards the top, which is what a limb looks like. */
    public static final String TAPERED = "tapered";

    private static final int[][] NEIGHBOURS = {
            {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private ShapeTemplate() {
    }

    public static Set<String> kinds() {
        return Set.of(BOX, TAPERED);
    }

    /**
     * @param knockout fraction of surface cells to remove, in {@code [0,1]}
     * @return the cells, normalised so the lowest corner is the origin
     */
    public static Set<Voxel> generate(String kind, int width, int height, int depth, long seed,
                                      double knockout) {
        if (!kinds().contains(kind)) {
            throw new IllegalArgumentException("unknown shape template '" + kind + "'; expected one of "
                    + kinds());
        }
        if (width < 1 || height < 1 || depth < 1) {
            throw new IllegalArgumentException("template " + kind + " needs a box of at least one cell, got "
                    + width + "x" + height + "x" + depth);
        }
        if (!(knockout >= 0.0 && knockout <= 1.0)) {
            throw new IllegalArgumentException("noise knockout must be within [0,1]: " + knockout);
        }
        Set<Voxel> cells = new TreeSet<>();
        for (int y = 0; y < height; y++) {
            int inset = kind.equals(TAPERED) ? taper(y, height) : 0;
            for (int z = inset; z < depth - inset; z++) {
                for (int x = inset; x < width - inset; x++) {
                    cells.add(new Voxel(x, y, z));
                }
            }
        }
        if (knockout <= 0.0) return cells;

        List<Voxel> surface = surface(cells);
        surface.sort((a, b) -> {
            int byHash = Long.compare(hash(seed, a), hash(seed, b));
            return byHash != 0 ? byHash : a.compareTo(b);
        });
        int target = (int) Math.round(surface.size() * knockout);
        int removed = 0;
        for (Voxel candidate : surface) {
            if (removed >= target) break;
            cells.remove(candidate);
            if (contiguous(cells)) {
                removed++;
            } else {
                cells.add(candidate);
            }
        }
        return cells;
    }

    /** How far the footprint shrinks in from each side at layer {@code y}; never past half the footprint. */
    private static int taper(int y, int height) {
        int stride = Math.max(1, height / 3);
        return y / stride;
    }

    private static List<Voxel> surface(Set<Voxel> cells) {
        List<Voxel> out = new ArrayList<>(cells.size());
        for (Voxel v : cells) {
            boolean exposed = false;
            for (int[] step : NEIGHBOURS) {
                if (!cells.contains(new Voxel(v.x() + step[0], v.y() + step[1], v.z() + step[2]))) {
                    exposed = true;
                    break;
                }
            }
            if (exposed) out.add(v);
        }
        return out;
    }

    /** Same 6-connected rule {@code LimbShape.isContiguous()} applies to an authored shape. */
    static boolean contiguous(Set<Voxel> cells) {
        if (cells.size() <= 1) return true;
        Set<Voxel> seen = new LinkedHashSet<>();
        Deque<Voxel> stack = new ArrayDeque<>();
        Voxel start = cells.iterator().next();
        stack.push(start);
        seen.add(start);
        while (!stack.isEmpty()) {
            Voxel v = stack.pop();
            for (int[] step : NEIGHBOURS) {
                Voxel next = new Voxel(v.x() + step[0], v.y() + step[1], v.z() + step[2]);
                if (cells.contains(next) && seen.add(next)) stack.push(next);
            }
        }
        return seen.size() == cells.size();
    }

    /** FNV-1a over the seed and the cell; stable across JVMs, which is the only property that matters. */
    static long hash(long seed, Voxel v) {
        long h = 0xcbf29ce484222325L;
        for (long part : new long[]{seed, v.x(), v.y(), v.z()}) {
            for (int i = 0; i < 8; i++) {
                h ^= (part >>> (8 * i)) & 0xFF;
                h *= 0x100000001b3L;
            }
        }
        return h;
    }
}

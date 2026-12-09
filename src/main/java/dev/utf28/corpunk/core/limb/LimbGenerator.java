package dev.utf28.corpunk.core.limb;

import dev.utf28.corpunk.core.volume.LimbModification;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Precision;
import dev.utf28.corpunk.core.volume.Voxel;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns what is known about a limb into the modifications an identification found.
 *
 * <p><b>Deterministic by construction.</b> The same limb at the same seed produces the same wound list, on
 * a client and on a server two builds apart. Nothing here reads a clock or a random source: a generator that
 * did would make two players looking at one bag disagree about what the limb looks like, which is the same
 * failure as a corrupted save.
 *
 * <p><b>Level 1 is geometry; level 2 is not.</b> The first pass works at {@link Precision#CUBE} and removes
 * cubes - decay eating the surface, a chunk missing from a limb that came off something dead. The second
 * pass works at {@link Precision#PIXEL} and describes detail <em>inside</em> cubes, which is why
 * {@code ShapeComposer} leaves the volume alone for it. If level 2 removed cubes it would shrink a limb the
 * first pass already measured, and the snapshot the second pass is supposed to read would stop matching the
 * limb.
 */
public final class LimbGenerator {

    /** How much of the surface decay takes at vitality 0; at vitality 1 it takes none. */
    private static final double DECAY_SHARE = 0.6;

    private LimbGenerator() {
    }

    /**
     * @param seed mixed into every choice, so two limbs from one corpse are not identical twins
     */
    public static List<LimbModification> level1(LimbInstance limb, LimbShape preset, long seed) {
        if (limb == null || preset == null) return List.of();
        List<Voxel> surface = surface(preset);
        List<LimbModification> out = new ArrayList<>();

        int decay = (int) Math.round(surface.size() * DECAY_SHARE * (1.0 - clamp(limb.vitality())));
        if (decay > 0) {
            out.add(new LimbModification(LimbModification.Kind.ROT, Precision.CUBE,
                    packed(pick(surface, decay, seed, 1)), seed));
        }
        if (limb.tags().contains("corpunk:undead") && surface.size() > 4) {
            // Something dead loses pieces before it is harvested; one chunk is the whole of that at cube
            // precision, and more would make every zombie limb the same stump.
            List<Voxel> chunk = pick(surface, Math.min(4, surface.size() / 4 + 1), seed, 2);
            out.add(new LimbModification(LimbModification.Kind.MISSING, Precision.CUBE, packed(chunk), seed));
        }
        return out;
    }

    /**
     * The high-precision pass, built on the first one.
     *
     * <p>It reads the cells level 1 left standing, so a limb that was identified and then cut again still
     * describes itself as the limb that was identified - which is what the filed snapshot is for.
     */
    public static List<LimbModification> level2(LimbInstance limb, LimbShape identified, long seed) {
        if (limb == null || identified == null) return List.of();
        List<Voxel> surface = surface(identified);
        if (surface.isEmpty()) return List.of();
        List<LimbModification> out = new ArrayList<>();
        out.add(new LimbModification(LimbModification.Kind.CUT, Precision.PIXEL,
                packed(pick(surface, Math.max(1, surface.size() / 8), seed, 3)), seed));
        out.add(new LimbModification(LimbModification.Kind.BURN, Precision.PIXEL,
                packed(pick(surface, Math.max(1, surface.size() / 10), seed, 4)), seed));
        return out;
    }

    /** Cells with at least one face open to the outside: what decay and blades actually reach. */
    private static List<Voxel> surface(LimbShape shape) {
        List<Voxel> out = new ArrayList<>();
        for (Voxel v : shape.cells()) {
            if (!shape.cells().contains(new Voxel(v.x() + 1, v.y(), v.z()))
                    || !shape.cells().contains(new Voxel(v.x() - 1, v.y(), v.z()))
                    || !shape.cells().contains(new Voxel(v.x(), v.y() + 1, v.z()))
                    || !shape.cells().contains(new Voxel(v.x(), v.y() - 1, v.z()))
                    || !shape.cells().contains(new Voxel(v.x(), v.y(), v.z() + 1))
                    || !shape.cells().contains(new Voxel(v.x(), v.y(), v.z() - 1))) {
                out.add(v);
            }
        }
        return out;
    }

    /**
     * The first {@code count} cells of a stable ordering, where the ordering is a hash of the seed, the
     * salt and the cell. Sorting by the hash rather than shuffling keeps the choice reproducible without a
     * random source.
     */
    private static List<Voxel> pick(List<Voxel> cells, int count, long seed, int salt) {
        List<Voxel> sorted = new ArrayList<>(cells);
        sorted.sort((a, b) -> {
            int byHash = Long.compare(hash(seed, salt, a), hash(seed, salt, b));
            return byHash != 0 ? byHash : a.compareTo(b);
        });
        return sorted.subList(0, Math.min(Math.max(0, count), sorted.size()));
    }

    private static int[] packed(List<Voxel> cells) {
        int[] out = new int[cells.size()];
        for (int i = 0; i < cells.size(); i++) {
            Voxel v = cells.get(i);
            out[i] = LimbModification.pack(Math.max(0, v.x()), Math.max(0, v.y()), Math.max(0, v.z()));
        }
        return out;
    }

    /** FNV-1a over the seed, a salt and the cell; stable across JVMs, which is the only property that matters. */
    private static long hash(long seed, int salt, Voxel v) {
        long h = 0xcbf29ce484222325L;
        for (long part : new long[]{seed, salt, v.x(), v.y(), v.z()}) {
            for (int i = 0; i < 8; i++) {
                h ^= (part >>> (8 * i)) & 0xFF;
                h *= 0x100000001b3L;
            }
        }
        return h;
    }

    private static double clamp(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }
}

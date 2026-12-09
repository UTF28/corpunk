package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.limb.LimbGeneration;
import dev.utf28.corpunk.core.volume.LimbShape;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The derived shapes currently in use, and the bound on how many of them stay in memory.
 *
 * <p><b>Derived shapes are not data, so they are not in {@link ShapeIndex}.</b> That table is what a
 * datapack owns and what a client bake writes to; a composed shape is a function of a preset and one
 * limb's damage, and putting it there would let a reload resurrect a shape the pack never described.
 * This index is therefore a cache and nothing else - it may be emptied at any moment and every caller
 * still gets the right answer, just more slowly.
 *
 * <p>LRU rather than a plain map because the population is unbounded in principle: every identified limb
 * with its own damage is its own shape, and a corpse farm can produce thousands. The bound is what keeps
 * a long session from accumulating every wound a player ever took.
 *
 * <p>Game-free: it is a cache over two value types.
 */
public final class GeneratedShapeIndex {

    /** How many derived shapes stay resident. Small on purpose: composing one is cheap next to a frame. */
    public static final int MAX_ENTRIES = 64;

    private static final Map<String, LimbShape> CACHE =
            Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, LimbShape> eldest) {
                    return size() > MAX_ENTRIES;
                }
            });

    private GeneratedShapeIndex() {
    }

    /**
     * The shape a limb occupies, memoised by derived id.
     *
     * @return the preset itself while the limb is unidentified, {@code null} when the preset is unknown or
     *         the modifications removed every cell
     */
    public static LimbShape compose(LimbShape preset, LimbGeneration generation) {
        if (preset == null) return null;
        if (generation == null || generation.isUnidentified() || generation.modifications().isEmpty()) {
            return preset;
        }
        String id = ShapeComposer.derivedId(preset.id(), generation);
        LimbShape cached = CACHE.get(id);
        if (cached != null) return cached;
        LimbShape composed = ShapeComposer.compose(preset, generation);
        if (composed != null) CACHE.put(id, composed);
        return composed;
    }

    public static LimbShape get(String derivedId) {
        return derivedId == null ? null : CACHE.get(derivedId);
    }

    public static int size() {
        return CACHE.size();
    }

    /** A reload changes the presets, so every derived shape built from the old ones is now wrong. */
    public static void clear() {
        CACHE.clear();
    }
}

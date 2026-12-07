package dev.utf28.corpunk.core.anatomy;

import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbId;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What one kind of creature is made of, straight out of {@code data/corpunk/anatomy/**}.
 *
 * @param entityTypes explicit entity ids this spec covers
 * @param tag         entity type tag the spec also covers, e.g. {@code #corpunk:undead_humanoid}
 * @param fallback    spec to inherit from when nothing more specific matches
 * @param cavity      inner volume dims {@code [w,h,d]} available for storing harvested limbs
 */
public record AnatomySpec(int schemaVersion,
                          String id,
                          int priority,
                          Set<String> entityTypes,
                          String tag,
                          String fallback,
                          List<Integer> cavity,
                          List<String> cavityConnectors,
                          List<LimbSpec> parts) {

    public static final int CURRENT_SCHEMA = 1;

    /** Locked to 1 voxel = 1/8 block by ADR-0002; mirrors {@code CP.DEFAULT_VOXELS_PER_BLOCK}. */
    public static final int VOXELS_PER_BLOCK = 8;

    public AnatomySpec {
        entityTypes = entityTypes == null ? Set.of() : Set.copyOf(entityTypes);
        cavityConnectors = cavityConnectors == null ? List.of() : List.copyOf(cavityConnectors);
        parts = parts == null ? List.of() : List.copyOf(parts);
        cavity = cavity == null || cavity.size() < 3 ? List.of(0, 0, 0) : List.copyOf(cavity);
    }

    public int cavityWidth() {
        return cavity.get(0);
    }

    public int cavityHeight() {
        return cavity.get(1);
    }

    public int cavityDepth() {
        return cavity.get(2);
    }

    /**
     * Reverse of {@link #bySocket}: where a limb of this type belongs on this body, or {@code null} when the
     * anatomy has no place for it. Grafting needs the answer before it can mount anything, and asking the
     * spec keeps the datapack the authority rather than a hardcoded table in the command layer.
     */
    public BodySocket socketFor(LimbId limb) {
        if (limb == null) return null;
        for (LimbSpec p : parts) {
            if (p.limb() != null && p.limb().equals(limb)) return p.socket();
        }
        return null;
    }

    public LimbSpec bySocket(BodySocket socket) {
        for (LimbSpec p : parts) {
            if (p.socket().equals(socket)) return p;
        }
        return null;
    }

    /** Lower numeric priority wins, so a pack can override vanilla by using {@code -10}. */
    public static int comparePriority(AnatomySpec a, AnatomySpec b) {
        return Integer.compare(a.priority(), b.priority());
    }

    /**
     * @param shapeRef   {@code limb_shape} id, or empty to use the derived geometry directly
     * @param derive     order matters: {@code collision}, {@code render_model}, {@code procedural}
     * @param modelVanilla dotted {@code PartPath}s into the entity model, e.g. {@code root.left_arm}
     * @param modelGeckolib GeckoLib bone name for the same limb, when the entity is animated
     * @param hitCenter  local-space centre, in blocks, relative to the entity's feet
     * @param hitRadius  local-space half-extents, in blocks
     */
    public record LimbSpec(LimbId limb,
                           BodySocket socket,
                           String shapeRef,
                           List<String> derive,
                           int voxelsPerBlock,
                           List<String> modelVanilla,
                           String modelGeckolib,
                           List<Double> hitCenter,
                           List<Double> hitRadius,
                           Map<String, Double> baseAttributes,
                           Set<String> tags,
                           RollSpec roll) {

        public LimbSpec {
            derive = derive == null ? List.of("collision") : List.copyOf(derive);
            modelVanilla = modelVanilla == null ? List.of() : List.copyOf(modelVanilla);
            hitCenter = hitCenter == null || hitCenter.size() < 3 ? List.of(0.0, 0.0, 0.0) : List.copyOf(hitCenter);
            hitRadius = hitRadius == null || hitRadius.size() < 3 ? List.of(0.2, 0.4, 0.2) : List.copyOf(hitRadius);
            baseAttributes = baseAttributes == null ? Map.of() : Map.copyOf(baseAttributes);
            tags = tags == null ? Set.of() : Set.copyOf(tags);
            roll = roll == null ? RollSpec.fixed() : roll;
        }

        public String effectiveShapeId() {
            return shapeRef == null || shapeRef.isBlank() ? limb.asString() : shapeRef;
        }
    }

    /**
     * Stat rolling. M1 parses and preserves this so resource packs can author it now, but only
     * {@code fixed} is honoured; {@code random} becomes live with the enchanting milestone.
     */
    public record RollSpec(String mode, String seedKey, Map<String, List<Double>> bounds) {
        public static RollSpec fixed() {
            return new RollSpec("fixed", null, Map.of());
        }

        public boolean isRandom() {
            return "random".equalsIgnoreCase(mode);
        }
    }
}

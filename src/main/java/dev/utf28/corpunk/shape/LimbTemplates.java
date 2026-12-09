package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.volume.LimbShape;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Which preset a limb starts from, before anything was done to it.
 *
 * <p>Two routes, because the shipped anatomy files take both: {@code zombie.json} names a shape for each
 * arm ({@code "shape": {"ref": "corpunk:arm_left"}}), while {@code generic_humanoid.json} says nothing
 * about shapes at all. A pack that omits the block must not silently lose its limbs, so the fallback
 * derives a shape id from the limb id by the one convention the shipped files already follow: the side
 * moves from the front to the back ({@code corpunk:left_arm} -&gt; {@code corpunk:arm_left}).
 *
 * <p>The derivation is deliberately a convention and not a lookup table: a pack that invents
 * {@code corpunk:left_tentacle} gets {@code corpunk:tentacle_left} without this mod knowing the limb
 * exists, and a pack that needs something else says so with a {@code shape.ref}.
 *
 * <p>Game-free: it maps strings, and the shape table itself arrives through the function it is handed.
 */
public final class LimbTemplates {

    private static final List<String> SIDES = List.of("left", "right");

    private static volatile Map<String, String> refs = Map.of();

    private LimbTemplates() {
    }

    /**
     * Replaces the anatomy-declared refs. Keyed by limb id, valued by shape id; an empty value is treated
     * as "not declared", so a pack that writes {@code "ref": ""} falls through to the convention instead
     * of resolving to nothing.
     */
    public static void replace(Map<String, String> next) {
        Map<String, String> copy = new TreeMap<>();
        if (next != null) {
            for (Map.Entry<String, String> entry : next.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null || entry.getValue().isBlank()) continue;
                copy.put(entry.getKey(), entry.getValue());
            }
        }
        refs = Map.copyOf(copy);
    }

    /** The refs currently in force; a copy, so a caller cannot mutate the table behind a reload. */
    public static Map<String, String> refs() {
        return refs;
    }

    public static void clear() {
        refs = Map.of();
    }

    /**
     * @return the shape id this limb starts from: the anatomy ref when one was declared, otherwise the
     *         instance's own {@code shapeId} when it carries one, otherwise the derived convention
     */
    public static String presetShapeId(String limbId, String instanceShapeId) {
        String declared = limbId == null ? null : refs.get(limbId);
        if (declared != null) return declared;
        if (instanceShapeId != null && !instanceShapeId.isBlank()) return instanceShapeId;
        return deriveShapeId(limbId);
    }

    /**
     * {@code corpunk:left_arm} -&gt; {@code corpunk:arm_left}. A limb whose id does not start with a side
     * keeps its own name, which is what makes {@code corpunk:head} resolve to {@code corpunk:head}.
     */
    public static String deriveShapeId(String limbId) {
        if (limbId == null) return null;
        LimbId id;
        try {
            id = LimbId.parse(limbId);
        } catch (IllegalArgumentException e) {
            return limbId;
        }
        for (String side : SIDES) {
            String prefix = side + "_";
            if (id.path().startsWith(prefix) && id.path().length() > prefix.length()) {
                return id.namespace() + ":" + id.path().substring(prefix.length()) + "_" + side;
            }
        }
        return limbId;
    }

    /** The preset lookup a caller can hand to a container as its instance-aware shape resolver. */
    public static Function<String, LimbShape> presetLookup(Function<String, LimbShape> shapes) {
        return shapeId -> shapeId == null || shapes == null ? null : shapes.apply(shapeId);
    }
}

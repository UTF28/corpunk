package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.volume.LimbShape;

import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * The in-process view of every {@code limb_shape} the server currently trusts.
 *
 * <p>Shapes are data, never code: the only writer is the datapack loader ({@code data/}, B1) and the
 * {@code /corpunk shape bake} product it reads, so a saved limb can always be reinterpreted by a
 * client that loaded the same pack. {@link #replace} swaps the whole map at once because a
 * half-applied reload would let a limb reference a shape that arrived in the other half.
 *
 * <p>Lookup is deliberately total: an unknown id returns {@code null} rather than throwing, which is
 * what {@code VolumeGrid.check} turns into {@code UNKNOWN_SHAPE} and what makes a missing pack a
 * visible player-facing problem instead of a crash.
 */
public final class ShapeIndex {

    private static volatile Map<String, LimbShape> shapes = Map.of();

    private ShapeIndex() {
    }

    public static void replace(Map<String, LimbShape> next) {
        shapes = next == null ? Map.of() : Map.copyOf(new TreeMap<>(next));
    }

    public static LimbShape get(String shapeId) {
        return shapeId == null ? null : shapes.get(shapeId);
    }

    public static boolean contains(String shapeId) {
        return shapeId != null && shapes.containsKey(shapeId);
    }

    public static int size() {
        return shapes.size();
    }

    public static Map<String, LimbShape> all() {
        return shapes;
    }

    /** For the codecs that take a resolver instead of a registry. */
    public static Function<String, LimbShape> lookup() {
        return ShapeIndex::get;
    }
}

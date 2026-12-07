package dev.utf28.corpunk.core.shape;

import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Voxel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Boxes in, a committed shape out: the single place where the baker's geometry becomes a
 * {@link LimbShape}, so the client model path and the collision fallback cannot drift apart.
 *
 * <p>Free of Minecraft types on purpose. The steps that need no renderer - rasterising posed cubes,
 * dropping stray voxels, choosing the anchor - are the steps worth testing offline, and the client
 * baker is left with nothing but reading numbers off a live model.
 */
public final class LimbBake {

    private LimbBake() {
    }

    /**
     * @param pivot the joint this limb hangs from, in the same frame as the boxes; the anchor becomes the
     *              cell nearest it, which is what a mating limb needs to stay at the shoulder
     */
    public static LimbShape bake(String id, Collection<BakeBox> boxes, double[] pivot, int voxelsPerBlock) {
        if (boxes == null || boxes.isEmpty()) {
            throw new IllegalArgumentException("bake of " + id + " was given no boxes");
        }
        Set<Voxel> cells = ShapeBakeMath.largestComponent(ShapeBakeMath.unionBoxes(boxes, voxelsPerBlock));
        if (cells.isEmpty()) {
            throw new IllegalArgumentException("bake of " + id + " covers no voxel at " + voxelsPerBlock
                    + " voxels per block, so the limb is thinner than one cell");
        }
        LimbShape shape = LimbShape.of(id, cells, nearestCell(cells, pivot, voxelsPerBlock), List.of(),
                voxelsPerBlock, Set.of());
        if (!shape.isContiguous()) {
            // Unreachable while largestComponent holds, but a non-contiguous committed file is worse than
            // a failed bake, and this method is the last point that still knows the cells were pruned.
            throw new IllegalStateException("bake of " + id + " came out in pieces");
        }
        return shape;
    }

    /** The axis-aligned fallback: an entity dimension is a limb when nothing better is known. */
    public static LimbShape bakeFromAABB(String id, double[] min, double[] max, int voxelsPerBlock) {
        double[] centre = {(min[0] + max[0]) / 2.0, (min[1] + max[1]) / 2.0, (min[2] + max[2]) / 2.0};
        return bake(id, List.of(BakeBox.of(min, max)), centre, voxelsPerBlock);
    }

    /**
     * The collision rung of the ladder: {@code FallbackFactory} already cut the entity's box into bands,
     * so a model-less mob still yields a limb whose volume matches the hit box the server uses.
     */
    public static LimbShape bakeFromHitBox(String id, List<Double> centre, List<Double> radius,
                                           int voxelsPerBlock) {
        double[] c = vector(centre, 0.0);
        double[] r = vector(radius, 0.2);
        return bake(id, List.of(BakeBox.ofCentreRadius(c, r)), c, voxelsPerBlock);
    }

    /** Same thing from a parsed body plan, using the plan's own pitch so the shape and its spec agree. */
    public static LimbShape bakeFromLimbSpec(AnatomySpec.LimbSpec spec, String id) {
        return bakeFromHitBox(id, spec.hitCenter(), spec.hitRadius(), spec.voxelsPerBlock());
    }

    /** How much of its own bounding box a shape fills; 1.0 means the bake is an ordinary cuboid. */
    public static double occupancy(LimbShape shape) {
        int box = shape.width() * shape.height() * shape.depth();
        return box <= 0 ? 0.0 : (double) shape.cellCount() / box;
    }

    /** Nearest cell to a point, ties going to the lowest {@link Voxel} so two bakers agree. */
    static Voxel nearestCell(Collection<Voxel> cells, double[] pivot, int voxelsPerBlock) {
        if (pivot == null) return new TreeSet<>(cells).first();
        double pitch = 1.0 / voxelsPerBlock;
        Voxel best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (Voxel v : new TreeSet<>(cells)) {
            double dx = (v.x() + 0.5) * pitch - pivot[0];
            double dy = (v.y() + 0.5) * pitch - pivot[1];
            double dz = (v.z() + 0.5) * pitch - pivot[2];
            double d = dx * dx + dy * dy + dz * dz;
            if (d < bestDistance) {
                bestDistance = d;
                best = v;
            }
        }
        return best == null ? new TreeSet<>(cells).first() : best;
    }

    private static double[] vector(List<Double> values, double fallback) {
        List<Double> src = values == null ? List.of() : new ArrayList<>(values);
        double[] out = {fallback, fallback, fallback};
        for (int i = 0; i < 3 && i < src.size(); i++) {
            Double v = src.get(i);
            out[i] = v == null || !Double.isFinite(v) ? fallback : v;
        }
        return out;
    }
}

package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.shape.ShapeBakeMath;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Voxel;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Turns observed geometry into a {@link LimbShape} the volume system can place.
 *
 * <p>{@code BoneBaker}, not {@code ShapeBaker}: {@code client/render/ShapeBaker} is the other half of
 * ADR-0004 and bakes a <em>declared</em> limb of a live entity through {@code core/shape/LimbBake}. This
 * class bakes a bare {@link BoneBox} list at a caller-chosen pitch. Both end in the same frame - cells
 * counted with {@code +Y} up, because that is the frame a committed {@code limb_shape} is written in and
 * the frame the volume system places in - and they get there differently: the client baker changes basis
 * on the pose matrix, this one reflects the boxes that already carry their pose. A {@link BoneBox} is
 * produced by {@code ModelProbe} applying the pose, so reflecting afterwards is the same map, and a
 * shoulder authored at model {@code y = 0.5} must not arrive as a wrist.
 *
 * <p>Two rules are worth stating because they are the only judgement calls in this file, and both
 * are geometric:
 * <ul>
 *   <li><b>Anchor = where the bone touches its neighbours.</b> A limb's attachment point is not a
 *       naming decision: the shoulder is where the arm's cubes share space with the torso's. When a
 *       bone touches nothing, the anchor falls back to the shape's centroid and the result says so —
 *       a silently-wrong anchor is worse than a declared placeholder.</li>
 *   <li><b>Only the largest 6-connected component survives.</b> Floating cubes (a collar, an eye
 *       highlight, a detached tip) would otherwise occupy grid cells nothing connects to.</li>
 * </ul>
 *
 * <p>No connectors are emitted. A connector says "this joins a bus of kind X", which is semantics,
 * and semantics is the part that must come from data or a human, not from a bounding box.
 */
public final class BoneBaker {

    private BoneBaker() {
    }

    /** What a bake actually produced, including how much was thrown away. */
    public record Baked(LimbShape shape, String anchorSource, int cellsBeforeFilter, int cellsAfterFilter) {

        public int cellsDropped() {
            return Math.max(0, cellsBeforeFilter - cellsAfterFilter);
        }

        public String describe(int voxelsPerBlock) {
            return String.format(Locale.ROOT,
                    "id=%s cells=%d size=%dx%dx%d anchor=[%d,%d,%d] anchor_source=%s dropped=%d digest=%s",
                    shape.id(), shape.cellCount(), shape.width(), shape.height(), shape.depth(),
                    shape.anchor().x(), shape.anchor().y(), shape.anchor().z(), anchorSource,
                    cellsDropped(), shape.digest());
        }
    }

    /** Bake one named bone of an observation, using the rest of that observation to find its socket. */
    public static Baked bakeFromBone(String id, Observation observation, String path, int voxelsPerBlock) {
        BoneSample sample = observation.bone(path);
        if (sample == null) throw new IllegalArgumentException("no bone " + path + " in " + observation.modelClass());
        List<BoneBox> own = sample.solidBoxes();
        List<BoneBox> neighbours = new ArrayList<>();
        for (BoneSample other : observation.bones()) {
            if (other.path().equals(path)) continue;
            neighbours.addAll(other.solidBoxes());
        }
        return bake(id, own, neighbours, voxelsPerBlock);
    }

    /** Bake an arbitrary set of boxes, e.g. a hand-written box list from an anatomy overlay. */
    public static Baked bakeFromBoxes(String id, List<BoneBox> boxes, int voxelsPerBlock) {
        return bake(id, boxes, List.of(), voxelsPerBlock);
    }

    /**
     * Last-resort bake for a model that exposes nothing: the entity's own collision box as a solid
     * block. Ugly, playable, and honest about where it came from.
     */
    public static Baked bakeFromCollision(String id, AABB collision, int voxelsPerBlock) {
        BoneBox box = new BoneBox("", -1,
                0.0F, 0.0F, 0.0F,
                (float) collision.getXsize(), (float) collision.getYsize(), (float) collision.getZsize());
        if (box.isEmpty()) throw new IllegalArgumentException("collision box has no volume: " + collision);
        return bake(id, List.of(box), List.of(), voxelsPerBlock);
    }

    private static Baked bake(String id, List<BoneBox> observed, List<BoneBox> observedNeighbours,
                             int voxelsPerBlock) {
        if (observed.isEmpty()) throw new IllegalArgumentException("no solid boxes to bake for " + id);
        List<BoneBox> own = toWorld(observed);
        List<BoneBox> neighbours = toWorld(observedNeighbours);
        List<double[][]> pairs = new ArrayList<>(own.size());
        for (BoneBox b : own) pairs.add(b.asBlockPair());
        Set<Voxel> raw = ShapeBakeMath.union(pairs, voxelsPerBlock);
        if (raw.isEmpty()) throw new IllegalArgumentException("boxes are smaller than one voxel at vpb=" + voxelsPerBlock);
        Set<Voxel> normalised = ShapeBakeMath.normalize(raw);
        Set<Voxel> kept = ShapeBakeMath.largestComponent(normalised);
        if (kept.isEmpty()) throw new IllegalArgumentException("nothing left after connectivity filter for " + id);

        double[] origin = normalisedOrigin(raw, voxelsPerBlock);
        double[] contact = contactPoint(own, neighbours);
        String anchorSource;
        double ax;
        double ay;
        double az;
        if (contact != null) {
            anchorSource = "contact";
            ax = contact[0] - origin[0];
            ay = contact[1] - origin[1];
            az = contact[2] - origin[2];
        } else {
            anchorSource = "centroid";
            BoneBox bounds = boundsOf(own);
            ax = bounds.midX() - origin[0];
            ay = bounds.midY() - origin[1];
            az = bounds.midZ() - origin[2];
        }
        Voxel anchor = nearestCell(kept, ax, ay, az, voxelsPerBlock);
        // The pitch has to travel with the cells: LimbShape.digest() and any later world placement
        // read voxelsPerBlock off the shape, so baking at 16 and labelling it 8 doubles the limb.
        LimbShape shape = LimbShape.of(id, kept, anchor, List.of(), voxelsPerBlock, Set.of());
        return new Baked(shape, anchorSource, normalised.size(), kept.size());
    }

    /**
     * The one place this class changes frame, so every number below - the union, the normalisation
     * origin, the joint, the centroid - is already in the frame a committed shape is written in. Both
     * the bone and its neighbours go through it: a joint measured across two frames is a joint in
     * neither.
     */
    private static List<BoneBox> toWorld(List<BoneBox> boxes) {
        List<BoneBox> out = new ArrayList<>(boxes.size());
        for (BoneBox b : boxes) out.add(b.flippedY());
        return out;
    }

    /**
     * Where the normalised origin sits in the un-shifted space, in blocks. {@link
     * ShapeBakeMath#normalize} subtracts the lowest cell index, so the shift is that index over the
     * pitch — and an anchor computed in root space has to be moved by the same amount or it lands
     * outside the shape.
     */
    private static double[] normalisedOrigin(Set<Voxel> raw, int voxelsPerBlock) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        for (Voxel v : raw) {
            minX = Math.min(minX, v.x());
            minY = Math.min(minY, v.y());
            minZ = Math.min(minZ, v.z());
        }
        double pitch = 1.0 / voxelsPerBlock;
        return new double[]{minX * pitch, minY * pitch, minZ * pitch};
    }

    /**
     * Centre of the biggest shared region between this bone and any neighbour, i.e. the joint face.
     * {@code null} when the bone touches nothing, which is a fact about the model rather than an
     * error: a floating accessory bone really has no socket.
     */
    private static double[] contactPoint(List<BoneBox> own, List<BoneBox> neighbours) {
        BoneBox best = null;
        for (BoneBox a : own) {
            for (BoneBox b : neighbours) {
                BoneBox shared = a.intersectionWith(b, Observation.CONTACT_EPS);
                if (shared == null) continue;
                if (best == null || shared.volume() > best.volume()) best = shared;
            }
        }
        return best == null ? null : new double[]{best.midX(), best.midY(), best.midZ()};
    }

    private static BoneBox boundsOf(List<BoneBox> boxes) {
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (BoneBox b : boxes) {
            minX = Math.min(minX, b.minX());
            minY = Math.min(minY, b.minY());
            minZ = Math.min(minZ, b.minZ());
            maxX = Math.max(maxX, b.maxX());
            maxY = Math.max(maxY, b.maxY());
            maxZ = Math.max(maxZ, b.maxZ());
        }
        return new BoneBox("", -1, minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** Cell whose centre is closest to a point expressed in already-normalised block coordinates. */
    private static Voxel nearestCell(Set<Voxel> cells, double bx, double by, double bz, int voxelsPerBlock) {
        double pitch = 1.0 / voxelsPerBlock;
        Voxel best = null;
        double bestDistance = Double.MAX_VALUE;
        List<Voxel> ordered = new ArrayList<>(cells);
        ordered.sort(Comparator.naturalOrder());
        for (Voxel v : ordered) {
            double dx = (v.x() + 0.5) * pitch - bx;
            double dy = (v.y() + 0.5) * pitch - by;
            double dz = (v.z() + 0.5) * pitch - bz;
            double d = dx * dx + dy * dy + dz * dz;
            if (d < bestDistance) {
                bestDistance = d;
                best = v;
            }
        }
        if (best == null) throw new IllegalStateException("no cells to anchor into");
        return best;
    }
}

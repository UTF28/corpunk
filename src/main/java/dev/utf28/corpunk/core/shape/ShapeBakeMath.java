package dev.utf28.corpunk.core.shape;

import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Voxel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Geometry that turns boxes into polycubes. Deliberately coordinate-type-free (plain doubles in an
 * ordered array) so the same maths runs on the server, in a test, and in the client baker without
 * pulling Minecraft types into {@code core}.
 */
public final class ShapeBakeMath {

    private ShapeBakeMath() {
    }

    /**
     * Rasterises an axis-aligned box into voxel centres. A cell is filled when its centre falls
     * inside the box, which keeps thin limbs from inflating by a full voxel on each side.
     *
     * @param min max {@code double[3]} pairs, in blocks, already relative to the limb's own origin
     */
    public static Set<Voxel> voxelizeBox(double[] min, double[] max, int voxelsPerBlock) {
        return voxelizeBox(BakeBox.of(min, max), voxelsPerBlock);
    }

    /**
     * Same centre-in-box rule applied through a pose: a candidate cell's centre is pulled back into the
     * box's own frame and tested there, so a slanted cube bakes as a staircase rather than as its
     * bounding box. An identity pose gives exactly the axis-aligned answer.
     */
    public static Set<Voxel> voxelizeBox(BakeBox box, int voxelsPerBlock) {
        Set<Voxel> out = new TreeSet<>();
        if (voxelsPerBlock < 1) throw new IllegalArgumentException("voxelsPerBlock must be >= 1");
        double pitch = 1.0 / voxelsPerBlock;
        double[] lo = new double[3];
        double[] hi = new double[3];
        corners(box, lo, hi);
        int x0 = (int) Math.floor(lo[0] / pitch);
        int y0 = (int) Math.floor(lo[1] / pitch);
        int z0 = (int) Math.floor(lo[2] / pitch);
        int x1 = (int) Math.ceil(hi[0] / pitch);
        int y1 = (int) Math.ceil(hi[1] / pitch);
        int z1 = (int) Math.ceil(hi[2] / pitch);
        for (int x = x0; x < x1; x++) {
            double cx = (x + 0.5) * pitch;
            for (int y = y0; y < y1; y++) {
                double cy = (y + 0.5) * pitch;
                for (int z = z0; z < z1; z++) {
                    double cz = (z + 0.5) * pitch;
                    double[] local = box.pose().applyInverse(cx, cy, cz);
                    if (outside(local, box)) continue;
                    out.add(new Voxel(x, y, z));
                }
            }
        }
        return out;
    }

    private static boolean outside(double[] local, BakeBox box) {
        return local[0] < box.min()[0] || local[0] > box.max()[0]
                || local[1] < box.min()[1] || local[1] > box.max()[1]
                || local[2] < box.min()[2] || local[2] > box.max()[2];
    }

    /** Transformed extent of a box, i.e. the cheapest range that can contain every filled cell. */
    private static void corners(BakeBox box, double[] lo, double[] hi) {
        for (int i = 0; i < 3; i++) {
            lo[i] = Double.POSITIVE_INFINITY;
            hi[i] = Double.NEGATIVE_INFINITY;
        }
        double[] a = box.min();
        double[] b = box.max();
        for (int corner = 0; corner < 8; corner++) {
            double[] point = box.pose().apply((corner & 1) == 0 ? a[0] : b[0],
                    (corner & 2) == 0 ? a[1] : b[1], (corner & 4) == 0 ? a[2] : b[2]);
            for (int i = 0; i < 3; i++) {
                lo[i] = Math.min(lo[i], point[i]);
                hi[i] = Math.max(hi[i], point[i]);
            }
        }
    }

    /** Union of several boxes, i.e. everything a rendered limb's cubes cover. */
    public static Set<Voxel> union(Collection<double[][]> boxes, int voxelsPerBlock) {
        Set<Voxel> out = new TreeSet<>();
        for (double[][] box : boxes) {
            out.addAll(voxelizeBox(box[0], box[1], voxelsPerBlock));
        }
        return out;
    }

    /** Union of posed boxes, which is what a model's cubes become once their part rotations are read. */
    public static Set<Voxel> unionBoxes(Collection<BakeBox> boxes, int voxelsPerBlock) {
        Set<Voxel> out = new TreeSet<>();
        for (BakeBox box : boxes) {
            out.addAll(voxelizeBox(box, voxelsPerBlock));
        }
        return out;
    }

    /** Translates cells so the lowest corner is the origin, matching {@link LimbShape}'s contract. */
    public static Set<Voxel> normalize(Collection<Voxel> cells) {
        if (cells.isEmpty()) return Set.of();
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        for (Voxel v : cells) {
            minX = Math.min(minX, v.x());
            minY = Math.min(minY, v.y());
            minZ = Math.min(minZ, v.z());
        }
        Voxel shift = new Voxel(-minX, -minY, -minZ);
        Set<Voxel> out = new TreeSet<>();
        for (Voxel v : cells) out.add(v.add(shift));
        return out;
    }

    /**
     * Keeps only the biggest 6-connected component, dropping stray voxel noise. Cells are visited in
     * {@link Voxel} order and ties go to the lowest-ordered component, because a baked shape feeds
     * {@code digest()}: an order-dependent answer would make two clients bake different limbs.
     */
    public static Set<Voxel> largestComponent(Collection<Voxel> cells, Voxel seed) {
        if (cells.isEmpty()) return Set.of();
        if (seed != null && cells.contains(seed)) {
            return flood(new HashSet<>(cells), seed);
        }
        Set<Voxel> pool = new TreeSet<>(cells);
        Set<Voxel> seen = new HashSet<>();
        Set<Voxel> best = Set.of();
        for (Voxel start : pool) {
            if (seen.contains(start)) continue;
            Set<Voxel> component = flood(pool, start);
            seen.addAll(component);
            if (component.size() > best.size()) best = component;
        }
        return best;
    }

    private static Set<Voxel> flood(Set<Voxel> pool, Voxel start) {
        Set<Voxel> seen = new LinkedHashSet<>();
        List<Voxel> stack = new ArrayList<>();
        stack.add(start);
        seen.add(start);
        while (!stack.isEmpty()) {
            Voxel v = stack.remove(stack.size() - 1);
            for (Voxel n : neighbours6(v)) {
                if (pool.contains(n) && seen.add(n)) stack.add(n);
            }
        }
        return seen;
    }

    public static Set<Voxel> largestComponent(Collection<Voxel> cells) {
        return largestComponent(cells, null);
    }

    /** Six-neighbour flood fill; the same connectivity rule {@code LimbShape.isContiguous} uses. */
    public static List<Voxel> neighbours6(Voxel v) {
        return List.of(
                new Voxel(v.x() + 1, v.y(), v.z()),
                new Voxel(v.x() - 1, v.y(), v.z()),
                new Voxel(v.x(), v.y() + 1, v.z()),
                new Voxel(v.x(), v.y() - 1, v.z()),
                new Voxel(v.x(), v.y(), v.z() + 1),
                new Voxel(v.x(), v.y(), v.z() - 1));
    }

    /** Removes cells with fewer than {@code minNeighbours} solid neighbours, e.g. single-voxel spikes. */
    public static Set<Voxel> erode(Collection<Voxel> cells, int minNeighbours) {
        Set<Voxel> pool = new HashSet<>(cells);
        Set<Voxel> out = new TreeSet<>();
        for (Voxel v : pool) {
            int n = 0;
            for (Voxel nb : neighbours6(v)) {
                if (pool.contains(nb)) n++;
            }
            if (n >= minNeighbours) out.add(v);
        }
        return out;
    }

    /** Physical size of a cell count at a given pitch, e.g. "0.375 blocks wide". */
    public static double blocks(int voxels, int voxelsPerBlock) {
        return (double) voxels / voxelsPerBlock;
    }
}

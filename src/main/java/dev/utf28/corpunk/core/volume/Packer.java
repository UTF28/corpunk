package dev.utf28.corpunk.core.volume;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * First-fit-decreasing auto-packer: biggest limb first, then lowest Z, lowest Y, lowest X, then
 * orientation index order. Deterministic on purpose - two clients pressing "auto pack" must
 * produce the identical grid, otherwise the server cannot accept the result as authoritative.
 *
 * <p>Exhaustive packing of irregular polycubes is NP-complete, so both a node budget and a wall
 * clock budget are enforced and a partial answer is reported rather than hanging the server tick.
 */
public final class Packer {

    private final Budget budget;

    public Packer(Budget budget) {
        this.budget = budget == null ? Budget.DEFAULT : budget;
    }

    public record Budget(int maxNodes, long maxNanos) {
        public static final Budget DEFAULT = new Budget(400_000, 24_000_000L);
        public static final Budget QUICK = new Budget(40_000, 6_000_000L);
    }

    /** Outcome of a pack attempt. {@code incomplete} lists shapes that never fitted. */
    public record PackResult(List<String> placedKeys, List<String> incomplete, int nodes, long nanos,
                             boolean exhaustedBudget) {

        public boolean complete() {
            return incomplete.isEmpty();
        }
    }

    public PackResult pack(VolumeGrid target, List<LimbShape> shapes) {
        return pack(target, shapes, o -> true);
    }

    public PackResult pack(VolumeGrid target, List<LimbShape> shapes, Predicate<Orientation> orientationFilter) {
        long started = System.nanoTime();
        List<LimbShape> order = new ArrayList<>(shapes);
        order.sort(Comparator.comparingInt(LimbShape::cellCount).reversed()
                .thenComparing(LimbShape::id));

        List<String> placed = new ArrayList<>();
        List<String> incomplete = new ArrayList<>();
        nodesAttempted = 0;
        boolean ranOut = false;

        for (int i = 0; i < order.size(); i++) {
            LimbShape shape = order.get(i);
            String key = nextKey(target, shape);
            if (fit(target, shape, key, orientationFilter)) {
                target.place(shape, key, lastOrigin, lastOrientation);
                placed.add(key);
            } else {
                incomplete.add(shape.id());
            }
            if (nodesAttempted >= budget.maxNodes() || System.nanoTime() - started >= budget.maxNanos()) {
                ranOut = true;
                for (int rest = i + 1; rest < order.size(); rest++) {
                    incomplete.add(order.get(rest).id());
                }
                break;
            }
        }
        return new PackResult(placed, incomplete, nodesAttempted, System.nanoTime() - started, ranOut);
    }

    // Scratch fields: a pack attempt is single-threaded and short lived.
    private Voxel lastOrigin = Voxel.ZERO;
    private Orientation lastOrientation = Orientation.IDENTITY;
    private int nodesAttempted;

    private boolean fit(VolumeGrid target, LimbShape shape, String key, Predicate<Orientation> orientationFilter) {
        // Cell order first, orientation as the tiebreak: the promised result is the lowest free cell,
        // not the lowest orientation index. Each candidate is measured against the rotated bounding box
        // -- bounding the loops by the identity box instead makes a limb that only fits lying down
        // unfindable, and a 5-tall arm reports "no room" for a bag that has plenty.
        for (int z = 0; z < target.depth(); z++) {
            for (int y = 0; y < target.height(); y++) {
                for (int x = 0; x < target.width(); x++) {
                    Voxel origin = new Voxel(x, y, z);
                    for (Orientation o : Orientation.all()) {
                        if (!shape.allows(o) || !orientationFilter.test(o)) continue;
                        LimbShape rotated = shape.oriented(o);
                        if (x + rotated.width() > target.width() || y + rotated.height() > target.height()
                                || z + rotated.depth() > target.depth()) continue;
                        nodesAttempted++;
                        if (target.check(shape, origin, o, key).allowed()) {
                            lastOrigin = origin;
                            lastOrientation = o;
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static String nextKey(VolumeGrid target, LimbShape shape) {
        int n = 0;
        String candidate;
        do {
            candidate = shape.id() + "#" + n++;
        } while (target.contains(candidate));
        return candidate;
    }
}

package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.volume.CellTrait;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Orientation;
import dev.utf28.corpunk.core.volume.VolumeGrid;
import dev.utf28.corpunk.core.volume.Voxel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Fit the loose pile into the grid, largest first, through the container's own {@code check}/{@code place}
 * pair.
 *
 * <p><b>Why this does not call {@code core/volume/Packer}.</b> The packer writes straight into a
 * {@code VolumeGrid} and invents its own placement keys, because a bare grid has no other authority. A
 * container does: it owns a {@code limbs} map keyed by {@code LimbInstance.id()} alongside the occupancy, so
 * a grid the packer rewrote would disagree with the map that attribute aggregation, the GUI and the save
 * format all read. Packing a scratch grid and copying the placements back would need a key mapping that does
 * not exist. This is therefore the same first-fit scan, expressed as the edits the container would accept
 * from a player - one authority, one code path, and an auto-pack cannot smuggle in a placement that a manual
 * one would have refused.
 *
 * <p>Ordering is part of the contract, not an optimisation: big shapes first, then shape id, then limb id.
 * Any of those three being unstable makes the same bag pack differently on two loads, and "my items moved by
 * themselves after a restart" is indistinguishable from a corrupted save.
 *
 * <p>Limb instances, not shapes, are the unit of work: a shape can appear on two limbs, and packing a shape
 * without its limb would drop the vitality and tags that ride on the instance.
 *
 * <p>Two entry points, one scan. {@link #pack} fills the holes around what the player already placed and
 * touches nothing else; {@link #tidy} takes everything back into the pile first and re-decides the layout.
 */
public final class VolumeAutoPack {

    /**
     * What happened. {@code placed} are limb keys that landed, {@code incomplete} the shape ids that did not
     * - shape ids rather than keys, because a shape the pack has no room for may be shared by several limbs
     * and the player's question is "what would not fit", not "which copy".
     */
    public record Result(List<String> placed, List<String> incomplete, int cellsUsed) {

        public boolean complete() {
            return incomplete.isEmpty();
        }

        public boolean nothingHappened() {
            return placed.isEmpty();
        }
    }

    private VolumeAutoPack() {
    }

    /**
     * How many real cells one proxy cell covers along each axis.
     *
     * <p>Two is the smallest value that still tells two placements apart: at four a specimen bag's proxy
     * grid would be a single cell, and the shadow would refuse every limb after the first.
     */
    private static final int PROXY_EDGE = 2;

    /** @return the outcome; a read-only container reports everything as incomplete and changes nothing */
    public static Result pack(IVolumeContainer container) {
        List<String> placed = new ArrayList<>();
        List<String> incomplete = new ArrayList<>();
        if (container == null) return new Result(placed, incomplete, 0);

        List<LimbInstance> queue = new ArrayList<>(container.loose());
        queue.sort(Comparator.comparingInt((LimbInstance limb) -> cellsOf(container, limb)).reversed()
                .thenComparing(LimbInstance::shapeId, Comparator.nullsLast(String::compareTo))
                .thenComparing(limb -> limb.id().toString()));

        int used = 0;
        for (LimbInstance limb : queue) {
            LimbShape shape = container.shapeOf(limb);
            if (shape == null) {
                incomplete.add(limb.shapeId());
                continue;
            }
            Spot spot = findSpot(container, shape, limb.id().toString());
            if (spot == null || !container.place(limb, spot.origin(), spot.orientation(), CellTrait.STORABLE)) {
                incomplete.add(limb.shapeId());
                continue;
            }
            placed.add(limb.id().toString());
            used += shape.cellCount();
        }
        return new Result(placed, incomplete, used);
    }

    /**
     * Re-packs the whole container - placed limbs included - which is what the "tidy" button asks for.
     *
     * <p><b>Why it can be denser than {@link #pack}.</b> {@code pack} only fills the holes a hand-placed
     * layout happens to leave; a limb that was dropped at a bad spot stays there forever and keeps
     * blocking the cells around it. Taking everything back into the pile first means the scan starts
     * against an empty grid, so the layout is decided by the shapes rather than by the order a player
     * happened to click.
     *
     * <p><b>What the proxy is and is not.</b> A 2x2x2 downsample is far too coarse to decide anything:
     * a bag is 2x3x2 proxy cells and one arm's proxy is already 2x4x2, so the proxy grid cannot even hold
     * the limbs it is meant to arrange. It is therefore used to <em>screen and order</em> - the shadow of
     * claimed proxy cells steers a limb away from sharing a coarse cell with its neighbours - and every
     * placement is still decided by {@link IVolumeContainer#check} against the real grid. When the proxy
     * finds nothing, the plain scan runs instead; a limb that cannot be planned at proxy resolution is
     * still placed, just without the screening.
     *
     * <p>Nothing is dropped: a limb that ends up with no room stays in {@code loose()} and its shape id
     * is reported in {@link Result#incomplete()}.
     */
    public static Result tidy(IVolumeContainer container) {
        List<String> placed = new ArrayList<>();
        List<String> incomplete = new ArrayList<>();
        if (container == null) return new Result(placed, incomplete, 0);

        // A limb that cannot be taken off the grid - a read-only container - is left exactly where it
        // is and never re-placed, so the duplicate-key refusal inside place() cannot be reached.
        for (String key : new ArrayList<>(container.grid().placementKeys())) {
            container.remove(key);
        }

        List<LimbInstance> queue = new ArrayList<>(container.loose());
        queue.sort(Comparator.comparingInt((LimbInstance limb) -> proxyCellsOf(container, limb)).reversed()
                .thenComparing(Comparator.comparingInt((LimbInstance limb) -> cellsOf(container, limb)).reversed())
                .thenComparing(LimbInstance::shapeId, Comparator.nullsLast(String::compareTo))
                .thenComparing(limb -> limb.id().toString()));

        int used = 0;
        for (LimbInstance limb : queue) {
            LimbShape shape = container.shapeOf(limb);
            if (shape == null) {
                incomplete.add(limb.shapeId());
                continue;
            }
            Spot spot = findTidySpot(container, shape, limb.id().toString());
            if (spot == null || !container.place(limb, spot.origin(), spot.orientation(), CellTrait.STORABLE)) {
                incomplete.add(limb.shapeId());
                continue;
            }
            placed.add(limb.id().toString());
            used += shape.cellCount();
        }
        return new Result(placed, incomplete, used);
    }

    /** Proxy screening first, the plain scan as the fallback; both end in a real {@code check}. */
    private static Spot findTidySpot(IVolumeContainer container, LimbShape shape, String key) {
        Spot screened = scanProxy(container, shape, key, proxyShadow(container.grid()));
        return screened != null ? screened : findSpot(container, shape, key);
    }

    /**
     * Same first-fit order as {@link #findSpot}, with one extra requirement: no proxy cell the limb would
     * claim may already be claimed in the shadow.
     */
    private static Spot scanProxy(IVolumeContainer container, LimbShape shape, String key, boolean[] shadow) {
        VolumeGrid grid = container.grid();
        int w = grid.width();
        int h = grid.height();
        int d = grid.depth();
        int pw = proxyEdge(w);
        int ph = proxyEdge(h);
        for (int z = 0; z < d; z++) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    Voxel origin = new Voxel(x, y, z);
                    for (Orientation orientation : Orientation.all()) {
                        if (!shape.allows(orientation)) continue;
                        if (!container.check(shape, origin, orientation, key, CellTrait.STORABLE).allowed()) {
                            continue;
                        }
                        if (!proxyFree(shadow, pw, ph, shape, origin, orientation)) continue;
                        return new Spot(origin, orientation);
                    }
                }
            }
        }
        return null;
    }

    /**
     * The coarse view the screening reads. Rebuilt from the real grid before every limb rather than
     * carried alongside the placements, so it can never drift from the occupancy it stands for.
     */
    private static boolean[] proxyShadow(VolumeGrid grid) {
        int pw = proxyEdge(grid.width());
        int ph = proxyEdge(grid.height());
        int pd = proxyEdge(grid.depth());
        boolean[] shadow = new boolean[pw * ph * pd];
        for (Voxel v : grid.occupiedCellsList()) {
            shadow[proxyIndex(pw, ph, v.x(), v.y(), v.z())] = true;
        }
        return shadow;
    }

    /**
     * Cells are known to be in bounds - {@code check} already said so - so the index cannot leave the
     * shadow.
     */
    private static boolean proxyFree(boolean[] shadow, int pw, int ph, LimbShape shape, Voxel origin,
                                     Orientation orientation) {
        for (Voxel local : shape.oriented(orientation).cells()) {
            if (shadow[proxyIndex(pw, ph, local.x() + origin.x(), local.y() + origin.y(),
                    local.z() + origin.z())]) {
                return false;
            }
        }
        return true;
    }

    private static int proxyEdge(int edge) {
        return (edge + PROXY_EDGE - 1) / PROXY_EDGE;
    }

    private static int proxyIndex(int pw, int ph, int x, int y, int z) {
        return (z / PROXY_EDGE) * pw * ph + (y / PROXY_EDGE) * pw + (x / PROXY_EDGE);
    }

    /** Coarse footprint, used to order the queue: a limb that eats whole proxy cells goes first. */
    private static int proxyCellsOf(IVolumeContainer container, LimbInstance limb) {
        LimbShape shape = container.shapeOf(limb);
        if (shape == null) return 0;
        Set<Voxel> coarse = new HashSet<>();
        for (Voxel v : shape.cells()) {
            coarse.add(new Voxel(v.x() / PROXY_EDGE, v.y() / PROXY_EDGE, v.z() / PROXY_EDGE));
        }
        return coarse.size();
    }

    /**
     * Lowest cell wins, orientation is the tiebreak - the same rule {@code Packer} documents, because a
     * player scanning the 2D slices expects a repacked limb to appear on the earliest layer, not at whatever
     * rotation happened to be tried first.
     *
     * <p>The requirement is {@link CellTrait#STORABLE} rather than editable: a repack is the container
     * putting its own pile away, so it may use the storage-only half of a bag that a hand edit may not.
     */
    private static Spot findSpot(IVolumeContainer container, LimbShape shape, String key) {
        int w = container.grid().width();
        int h = container.grid().height();
        int d = container.grid().depth();
        for (int z = 0; z < d; z++) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    Voxel origin = new Voxel(x, y, z);
                    for (Orientation orientation : Orientation.all()) {
                        if (!shape.allows(orientation)) continue;
                        if (!container.check(shape, origin, orientation, key, CellTrait.STORABLE).allowed()) {
                            continue;
                        }
                        return new Spot(origin, orientation);
                    }
                }
            }
        }
        return null;
    }

    private static int cellsOf(IVolumeContainer container, LimbInstance limb) {
        LimbShape shape = container.shapeOf(limb);
        return shape == null ? 0 : shape.cellCount();
    }

    /** Where a limb would go; never stored, always consumed by the very next {@code place}. */
    private record Spot(Voxel origin, Orientation orientation) {
    }
}

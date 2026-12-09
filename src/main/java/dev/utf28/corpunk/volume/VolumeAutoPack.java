package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.volume.CellTrait;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Orientation;
import dev.utf28.corpunk.core.volume.Voxel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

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

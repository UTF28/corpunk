package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Orientation;
import dev.utf28.corpunk.core.volume.PlacementCheck;
import dev.utf28.corpunk.core.volume.Placement;
import dev.utf28.corpunk.core.volume.VolumeGrid;
import dev.utf28.corpunk.core.volume.Voxel;

import java.util.List;
import java.util.Map;

/**
 * Anything that holds limbs in a 3D volume: a specimen bag, a body cavity, later a surgery table.
 * The GUI and the network only ever talk to this interface, which is why a block entity can become
 * a valid target without touching the menu.
 *
 * <p>Implementations are server-authoritative. The client keeps a mirror it may paint from, but a
 * mutation on the mirror is only a prediction until the server's snapshot comes back.
 */
public interface IVolumeContainer {

    VolumeGrid grid();

    /** Shape lookup; {@code null} when the shape is unknown, which must surface as UNKNOWN_SHAPE. */
    LimbShape shapeOf(String shapeId);

    /** Every limb held here, including the unplaced ones waiting in {@link #loose()}. */
    Map<String, LimbInstance> limbs();

    /** Limbs that are in the container but deliberately not occupying the grid. */
    List<LimbInstance> loose();

    default boolean canPlace(LimbShape shape, Voxel origin, Orientation orientation, String selfKey) {
        return check(shape, origin, orientation, selfKey).allowed();
    }

    PlacementCheck check(LimbShape shape, Voxel origin, Orientation orientation, String selfKey);

    /** Returns false, rather than throwing, when the edit is not allowed. */
    boolean place(LimbInstance limb, Voxel origin, Orientation orientation);

    boolean rotate(String key, int direction);

    boolean move(String key, Voxel origin, Orientation orientation);

    boolean remove(String key);

    /** Marks a limb as carried but unplaced, so it survives relog without occupying volume. */
    boolean addLoose(LimbInstance limb);

    boolean takeLoose(java.util.UUID limbId);

    /** Called after any accepted edit: recompute derived state and schedule a sync. */
    void onVolumeChanged();

    /** NBT-ish tag name the store reads and writes under; {@code corpunk_volume}. */
    String storageKey();
}

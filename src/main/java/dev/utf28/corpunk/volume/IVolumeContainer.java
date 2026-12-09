package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.volume.CellTrait;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Orientation;
import dev.utf28.corpunk.core.volume.PlacementCheck;
import dev.utf28.corpunk.core.volume.Placement;
import dev.utf28.corpunk.core.volume.VolumeGrid;
import dev.utf28.corpunk.core.volume.Voxel;
import net.minecraftforge.common.capabilities.AutoRegisterCapability;

import java.util.List;
import java.util.Map;

/**
 * Anything that holds limbs in a 3D volume: a specimen bag, a body cavity, later a surgery table.
 * The GUI and the network only ever talk to this interface, which is why a block entity can become
 * a valid target without touching the menu.
 *
 * <p>Implementations are server-authoritative. The client keeps a mirror it may paint from, but a
 * mutation on the mirror is only a prediction until the server's snapshot comes back.
 *
 * <p>{@code @AutoRegisterCapability} is the 1.20.1 way to declare the capability without a
 * {@code RegisterCapabilitiesEvent} handler; FML scans the annotation at mod-load time and names the
 * capability after this type. It must sit on the interface, because {@code CapabilityManager} keys on
 * the annotated type, and adding it changes no signature, so it is not a contract change.
 */
@AutoRegisterCapability
public interface IVolumeContainer {

    VolumeGrid grid();

    /** Shape lookup; {@code null} when the shape is unknown, which must surface as UNKNOWN_SHAPE. */
    LimbShape shapeOf(String shapeId);

    /**
     * Shape lookup by instance, which is not always the shape its id names: an identified limb's
     * geometry is derived from its modifications rather than stored. The default resolves the id, so
     * an implementation that predates derived shapes keeps working, but {@link #place} must resolve
     * through this method - a limb placed by id would occupy the preset's volume instead of its own.
     */
    default LimbShape shapeOf(LimbInstance limb) {
        return limb == null ? null : shapeOf(limb.shapeId());
    }

    /** Every limb held here, including the unplaced ones waiting in {@link #loose()}. */
    Map<String, LimbInstance> limbs();

    /** Limbs that are in the container but deliberately not occupying the grid. */
    List<LimbInstance> loose();

    default boolean canPlace(LimbShape shape, Voxel origin, Orientation orientation, String selfKey) {
        return check(shape, origin, orientation, selfKey).allowed();
    }

    PlacementCheck check(LimbShape shape, Voxel origin, Orientation orientation, String selfKey);

    /**
     * As {@link #check(LimbShape, Voxel, Orientation, String)} with a per-cell trait requirement. The
     * default ignores the requirement, so an implementation that predates traits keeps compiling and
     * keeps its old answer.
     */
    default PlacementCheck check(LimbShape shape, Voxel origin, Orientation orientation, String selfKey,
                                 int requiredTraits) {
        return check(shape, origin, orientation, selfKey);
    }

    /** The trait mask of one cell, or {@link CellTrait#NONE} outside the grid. */
    default int traitsAt(Voxel v) {
        return grid().traitsAt(v.x(), v.y(), v.z());
    }

    /** Returns false, rather than throwing, when the edit is not allowed. */
    boolean place(LimbInstance limb, Voxel origin, Orientation orientation);

    /**
     * As {@link #place(LimbInstance, Voxel, Orientation)} with a per-cell trait requirement, which is
     * how auto-pack stores into cells a player may not edit by hand. The default drops the
     * requirement so an implementation that predates traits keeps its old answer.
     */
    default boolean place(LimbInstance limb, Voxel origin, Orientation orientation, int requiredTraits) {
        return place(limb, origin, orientation);
    }

    /**
     * One quarter turn about one grid axis, in place.
     *
     * @param direction the {@code RotationAxis} ordinal (0=X, 1=Y, 2=Z); the origin is kept, so a
     *                  limb that would leave the grid after turning is refused rather than slid
     */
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

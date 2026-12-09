package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.volume.CellTrait;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Orientation;
import dev.utf28.corpunk.core.volume.Placement;
import dev.utf28.corpunk.core.volume.PlacementCheck;
import dev.utf28.corpunk.core.volume.PlacementStatus;
import dev.utf28.corpunk.core.volume.RotationAxis;
import dev.utf28.corpunk.core.volume.VolumeGrid;
import dev.utf28.corpunk.core.volume.Voxel;
import dev.utf28.corpunk.data.ValidationIssue;
import dev.utf28.corpunk.util.NbtJsonBridge;
import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * The server-side {@link IVolumeContainer} every host wraps: a grid, the limbs it holds, and the
 * shape lookup needed to interpret them. Nothing in here decides *who* may edit; that is the menu
 * and the network layer, which is why a bag, a corpse and a future surgery table can all own one.
 *
 * <p>Two states matter to callers:
 * <ul>
 *   <li>{@link #isDirty()} - an accepted edit sets it, {@link #markClean()} clears it. The item-stack
 *       store writes the tag on this flag rather than on every call, so a rejected edit never touches
 *       the save.</li>
 *   <li>{@link #isReadOnly()} - a container built from a tag that could not be rebuilt (see
 *       {@link VolumeNbt#read}) still shows its contents and refuses every edit. Losing a player's
 *       limb list to a hand-edited file is the failure this prevents.</li>
 * </ul>
 *
 * <p>{@link #remove(String)} un-places a limb into {@link #loose()} instead of deleting it: taking an
 * arm out of the grid is a different act from throwing the arm away, and the menu needs both.
 */
public final class VolumeContainer implements IVolumeContainer {

    private final VolumeGrid grid;
    private final Function<String, LimbShape> shapes;
    private final Function<LimbInstance, LimbShape> instanceShapes;
    /** Keyed by limb-instance uuid string, insertion ordered so snapshots and syncs are stable. */
    private final Map<String, LimbInstance> limbs = new LinkedHashMap<>();
    private final List<LimbInstance> loose = new ArrayList<>();
    private final Map<String, List<String>> connectors = new LinkedHashMap<>();
    private final List<ValidationIssue> issues = new ArrayList<>();

    private Runnable changeListener;
    private boolean dirty;
    private boolean readOnly;
    /** The finding that made this container read-only; null whenever it is writable. */
    private ValidationIssue rejectReason;

    public VolumeContainer(VolumeGrid grid, Function<String, LimbShape> shapes) {
        this(grid, shapes, null);
    }

    /**
     * @param instanceShapes resolves a limb instance to the volume it actually occupies, which an
     *                       identified limb does not take from its shape id. {@code null} falls back to
     *                       the id lookup, which is what every container built before derived shapes
     *                       wants.
     */
    public VolumeContainer(VolumeGrid grid, Function<String, LimbShape> shapes,
                           Function<LimbInstance, LimbShape> instanceShapes) {
        this.grid = grid;
        Function<String, LimbShape> byId = shapes == null ? id -> null : shapes;
        this.shapes = byId;
        this.instanceShapes = instanceShapes == null
                ? limb -> limb == null ? null : byId.apply(limb.shapeId())
                : instanceShapes;
    }

    /**
     * Rebuilds a container from a stored tag. A rejected document yields a read-only container
     * holding nothing but the finding, so the caller can still show the player what is in the bag and
     * the raw NBT stays reachable for {@code /data get}.
     *
     * <p>Both rejection types are caught, not just {@link VolumeNbt.VolumeDataException}: a field the
     * strict readers cannot use ({@code W} absent, {@code Vit} a string) surfaces as
     * {@link NbtJsonBridge.BridgeException}, and either way an inventory containing one bad bag must
     * still load. Losing every limb in the stack to a hand-edited file is the failure this prevents.
     */
    public static VolumeContainer fromTag(CompoundTag tag, Function<String, LimbShape> shapes, int maxEdge) {
        return fromTag(tag, shapes, null, maxEdge);
    }

    /**
     * As {@link #fromTag(CompoundTag, Function, int)} with an instance-aware shape resolver, so a save
     * holding identified limbs is rebuilt against the geometry they actually occupy.
     */
    public static VolumeContainer fromTag(CompoundTag tag, Function<String, LimbShape> shapes,
                                          Function<LimbInstance, LimbShape> instanceShapes, int maxEdge) {
        VolumeNbt.Snapshot snapshot;
        List<ValidationIssue> findings = new ArrayList<>();
        try {
            snapshot = VolumeNbt.read(tag, shapes, instanceShapes, maxEdge, findings);
        } catch (VolumeNbt.VolumeDataException | NbtJsonBridge.BridgeException e) {
            ValidationIssue rejection = e instanceof VolumeNbt.VolumeDataException vde
                    ? vde.asIssue(VolumeNbt.KEY)
                    : ValidationIssue.error("N0001", VolumeNbt.KEY,
                            ((NbtJsonBridge.BridgeException) e).pointer(), e.getMessage());
            VolumeContainer rejected = new VolumeContainer(new VolumeGrid(1, 1, 1), shapes, instanceShapes);
            // The blocking finding leads, because a reader that shows only the first line must see why
            // the bag is frozen rather than a warning the loader emitted on the way to that conclusion.
            rejected.issues.add(rejection);
            rejected.issues.addAll(findings);
            rejected.rejectReason = rejection;
            rejected.readOnly = true;
            return rejected;
        }
        // read() already rebuilt the grid, placements included, so nothing is placed a second time here.
        VolumeContainer container = new VolumeContainer(snapshot.grid(), shapes, instanceShapes);
        container.issues.addAll(findings);
        for (VolumeNbt.Entry entry : snapshot.entries()) {
            String key = entry.limb().id().toString();
            container.limbs.put(key, entry.limb());
            container.connectors.put(key, entry.connectors());
        }
        container.loose.addAll(snapshot.loose());
        for (LimbInstance limb : snapshot.loose()) {
            container.limbs.putIfAbsent(limb.id().toString(), limb);
        }
        return container;
    }

    /** An empty container of the given size; {@link #toTag()} still writes a full, readable layout. */
    public static VolumeContainer fresh(int width, int height, int depth, Function<String, LimbShape> shapes) {
        return fresh(width, height, depth, shapes, null);
    }

    /** As {@link #fresh(int, int, int, Function)} with an instance-aware shape resolver. */
    public static VolumeContainer fresh(int width, int height, int depth, Function<String, LimbShape> shapes,
                                        Function<LimbInstance, LimbShape> instanceShapes) {
        return new VolumeContainer(new VolumeGrid(width, height, depth), shapes, instanceShapes);
    }

    public CompoundTag toTag() {
        List<VolumeNbt.Entry> entries = new ArrayList<>();
        for (Placement placement : grid.placements().values()) {
            LimbInstance limb = limbs.get(placement.key());
            if (limb == null) {
                // A grid cell with no limb behind it is exactly the inconsistency VolumeNbt refuses
                // to write; dropping the placement would hide the bug, so this is an error, not a skip.
                throw new IllegalStateException("grid cell is owned by " + placement.key()
                        + " but no such limb is in this container");
            }
            entries.add(new VolumeNbt.Entry(limb, placement,
                    connectors.getOrDefault(placement.key(), List.of())));
        }
        return VolumeNbt.write(new VolumeNbt.Snapshot(grid, entries, loose));
    }

    @Override
    public VolumeGrid grid() {
        return grid;
    }

    @Override
    public LimbShape shapeOf(String shapeId) {
        return shapeId == null ? null : shapes.apply(shapeId);
    }

    @Override
    public LimbShape shapeOf(LimbInstance limb) {
        return limb == null ? null : instanceShapes.apply(limb);
    }

    @Override
    public Map<String, LimbInstance> limbs() {
        return Collections.unmodifiableMap(limbs);
    }

    @Override
    public List<LimbInstance> loose() {
        return Collections.unmodifiableList(loose);
    }

    public Placement placementOf(String key) {
        return grid.get(key);
    }

    public List<String> connectorsOf(String key) {
        return connectors.getOrDefault(key, List.of());
    }

    public void setConnectors(String key, List<String> ids) {
        if (!grid.contains(key)) return;
        connectors.put(key, ids == null ? List.of() : List.copyOf(ids));
        onVolumeChanged();
    }

    public List<ValidationIssue> issues() {
        return Collections.unmodifiableList(issues);
    }

    /** Why {@link #isReadOnly()} is set, or null when the container accepts edits. */
    public ValidationIssue rejectReason() {
        return rejectReason;
    }

    /** Runs after every accepted edit; the stack store uses it to write the tag immediately. */
    public void onChanged(Runnable listener) {
        this.changeListener = listener;
    }

    @Override
    public PlacementCheck check(LimbShape shape, Voxel origin, Orientation orientation, String selfKey) {
        if (readOnly) {
            return PlacementCheck.fail(PlacementStatus.NOT_PERMITTED, java.util.Set.of(), java.util.Set.of(),
                    grid.freeCells());
        }
        return grid.check(shape, origin, orientation, selfKey);
    }

    @Override
    public PlacementCheck check(LimbShape shape, Voxel origin, Orientation orientation, String selfKey,
                                int requiredTraits) {
        if (readOnly) {
            return PlacementCheck.fail(PlacementStatus.NOT_PERMITTED, java.util.Set.of(), java.util.Set.of(),
                    grid.freeCells());
        }
        return grid.check(shape, origin, orientation, selfKey, requiredTraits);
    }

    @Override
    public boolean place(LimbInstance limb, Voxel origin, Orientation orientation) {
        return place(limb, origin, orientation, CellTrait.EDITABLE);
    }

    @Override
    public boolean place(LimbInstance limb, Voxel origin, Orientation orientation, int requiredTraits) {
        if (readOnly || limb == null) return false;
        String key = limb.id().toString();
        LimbShape shape = shapeOf(limb);
        if (!check(shape, origin, orientation, key, requiredTraits).allowed()) return false;
        try {
            grid.place(shape, key, origin, orientation);
        } catch (IllegalArgumentException | IllegalStateException e) {
            // check() and place() agree unless two edits raced; a false return is the contract, so the
            // caller never has to know that the grid defends itself.
            return false;
        }
        limbs.put(key, limb);
        loose.removeIf(l -> l.id().equals(limb.id()));
        connectors.putIfAbsent(key, List.of());
        onVolumeChanged();
        return true;
    }

    @Override
    public boolean rotate(String key, int direction) {
        if (direction < 0 || direction >= RotationAxis.values().length) return false;
        Placement current = grid.get(key);
        if (current == null) return false;
        return move(key, current.origin(), current.orientation().rotate(RotationAxis.values()[direction], 1));
    }

    @Override
    public boolean move(String key, Voxel origin, Orientation orientation) {
        if (readOnly) return false;
        Placement current = grid.get(key);
        if (current == null || origin == null || orientation == null) return false;
        if (!check(current.shape(), origin, orientation, key, CellTrait.EDITABLE).allowed()) return false;
        try {
            grid.relocate(key, origin, orientation);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return false;
        }
        onVolumeChanged();
        return true;
    }

    @Override
    public boolean remove(String key) {
        if (readOnly) return false;
        LimbInstance limb = limbs.get(key);
        if (limb == null) return false;
        if (!grid.remove(key)) return false;
        connectors.remove(key);
        if (loose.stream().noneMatch(l -> l.id().equals(limb.id()))) {
            loose.add(limb);
        }
        onVolumeChanged();
        return true;
    }

    @Override
    public boolean addLoose(LimbInstance limb) {
        if (readOnly || limb == null) return false;
        String key = limb.id().toString();
        if (limbs.containsKey(key)) return false;
        limbs.put(key, limb);
        loose.add(limb);
        onVolumeChanged();
        return true;
    }

    @Override
    public boolean takeLoose(UUID limbId) {
        if (readOnly || limbId == null) return false;
        if (!loose.removeIf(l -> l.id().equals(limbId))) return false;
        limbs.remove(limbId.toString());
        connectors.remove(limbId.toString());
        onVolumeChanged();
        return true;
    }

    /** Limbs still occupying the grid, for callers that want the placed ones only. */
    public List<LimbInstance> placed() {
        List<LimbInstance> out = new ArrayList<>(grid.placementKeys().size());
        for (String key : grid.placementKeys()) {
            LimbInstance limb = limbs.get(key);
            if (limb != null) out.add(limb);
        }
        return out;
    }

    public boolean isDirty() {
        return dirty;
    }

    public void markClean() {
        dirty = false;
    }

    public boolean isReadOnly() {
        return readOnly;
    }

    /** A corrupt save is never made writable by an edit; it is only ever replaced wholesale. */
    public void clearReadOnly() {
        readOnly = false;
        rejectReason = null;
        issues.clear();
    }

    @Override
    public void onVolumeChanged() {
        dirty = true;
        if (changeListener != null) changeListener.run();
    }

    @Override
    public String storageKey() {
        return VolumeNbt.KEY;
    }

    @Override
    public String toString() {
        return "VolumeContainer[" + grid.width() + 'x' + grid.height() + 'x' + grid.depth()
                + " limbs=" + limbs.size() + " loose=" + loose.size() + " rev=" + grid.revision()
                + (readOnly ? " READ_ONLY" : "") + ']';
    }
}

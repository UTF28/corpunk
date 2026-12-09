package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Orientation;
import dev.utf28.corpunk.core.volume.Placement;
import dev.utf28.corpunk.core.volume.VolumeGrid;
import dev.utf28.corpunk.core.volume.Voxel;
import dev.utf28.corpunk.data.ValidationIssue;
import dev.utf28.corpunk.util.LimbNbt;
import dev.utf28.corpunk.util.NbtJsonBridge;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

/**
 * The {@code corpunk_volume} layout from docs/dev/数据格式.md §3.
 *
 * <p>Two things are stored that could in principle be derived from each other: the {@code Occ}
 * bitset and the {@code Slots} placements. The bitset is what {@code VolumeGrid.check()} trusts,
 * the slots are what a limb list and a render pass trust. A file where they disagree is
 * inconsistent, and this codec refuses it instead of picking a winner - silently dropping or
 * duplicating a limb is worse than an inventory that reads as broken.
 *
 * <p>Reads are strict by design; callers in {@code VolumeContainer} catch
 * {@link VolumeDataException} and mark the container read-only so the data can still be inspected
 * and the contents salvaged by hand.
 */
public final class VolumeNbt {

    public static final String KEY = "corpunk_volume";

    public static final String F_VERSION = "V";
    public static final String F_REVISION = "R";
    public static final String F_WIDTH = "W";
    public static final String F_HEIGHT = "H";
    public static final String F_DEPTH = "D";
    public static final String F_OCCUPANCY = "Occ";
    public static final String F_SLOTS = "Slots";
    public static final String F_LOOSE = "Loose";

    public static final String F_ORIENTATION = "O";
    public static final String F_POSITION = "P";
    public static final String F_CONNECTORS = "Conn";

    /**
     * The tool bar, which is menu-owned: this codec neither reads nor writes it, and it is absent from
     * {@link #SCHEMA} because an {@code ItemStack} has no JSON shape here. It lives under
     * {@code corpunk_volume} so one bag is one document, which is why {@code StackVolumeStore.writeRoot}
     * has to carry it across a container write - the first accepted grid edit would otherwise empty the
     * bar.
     */
    public static final String F_TOOLS = "Tools";

    /**
     * Shape ids are data as well, so an unknown shape id cannot be typed by this schema; the
     * caller resolves it. Everything else is pinned so JSON round trips stay byte-identical.
     */
    public static final NbtJsonBridge.Schema SCHEMA = NbtJsonBridge.Schema.generic()
            .fields(NbtJsonBridge.Kind.INT, F_VERSION, F_REVISION)
            .fields(NbtJsonBridge.Kind.SHORT, F_WIDTH, F_HEIGHT, F_DEPTH)
            .field(F_OCCUPANCY, NbtJsonBridge.Kind.INT_ARRAY)
            .field(F_SLOTS, NbtJsonBridge.Kind.LIST)
            .field(F_LOOSE, NbtJsonBridge.Kind.LIST)
            .elements(LimbNbt.SCHEMA
                    .field(F_ORIENTATION, NbtJsonBridge.Kind.INT)
                    .field(F_POSITION, NbtJsonBridge.Kind.INT_ARRAY)
                    .field(F_CONNECTORS, NbtJsonBridge.Kind.LIST));

    /** Thrown with the JSON pointer of the offending node already inside the message. */
    public static final class VolumeDataException extends IllegalArgumentException {

        private final String pointer;

        public VolumeDataException(String pointer, String message) {
            super(pointer + ": " + message);
            this.pointer = pointer;
        }

        public String pointer() {
            return pointer;
        }

        public ValidationIssue asIssue(String sourceId) {
            return ValidationIssue.error("N0001", sourceId, pointer, getMessage());
        }
    }

    /** One limb plus where it sits. {@code key} is the limb instance uuid, which is also the
     *  {@code selfKey} handed to {@code VolumeGrid.check}. */
    public record Entry(LimbInstance limb, Placement placement, List<String> connectors) {

        public Entry {
            connectors = connectors == null ? List.of() : List.copyOf(connectors);
        }
    }

    /** A whole container: grid, placed limbs, and limbs carried with no placement yet. */
    public record Snapshot(VolumeGrid grid, List<Entry> entries, List<LimbInstance> loose) {

        public Snapshot {
            entries = entries == null ? List.of() : List.copyOf(entries);
            loose = loose == null ? List.of() : List.copyOf(loose);
        }
    }

    private VolumeNbt() {
    }

    public static CompoundTag write(Snapshot snapshot) {
        VolumeGrid grid = snapshot.grid();
        CompoundTag tag = new CompoundTag();
        tag.putInt(F_VERSION, CP.VOLUME_FORMAT_VERSION);
        tag.putInt(F_REVISION, grid.revision());
        tag.putShort(F_WIDTH, (short) grid.width());
        tag.putShort(F_HEIGHT, (short) grid.height());
        tag.putShort(F_DEPTH, (short) grid.depth());
        tag.putIntArray(F_OCCUPANCY, grid.occupancyBits());

        ListTag slots = new ListTag();
        for (Entry entry : snapshot.entries()) {
            CompoundTag slot = LimbNbt.toNbt(entry.limb());
            slot.putInt(F_ORIENTATION, entry.placement().orientation().index());
            Voxel origin = entry.placement().origin();
            slot.putIntArray(F_POSITION, new int[]{origin.x(), origin.y(), origin.z()});
            ListTag connectors = new ListTag();
            for (String connector : entry.connectors()) {
                connectors.add(StringTag.valueOf(connector));
            }
            slot.put(F_CONNECTORS, connectors);
            slots.add(slot);
        }
        tag.put(F_SLOTS, slots);
        tag.put(F_LOOSE, LimbNbt.toList(snapshot.loose()));
        return tag;
    }

    /**
     * @param shapes  resolves a shape id to a {@link LimbShape}; the caller owns the datapack
     *                registry, because a save must not be able to define geometry
     * @param maxEdge the config ceiling, re-checked so a bumped-down limit rejects old saves
     *                rather than truncating them
     */
    public static Snapshot read(CompoundTag tag, Function<String, LimbShape> shapes, int maxEdge) {
        return read(tag, shapes, maxEdge, new ArrayList<>());
    }

    /**
     * @param issues  non-null sink for recoverable findings; the overload above discards them
     */
    public static Snapshot read(CompoundTag tag, Function<String, LimbShape> shapes, int maxEdge,
                                List<ValidationIssue> issues) {
        return read(tag, shapes, null, maxEdge, issues);
    }

    /**
     * As {@link #read(CompoundTag, Function, int, List)} with an instance-aware shape resolver. A slot
     * whose limb has been identified must be rebuilt against the derived geometry, or the occupancy
     * check below would compare the preset's cells against the file's bitset and reject a valid save.
     *
     * <p>A separate overload rather than an extra parameter on the four-argument form, because
     * {@code Function<String, LimbShape>} and {@code Function<LimbInstance, LimbShape>} erase to the
     * same signature and one method taking both would not compile.
     *
     * @param instanceShapes {@code null} falls back to {@code shapes} keyed by the limb's shape id
     */
    public static Snapshot read(CompoundTag tag, Function<String, LimbShape> shapes,
                                Function<LimbInstance, LimbShape> instanceShapes, int maxEdge,
                                List<ValidationIssue> issues) {
        int version = tag.contains(F_VERSION)
                ? NbtJsonBridge.reqInt(tag, F_VERSION, "")
                : migrateLegacy(tag, issues);
        if (version > CP.VOLUME_FORMAT_VERSION) {
            throw new VolumeDataException("/" + F_VERSION, "format version " + version + " is newer than "
                    + CP.VOLUME_FORMAT_VERSION + "; this build cannot read it safely");
        }

        int w = dimension(tag, F_WIDTH, maxEdge);
        int h = dimension(tag, F_HEIGHT, maxEdge);
        int d = dimension(tag, F_DEPTH, maxEdge);
        int words = (w * h * d + 31) >>> 5;
        boolean hasBitset = tag.contains(F_OCCUPANCY, Tag.TAG_INT_ARRAY);
        int[] bits = hasBitset
                ? NbtJsonBridge.reqIntArray(tag, F_OCCUPANCY, "", words, true)
                : new int[words];

        ListTag slots = NbtJsonBridge.reqList(tag, F_SLOTS, "");
        if (!tag.contains(F_SLOTS)) {
            // An empty bag writes an empty list, so a missing key means the document was edited by
            // something that does not know this layout - not that the bag happens to be empty.
            throw new VolumeDataException("/" + F_SLOTS, "slot list is missing entirely");
        }
        int storedRevision = NbtJsonBridge.reqInt(tag, F_REVISION, "");
        if (storedRevision < slots.size()) {
            throw new VolumeDataException("/" + F_REVISION, "revision " + storedRevision
                    + " cannot describe " + slots.size() + " placements");
        }
        // place() bumps the revision once per placement, so starting exactly slots.size() edits
        // below the stored value lands the rebuilt grid on it. That is the point: a stale snapshot
        // must keep losing the revision guard, not quietly look current.
        VolumeGrid grid = new VolumeGrid(w, h, d, storedRevision - slots.size());

        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < slots.size(); i++) {
            String pointer = "/" + F_SLOTS + "/" + i;
            Tag raw = slots.get(i);
            if (!(raw instanceof CompoundTag slot)) {
                throw new VolumeDataException(pointer, "expected a compound slot");
            }
            LimbInstance limb = LimbNbt.fromNbt(slot, pointer);
            LimbShape shape = instanceShapes == null
                    ? shapes.apply(limb.shapeId())
                    : instanceShapes.apply(limb);
            if (shape == null) {
                // Phrased for both resolvers: an unregistered preset and a derivation that could not be
                // composed are the same failure here, and only the limb identifies which one it was.
                throw new VolumeDataException(pointer + "/" + LimbNbt.KEY_SHAPE,
                        "no shape for limb " + limb.id() + " (shape id " + limb.shapeId()
                                + "); the limb cannot be restored without it");
            }
            int orientationIndex = NbtJsonBridge.reqInt(slot, F_ORIENTATION, pointer);
            Orientation orientation;
            try {
                orientation = Orientation.byIndex(orientationIndex);
            } catch (IllegalArgumentException e) {
                throw new VolumeDataException(pointer + "/" + F_ORIENTATION, e.getMessage());
            }
            Voxel origin = position(slot, pointer);

            List<String> connectors = new ArrayList<>();
            ListTag rawConnectors = NbtJsonBridge.reqList(slot, F_CONNECTORS, pointer);
            for (int c = 0; c < rawConnectors.size(); c++) {
                connectors.add(rawConnectors.get(c).getAsString());
            }

            if (!shape.allows(orientation)) {
                throw new VolumeDataException(pointer + "/" + F_ORIENTATION,
                        "orientation " + orientationIndex + " is forbidden for shape " + shape.id());
            }
            try {
                grid.place(shape, limb.id().toString(), origin, orientation);
            } catch (IllegalArgumentException | IllegalStateException e) {
                // Out of bounds, an overlap between two slots, or a duplicated uuid: the grid knows
                // the cell, only this layer knows which slot to blame.
                throw new VolumeDataException(pointer + "/" + F_POSITION,
                        "slot " + i + " cannot be rebuilt: " + e.getMessage());
            }
            entries.add(new Entry(limb, new Placement(limb.id().toString(), shape, origin, orientation), connectors));
        }

        if (hasBitset) {
            int[] placed = grid.occupancyBits();
            if (!Arrays.equals(placed, bits)) {
                throw new VolumeDataException("/" + F_OCCUPANCY,
                        "bitset marks " + cellCount(bits) + " cells but the " + entries.size()
                                + " placements mark " + cellCount(placed)
                                + "; the file was hand-edited or a shape changed under it");
            }
        } else {
            issues.add(ValidationIssue.warn("N0003", KEY, "/" + F_OCCUPANCY,
                    "occupancy bitset missing; rebuilt from the slot list"));
        }

        List<LimbInstance> loose = LimbNbt.fromList(NbtJsonBridge.reqList(tag, F_LOOSE, ""), "/" + F_LOOSE);
        return new Snapshot(grid, entries, loose);
    }

    /**
     * A save with no {@code V} predates the version field, which only hand-written files can do.
     * Its {@code Occ} may be missing too; read() then takes the slot list as the truth and warns,
     * and the consistency check above still runs whenever a bitset is present.
     */
    private static int migrateLegacy(CompoundTag tag, List<ValidationIssue> issues) {
        issues.add(ValidationIssue.warn("N0002", KEY, "", "no format version, assuming 1"));
        return 1;
    }

    private static int dimension(CompoundTag tag, String field, int maxEdge) {
        int value = NbtJsonBridge.reqShort(tag, field, "");
        if (value < 1) {
            throw new VolumeDataException("/" + field, "grid edge must be >= 1, got " + value);
        }
        if (value > maxEdge) {
            throw new VolumeDataException("/" + field,
                    "grid edge " + value + " exceeds the configured maximum " + maxEdge);
        }
        return value;
    }

    private static Voxel position(CompoundTag slot, String pointer) {
        int[] p = NbtJsonBridge.reqIntArray(slot, F_POSITION, pointer, 3, true);
        return new Voxel(p[0], p[1], p[2]);
    }

    private static int cellCount(int[] bits) {
        int total = 0;
        for (int word : bits) {
            total += Integer.bitCount(word);
        }
        return total;
    }
}

package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Orientation;
import dev.utf28.corpunk.core.volume.Placement;
import dev.utf28.corpunk.core.volume.Voxel;
import dev.utf28.corpunk.core.volume.VolumeGrid;
import dev.utf28.corpunk.data.ValidationIssue;
import dev.utf28.corpunk.util.LimbNbt;
import dev.utf28.corpunk.util.NbtJsonBridge;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static dev.utf28.corpunk.util.NbtAssert.assertSameDocument;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The storage half of "存盘退出重进网格不变", provable without a running game. Each rejection is
 * pinned to the JSON pointer it must report: an operator reading {@code [CORPUNK-N0001] ... @ /Occ}
 * needs to know which field of which slot is wrong, and a raw ClassCastException tells them nothing.
 */
class VolumeNbtTest {

    private static final LimbShape BAR = LimbShape.of("corpunk:bar",
            Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0), new Voxel(2, 0, 0)), Voxel.ZERO, List.of());
    private static final LimbShape CAP = LimbShape.of("corpunk:cap", Set.of(Voxel.ZERO), Voxel.ZERO, List.of());
    /** Orientation 3 is forbidden, so a save claiming it must be rejected rather than snapped. */
    private static final LimbShape LOCKED = LimbShape.of("corpunk:locked", Set.of(Voxel.ZERO), Voxel.ZERO,
            List.of(), 8, Set.of(3));

    private static final Map<String, LimbShape> SHAPES =
            Map.of("corpunk:bar", BAR, "corpunk:cap", CAP, "corpunk:locked", LOCKED);

    private static LimbInstance limb(String shapeId, String salt) {
        UUID id = LimbInstance.deterministicId("vol", List.of(shapeId, salt));
        return new LimbInstance(id, LimbId.parse(shapeId), shapeId,
                LimbAttributes.of(Map.of("corpunk:mass", 1.5)), 0.9, Origin.unknown(), 42L,
                Set.of("corpunk:limb"));
    }

    private static VolumeNbt.Entry entry(LimbShape shape, String salt, Voxel at, Orientation orientation,
                                         String... connectors) {
        LimbInstance limb = limb(shape.id(), salt);
        return new VolumeNbt.Entry(limb, new Placement(limb.id().toString(), shape, at, orientation),
                List.of(connectors));
    }

    private static CompoundTag tagOf(VolumeNbt.Snapshot snapshot) {
        return VolumeNbt.write(snapshot);
    }

    private static VolumeNbt.Snapshot packed() {
        List<VolumeNbt.Entry> entries = List.of(
                entry(BAR, "a", new Voxel(0, 0, 0), Orientation.IDENTITY, "shoulder_l", "elbow_l"),
                entry(BAR, "b", new Voxel(0, 2, 0), Orientation.byIndex(7)),
                entry(CAP, "c", new Voxel(3, 5, 3), Orientation.byIndex(12)));
        VolumeGrid grid = new VolumeGrid(4, 6, 4);
        for (VolumeNbt.Entry e : entries) {
            grid.place(e.placement().shape(), e.limb().id().toString(), e.placement().origin(),
                    e.placement().orientation());
        }
        return new VolumeNbt.Snapshot(grid, entries, List.of(limb("corpunk:cap", "d"), limb("corpunk:bar", "e")));
    }

    private static VolumeNbt.Snapshot read(CompoundTag tag, List<ValidationIssue> issues) {
        return VolumeNbt.read(tag, SHAPES::get, 16, issues);
    }

    private static VolumeNbt.Snapshot read(CompoundTag tag) {
        return read(tag, new ArrayList<>());
    }

    @Test
    void aFilledGridComesBackWithTheSameCellsAndRevision() {
        VolumeNbt.Snapshot original = packed();
        List<ValidationIssue> issues = new ArrayList<>();
        VolumeNbt.Snapshot restored = read(tagOf(original), issues);
        assertTrue(issues.isEmpty(), issues::toString);

        assertEquals(original.grid().revision(), restored.grid().revision());
        assertArrayEquals(original.grid().occupancyBits(), restored.grid().occupancyBits());
        assertEquals(original.entries().size(), restored.entries().size());
        for (int i = 0; i < original.entries().size(); i++) {
            VolumeNbt.Entry want = original.entries().get(i);
            VolumeNbt.Entry got = restored.entries().get(i);
            assertEquals(want.limb().id(), got.limb().id());
            assertEquals(want.limb().limbId(), got.limb().limbId());
            assertEquals(want.limb().shapeId(), got.limb().shapeId());
            assertEquals(want.limb().tags(), got.limb().tags());
            assertEquals(want.limb().attributes().asMap(), got.limb().attributes().asMap());
            assertEquals(want.limb().origin(), got.limb().origin());
            assertEquals(want.placement().origin(), got.placement().origin());
            assertEquals(want.placement().orientation().index(), got.placement().orientation().index());
            assertEquals(want.connectors(), got.connectors());
        }
        assertEquals(List.of(original.loose().get(0).id(), original.loose().get(1).id()),
                List.of(restored.loose().get(0).id(), restored.loose().get(1).id()));
    }

    @Test
    void theVolumeTagRoundTripsThroughJsonWithoutChangingATagType() {
        CompoundTag original = tagOf(packed());
        String json = NbtJsonBridge.stringify(original, VolumeNbt.SCHEMA);
        // write() builds the slot compounds and parse() rebuilds them, so their children can land in
        // the hash map in a different order; what must not change is any tag id, including the element
        // type an empty Conn:[] carries in its list header.
        assertSameDocument(original, NbtJsonBridge.parse(json, VolumeNbt.SCHEMA), "json was " + json);
    }

    @Test
    void aBitsetThatDisagreesWithTheSlotsIsAnErrorNotAWinner() {
        CompoundTag tag = tagOf(packed());
        int[] bits = tag.getIntArray(VolumeNbt.F_OCCUPANCY);
        bits[0] ^= 1 << 31;
        tag.put(VolumeNbt.F_OCCUPANCY, new IntArrayTag(bits));
        VolumeNbt.VolumeDataException e = assertThrows(VolumeNbt.VolumeDataException.class, () -> read(tag));
        assertEquals("/Occ", e.pointer());
        assertTrue(e.getMessage().contains("hand-edited"), e.getMessage());
    }

    @Test
    void anUnknownShapePointsAtTheShapeFieldNotTheSlot() {
        CompoundTag tag = tagOf(packed());
        VolumeNbt.VolumeDataException e = assertThrows(VolumeNbt.VolumeDataException.class,
                () -> VolumeNbt.read(tag, id -> null, 16, new ArrayList<>()));
        assertEquals("/Slots/0/S", e.pointer());
        assertTrue(e.getMessage().contains("corpunk:bar"), e.getMessage());
    }

    @Test
    void aForbiddenOrientationIsRejectedRatherThanSnapped() {
        VolumeNbt.Snapshot snapshot = placed(LOCKED, new Voxel(1, 1, 1), 3);
        VolumeNbt.VolumeDataException e = assertThrows(VolumeNbt.VolumeDataException.class,
                () -> read(tagOf(snapshot)));
        assertEquals("/Slots/0/O", e.pointer());
    }

    @Test
    void anOrientationIndexOutsideTheCubeIsReported() {
        CompoundTag tag = tagOf(packed());
        slots(tag).getCompound(0).putInt(VolumeNbt.F_ORIENTATION, 24);
        assertEquals("/Slots/0/O", assertThrows(VolumeNbt.VolumeDataException.class,
                () -> read(tag)).pointer());
    }

    @Test
    void aRevisionThatCannotDescribeItsOwnSlotsIsRejected() {
        CompoundTag tag = tagOf(packed());
        tag.putInt(VolumeNbt.F_REVISION, 1);
        assertEquals("/R", assertThrows(VolumeNbt.VolumeDataException.class, () -> read(tag)).pointer());
    }

    @Test
    void anEdgeOverTheConfiguredMaximumIsRejectedNotTruncated() {
        CompoundTag tag = tagOf(packed());
        tag.putShort(VolumeNbt.F_WIDTH, (short) 20);
        VolumeNbt.VolumeDataException e = assertThrows(VolumeNbt.VolumeDataException.class, () -> read(tag));
        assertEquals("/W", e.pointer());
        assertTrue(e.getMessage().contains("16"), e.getMessage());
    }

    @Test
    void aPlacementThatFallsOutsideTheGridBlamesItsSlot() {
        CompoundTag tag = tagOf(packed());
        slots(tag).getCompound(0).putIntArray(VolumeNbt.F_POSITION, new int[]{99, 0, 0});
        VolumeNbt.VolumeDataException e = assertThrows(VolumeNbt.VolumeDataException.class, () -> read(tag));
        assertEquals("/Slots/0/P", e.pointer());
        assertTrue(e.getMessage().contains("slot 0"), e.getMessage());
    }

    @Test
    void twoSlotsOnTheSameCellAreAFileProblemNotAJigsawWin() {
        VolumeNbt.Snapshot single = placed(CAP, Voxel.ZERO, 0);
        CompoundTag tag = tagOf(single);
        // Same cell, different limb: the uuid has to change or the grid rejects the duplicate key first.
        CompoundTag dupe = (CompoundTag) slots(tag).getCompound(0).copy();
        dupe.putString(LimbNbt.KEY_ID, limb("corpunk:cap", "second").id().toString());
        slots(tag).add(dupe);
        tag.putInt(VolumeNbt.F_REVISION, single.grid().revision() + 1);
        VolumeNbt.VolumeDataException e = assertThrows(VolumeNbt.VolumeDataException.class, () -> read(tag));
        assertEquals("/Slots/1/P", e.pointer());
        assertTrue(e.getMessage().contains("occupied"), e.getMessage());
    }

    @Test
    void aFormatNewerThanThisBuildRefusesToGuess() {
        CompoundTag tag = tagOf(packed());
        tag.putInt(VolumeNbt.F_VERSION, 99);
        VolumeNbt.VolumeDataException e = assertThrows(VolumeNbt.VolumeDataException.class, () -> read(tag));
        assertEquals("/V", e.pointer());
        assertTrue(e.getMessage().contains("newer"), e.getMessage());
    }

    @Test
    void aSlotListThatIsAbsentIsNotTheSameAsAnEmptyBag() {
        CompoundTag tag = tagOf(packed());
        tag.remove(VolumeNbt.F_SLOTS);
        assertEquals("/Slots", assertThrows(VolumeNbt.VolumeDataException.class, () -> read(tag)).pointer());
    }

    @Test
    void aLegacyTagWithoutVersionOrBitsetReadsAndWarns() {
        CompoundTag tag = tagOf(packed());
        tag.remove(VolumeNbt.F_VERSION);
        tag.remove(VolumeNbt.F_OCCUPANCY);
        List<ValidationIssue> issues = new ArrayList<>();
        VolumeNbt.Snapshot restored = read(tag, issues);
        assertEquals(3, restored.entries().size());
        assertEquals(List.of("N0002", "N0003"), issues.stream().map(ValidationIssue::code).toList());
        assertEquals(tag.getInt(VolumeNbt.F_REVISION), restored.grid().revision());
    }

    @Test
    void everyProblemCarriesAChatVisibleCodeAndPointer() {
        CompoundTag tag = tagOf(packed());
        tag.remove(VolumeNbt.F_SLOTS);
        VolumeNbt.VolumeDataException e = assertThrows(VolumeNbt.VolumeDataException.class, () -> read(tag));
        ValidationIssue issue = e.asIssue("corpunk:specimen_bag");
        assertEquals("N0001", issue.code());
        assertEquals("/Slots", issue.pointer());
        assertTrue(issue.formatted().startsWith("[CORPUNK-N0001] corpunk:specimen_bag @ /Slots"),
                issue.formatted());
        assertTrue(issue.blocks());
    }

    @Test
    void anEmptyBagIsRepresentableAndReadsBackEmpty() {
        CompoundTag tag = tagOf(new VolumeNbt.Snapshot(new VolumeGrid(2, 2, 2), List.of(), List.of()));
        List<ValidationIssue> issues = new ArrayList<>();
        VolumeNbt.Snapshot restored = read(tag, issues);
        assertTrue(issues.isEmpty(), issues::toString);
        assertEquals(0, restored.entries().size());
        assertEquals(0, restored.loose().size());
        assertEquals(0, restored.grid().revision());
        assertArrayEquals(new int[]{0}, restored.grid().occupancyBits());
    }

    private static VolumeNbt.Snapshot placed(LimbShape shape, Voxel at, int orientationIndex) {
        VolumeNbt.Entry e = entry(shape, "only", at, Orientation.byIndex(orientationIndex));
        VolumeGrid grid = new VolumeGrid(4, 6, 4);
        grid.place(shape, e.limb().id().toString(), at, Orientation.byIndex(orientationIndex));
        return new VolumeNbt.Snapshot(grid, List.of(e), List.of());
    }

    private static ListTag slots(CompoundTag tag) {
        return tag.getList(VolumeNbt.F_SLOTS, Tag.TAG_COMPOUND);
    }
}

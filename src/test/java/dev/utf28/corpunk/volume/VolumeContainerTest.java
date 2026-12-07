package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Orientation;
import dev.utf28.corpunk.core.volume.Placement;
import dev.utf28.corpunk.core.volume.PlacementStatus;
import dev.utf28.corpunk.core.volume.RotationAxis;
import dev.utf28.corpunk.core.volume.Voxel;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static dev.utf28.corpunk.util.NbtAssert.assertSameDocument;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The container and item-store half of "存盘退出重进网格不变". VolumeNbtTest pins the document; this
 * pins the state machine around it: which calls dirty the container, which calls the store is allowed
 * to write, and that a document nobody can rebuild still shows its contents instead of taking an
 * exception through the inventory.
 *
 * <p>Everything here runs on a plain {@link CompoundTag}. The {@code ItemStack} wrappers in
 * {@link StackVolumeStore} and {@link VolumeCaps} are one line of tag plumbing each and are checked
 * in-game (layer L3), because constructing a stack needs bootstrapped registries.
 */
class VolumeContainerTest {

    private static final LimbShape BAR = LimbShape.of("corpunk:bar",
            Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0), new Voxel(2, 0, 0)), Voxel.ZERO, List.of());
    private static final LimbShape CAP = LimbShape.of("corpunk:cap", Set.of(Voxel.ZERO), Voxel.ZERO,
            List.of());
    private static final Map<String, LimbShape> SHAPES = Map.of("corpunk:bar", BAR, "corpunk:cap", CAP);

    private static LimbInstance limb(String shapeId, String salt) {
        UUID id = LimbInstance.deterministicId("container", List.of(shapeId, salt));
        return new LimbInstance(id, LimbId.parse(shapeId), shapeId,
                LimbAttributes.of(Map.of("corpunk:mass", 1.5)), 0.9, Origin.unknown(), 42L,
                Set.of("corpunk:limb"));
    }

    private static VolumeContainer bag() {
        return VolumeContainer.fresh(4, 6, 4, SHAPES::get);
    }

    private static VolumeContainer readRoot(CompoundTag root, int maxEdge) {
        return StackVolumeStore.readRoot(root, SHAPES::get, 4, 6, 4, maxEdge);
    }

    @Test
    void aFreshBagHasTheRequestedGridAndNoLimbs() {
        VolumeContainer container = bag();
        assertEquals(4, container.grid().width());
        assertEquals(6, container.grid().height());
        assertEquals(4, container.grid().depth());
        assertEquals(0, container.grid().occupiedCells());
        assertTrue(container.limbs().isEmpty());
        assertTrue(container.loose().isEmpty());
        assertFalse(container.isDirty());
        assertFalse(container.isReadOnly());
        assertEquals(VolumeNbt.KEY, container.storageKey());
    }

    @Test
    void anAcceptedPlacementDirtiesTheContainerAndHoldsTheLimb() {
        VolumeContainer container = bag();
        LimbInstance arm = limb("corpunk:bar", "a");
        assertTrue(container.place(arm, Voxel.ZERO, Orientation.IDENTITY));

        assertTrue(container.isDirty());
        assertEquals(3, container.grid().occupiedCells());
        assertEquals(List.of(arm), container.placed());
        Placement placement = container.placementOf(arm.id().toString());
        assertNotNull(placement);
        assertEquals(Voxel.ZERO, placement.origin());
        assertEquals(arm.id().toString(), placement.key());
        // The limb is reachable by uuid string, which is the same key the grid uses.
        assertEquals(arm, container.limbs().get(arm.id().toString()));
    }

    @Test
    void aRejectedEditChangesNeitherOccupancyNorRevision() {
        VolumeContainer container = bag();
        assertTrue(container.place(limb("corpunk:bar", "a"), Voxel.ZERO, Orientation.IDENTITY));
        container.markClean();
        int revision = container.grid().revision();

        LimbInstance clash = limb("corpunk:bar", "b");
        assertFalse(container.place(clash, Voxel.ZERO, Orientation.IDENTITY));
        assertFalse(container.place(clash, new Voxel(2, 0, 0), Orientation.IDENTITY));

        assertFalse(container.isDirty(), "a refused edit must not touch the save");
        assertEquals(revision, container.grid().revision());
        assertEquals(3, container.grid().occupiedCells());
        assertFalse(container.limbs().containsKey(clash.id().toString()));
    }

    @Test
    void anUnknownShapeIsRefusedRatherThanTreatedAsEmptySpace() {
        VolumeContainer container = VolumeContainer.fresh(4, 6, 4, id -> null);
        LimbInstance orphan = limb("corpunk:gone", "a");
        PlacementStatus status = container.check(null, Voxel.ZERO, Orientation.IDENTITY, null).status();
        assertEquals(PlacementStatus.UNKNOWN_SHAPE, status);
        assertFalse(container.place(orphan, Voxel.ZERO, Orientation.IDENTITY));
        assertFalse(container.isDirty());
    }

    @Test
    void removingUnplacesTheLimbIntoLooseInsteadOfDeletingIt() {
        VolumeContainer container = bag();
        LimbInstance arm = limb("corpunk:bar", "a");
        container.place(arm, Voxel.ZERO, Orientation.IDENTITY);

        assertTrue(container.remove(arm.id().toString()));
        assertEquals(0, container.grid().occupiedCells());
        assertTrue(container.grid().placements().isEmpty());
        assertEquals(List.of(arm), container.loose());
        assertTrue(container.placed().isEmpty());
        // Still listed: taking an arm out of the grid is not the same act as throwing it away.
        assertTrue(container.limbs().containsKey(arm.id().toString()));
        assertFalse(container.remove(arm.id().toString()), "it is no longer placed");
    }

    @Test
    void placingALooseLimbTakesItOutOfLoose() {
        VolumeContainer container = bag();
        LimbInstance cap = limb("corpunk:cap", "a");
        assertTrue(container.addLoose(cap));
        assertEquals(1, container.loose().size());

        assertTrue(container.place(cap, new Voxel(3, 5, 3), Orientation.IDENTITY));
        assertTrue(container.loose().isEmpty());
        assertEquals(List.of(cap), container.placed());
        assertFalse(container.addLoose(cap), "the same uuid cannot be carried twice");
    }

    @Test
    void takeLooseDiscardsTheLimbAndItsConnectorNote() {
        VolumeContainer container = bag();
        LimbInstance arm = limb("corpunk:bar", "a");
        container.place(arm, Voxel.ZERO, Orientation.IDENTITY);
        container.remove(arm.id().toString());
        assertTrue(container.takeLoose(arm.id()));
        assertTrue(container.limbs().isEmpty());
        assertFalse(container.takeLoose(arm.id()));
        assertFalse(container.takeLoose(UUID.randomUUID()));
    }

    @Test
    void rotateTurnsAboutOneAxisAndKeepsTheOrigin() {
        VolumeContainer container = bag();
        LimbInstance arm = limb("corpunk:bar", "a");
        Voxel at = new Voxel(0, 3, 0);
        container.place(arm, at, Orientation.IDENTITY);
        container.markClean();
        int revision = container.grid().revision();

        assertTrue(container.rotate(arm.id().toString(), RotationAxis.Z.ordinal()));
        Placement after = container.placementOf(arm.id().toString());
        assertEquals(at, after.origin(), "a rotate in place must not slide the limb");
        assertEquals(Orientation.IDENTITY.rotate(RotationAxis.Z, 1).index(), after.orientation().index());
        assertEquals(3, container.grid().occupiedCells());
        assertTrue(container.isDirty());
        assertTrue(container.grid().revision() > revision);
    }

    @Test
    void rotateIsRefusedWhenTheTurnWouldLeaveTheGrid() {
        VolumeContainer container = VolumeContainer.fresh(4, 2, 2, SHAPES::get);
        LimbInstance arm = limb("corpunk:bar", "a");
        assertTrue(container.place(arm, new Voxel(1, 0, 0), Orientation.IDENTITY));
        int revision = container.grid().revision();

        assertFalse(container.rotate(arm.id().toString(), RotationAxis.Z.ordinal()));
        assertFalse(container.rotate(arm.id().toString(), 99));
        assertFalse(container.rotate(UUID.randomUUID().toString(), 0));
        assertEquals(Orientation.IDENTITY.index(),
                container.placementOf(arm.id().toString()).orientation().index());
        assertEquals(revision, container.grid().revision());
    }

    @Test
    void theStoreRoundTripsLimbsPlacementsRevisionAndLooseList() {
        VolumeContainer container = bag();
        LimbInstance arm = limb("corpunk:bar", "a");
        LimbInstance other = limb("corpunk:bar", "b");
        LimbInstance spare = limb("corpunk:cap", "c");
        container.place(arm, Voxel.ZERO, Orientation.byIndex(7));
        container.place(other, new Voxel(0, 3, 2), Orientation.IDENTITY);
        container.addLoose(spare);
        container.setConnectors(arm.id().toString(), List.of("shoulder_l", "elbow_l"));

        CompoundTag root = new CompoundTag();
        StackVolumeStore.writeRoot(root, container);
        assertFalse(container.isDirty(), "a write is the end of the dirty cycle");

        CompoundTag written = root.getCompound(VolumeNbt.KEY);
        VolumeContainer restored = readRoot(root, 16);
        assertFalse(restored.isReadOnly());
        assertEquals(container.grid().revision(), restored.grid().revision());
        assertEquals(List.of(arm.id(), other.id()), restored.placed().stream().map(LimbInstance::id).toList());
        assertEquals(List.of(spare.id()), restored.loose().stream().map(LimbInstance::id).toList());
        assertEquals(container.placementOf(arm.id().toString()).orientation().index(),
                restored.placementOf(arm.id().toString()).orientation().index());
        assertEquals(List.of("shoulder_l", "elbow_l"), restored.connectorsOf(arm.id().toString()));
        // Re-writing what was just read must produce the same document, which is the in-game claim:
        // log out, log in, and the save does not drift.
        assertSameDocument(written, restored.toTag(), "restored tag drifted");

        // The grid survives a second generation too, so a chain of relogs cannot erode it.
        CompoundTag again = new CompoundTag();
        StackVolumeStore.writeRoot(again, restored);
        assertSameDocument(written, again.getCompound(VolumeNbt.KEY), "second relog drifted");
    }

    @Test
    void readingAnUntouchedBagDoesNotWriteAnything() {
        CompoundTag root = new CompoundTag();
        VolumeContainer container = readRoot(root, 16);
        assertFalse(root.contains(VolumeNbt.KEY), "looking at a bag must not dirty it");
        assertFalse(container.isReadOnly());
        assertEquals(4 * 6 * 4, container.grid().freeCells());
    }

    @Test
    void aVolumeTagOfTheWrongTypeBecomesReadOnlyNotACrash() {
        CompoundTag root = new CompoundTag();
        root.putString(VolumeNbt.KEY, "someone wrote this by hand");
        VolumeContainer container = readRoot(root, 16);

        assertTrue(container.isReadOnly());
        assertNotNull(container.rejectReason());
        assertEquals("N0001", container.rejectReason().code());
        assertEquals(PlacementStatus.NOT_PERMITTED,
                container.check(CAP, Voxel.ZERO, Orientation.IDENTITY, null).status());
        assertFalse(container.place(limb("corpunk:cap", "a"), Voxel.ZERO, Orientation.IDENTITY));
        assertFalse(container.addLoose(limb("corpunk:cap", "b")));
        assertFalse(container.remove("anything"));
        assertFalse(container.isDirty());
        // check() answers too, because the GUI paints the ghost box before any edit is attempted.
        assertFalse(container.check(CAP, Voxel.ZERO, Orientation.IDENTITY, null).allowed());
    }

    @Test
    void aBitsetThatDisagreesWithTheSlotsIsReadOnlyAndNamesTheField() {
        VolumeContainer container = bag();
        LimbInstance arm = limb("corpunk:bar", "a");
        container.place(arm, Voxel.ZERO, Orientation.IDENTITY);
        CompoundTag root = new CompoundTag();
        StackVolumeStore.writeRoot(root, container);

        CompoundTag volume = root.getCompound(VolumeNbt.KEY);
        int[] bits = volume.getIntArray(VolumeNbt.F_OCCUPANCY);
        bits[0] ^= 1 << 31;
        volume.putIntArray(VolumeNbt.F_OCCUPANCY, bits);

        VolumeContainer rejected = readRoot(root, 16);
        assertTrue(rejected.isReadOnly());
        assertEquals("/" + VolumeNbt.F_OCCUPANCY, rejected.issues().get(0).pointer());
        // Read-only means "show it, repair it by hand": saving the refused container must not collapse
        // the document into the empty 1x1x1 grid the rejection built.
        CompoundTag before = root.getCompound(VolumeNbt.KEY).copy();
        StackVolumeStore.writeRoot(root, rejected);
        assertSameDocument(before, root.getCompound(VolumeNbt.KEY),
                "a refused container overwrote the document it could not rebuild");
    }

    @Test
    void aShrunkEdgeLimitMakesAnOlderBiggerBagReadOnly() {
        VolumeContainer container = bag();
        container.place(limb("corpunk:bar", "a"), Voxel.ZERO, Orientation.IDENTITY);
        CompoundTag root = new CompoundTag();
        StackVolumeStore.writeRoot(root, container);

        VolumeContainer clamped = readRoot(root, 3);
        assertTrue(clamped.isReadOnly());
        assertEquals("/" + VolumeNbt.F_WIDTH, clamped.issues().get(0).pointer());
        assertTrue(clamped.issues().get(0).message().contains("maximum 3"));
    }

    @Test
    void connectorNotesOnlyExistForPlacedLimbs() {
        VolumeContainer container = bag();
        LimbInstance cap = limb("corpunk:cap", "a");
        container.addLoose(cap);
        container.markClean();
        container.setConnectors(cap.id().toString(), List.of("wrist"));
        assertTrue(container.connectorsOf(cap.id().toString()).isEmpty(), "not in the grid yet");
        assertFalse(container.isDirty());

        container.place(cap, new Voxel(3, 5, 3), Orientation.IDENTITY);
        container.setConnectors(cap.id().toString(), List.of("wrist"));
        assertEquals(List.of("wrist"), container.connectorsOf(cap.id().toString()));
        assertTrue(container.isDirty());
    }
}

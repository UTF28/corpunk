package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.core.volume.CellTrait;
import dev.utf28.corpunk.core.volume.CellTraitMap;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Orientation;
import dev.utf28.corpunk.core.volume.PlacementStatus;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The container half of traits: which edits the host refuses, which ones it still allows, and the
 * fact that none of it reaches the save.
 *
 * <p>The rules pinned here are the ones a player would notice being wrong. A hand edit may only land
 * in the editable half; a repack may use the whole volume; taking a limb out is never gated; and a
 * bag saved before traits existed must load, keep its limbs and write back byte-identical.
 */
class VolumeContainerTraitsTest {

    private static final LimbShape BAR = LimbShape.of("corpunk:bar",
            Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0), new Voxel(2, 0, 0)), Voxel.ZERO, List.of());
    private static final LimbShape POST = LimbShape.of("corpunk:post",
            Set.of(new Voxel(0, 0, 0), new Voxel(0, 1, 0), new Voxel(0, 2, 0)), Voxel.ZERO, List.of());
    private static final LimbShape CAP = LimbShape.of("corpunk:cap", Set.of(Voxel.ZERO), Voxel.ZERO,
            List.of());
    private static final Map<String, LimbShape> SHAPES = Map.of("corpunk:bar", BAR, "corpunk:post", POST,
            "corpunk:cap", CAP);

    private static LimbInstance limb(String shapeId, String salt) {
        UUID id = LimbInstance.deterministicId("traits", List.of(shapeId, salt));
        return new LimbInstance(id, LimbId.parse(shapeId), shapeId,
                LimbAttributes.of(Map.of("corpunk:mass", 1.5)), 0.9, Origin.unknown(), 42L,
                Set.of("corpunk:limb"));
    }

    private static VolumeContainer bag(CellTraitMap traits) {
        VolumeContainer container = VolumeContainer.fresh(4, 6, 4, SHAPES::get);
        traits.applyTo(container.grid());
        return container;
    }

    private static VolumeContainer bag() {
        return bag(TraitMaps.specimenBag());
    }

    @Test
    void aHandEditMayOnlyLandInTheEditableHalf() {
        VolumeContainer container = bag();
        assertTrue(container.place(limb("corpunk:bar", "a"), new Voxel(0, 3, 0), Orientation.IDENTITY));
        assertFalse(container.place(limb("corpunk:bar", "b"), new Voxel(0, 2, 0), Orientation.IDENTITY));
        assertEquals(PlacementStatus.CELL_FORBIDDEN,
                container.check(BAR, new Voxel(0, 2, 0), Orientation.IDENTITY, null, CellTrait.EDITABLE)
                        .status());
        assertEquals(3, container.grid().occupiedCells(), "a refused placement must leave no cells behind");
    }

    @Test
    void aLimbStraddlingTheSplitIsRefusedWhole() {
        VolumeContainer container = bag();
        // Cells y=2..4: the gate is per cell, so one storage-only cell refuses the whole limb.
        assertFalse(container.place(limb("corpunk:post", "a"), new Voxel(0, 2, 0), Orientation.IDENTITY));
        assertEquals(0, container.grid().occupiedCells());
        assertTrue(container.place(limb("corpunk:post", "b"), new Voxel(0, 3, 0), Orientation.IDENTITY));
    }

    @Test
    void movingIntoTheStorageHalfIsRefusedAndTheLimbStaysWhereItWas() {
        VolumeContainer container = bag();
        LimbInstance arm = limb("corpunk:bar", "a");
        assertTrue(container.place(arm, new Voxel(0, 3, 0), Orientation.IDENTITY));

        assertFalse(container.move(arm.id().toString(), new Voxel(0, 0, 0), Orientation.IDENTITY));
        assertEquals(new Voxel(0, 3, 0), container.placementOf(arm.id().toString()).origin());
        assertTrue(container.move(arm.id().toString(), new Voxel(0, 4, 0), Orientation.IDENTITY));
    }

    @Test
    void rotatingInPlaceIsStillAllowedInsideTheEditableHalf() {
        VolumeContainer container = bag();
        LimbInstance arm = limb("corpunk:bar", "a");
        assertTrue(container.place(arm, new Voxel(0, 3, 0), Orientation.IDENTITY));
        assertTrue(container.rotate(arm.id().toString(), 1));
        assertEquals(1, container.placed().size());
    }

    /** The one edit traits must never block: a limb in the storage half can still be taken out. */
    @Test
    void takingALimbOutIsNeverGatedByTraits() {
        VolumeContainer container = bag(CellTraitMap.of(4, 6, 4, CellTrait.STORABLE));
        LimbInstance arm = limb("corpunk:bar", "a");
        assertTrue(container.place(arm, Voxel.ZERO, Orientation.IDENTITY, CellTrait.STORABLE));

        assertFalse(container.move(arm.id().toString(), new Voxel(0, 0, 1), Orientation.IDENTITY),
                "a storage-only host refuses hand edits");
        assertFalse(container.rotate(arm.id().toString(), 1));

        assertTrue(container.remove(arm.id().toString()));
        assertEquals(List.of(arm), container.loose());
        assertEquals(0, container.grid().occupiedCells());
    }

    @Test
    void aRepackMayUseTheStorageHalfThePlayerMayNotEdit() {
        VolumeContainer container = bag();
        for (String salt : List.of("a", "b", "c", "d", "e", "f", "g", "h")) {
            container.addLoose(limb("corpunk:bar", salt));
        }

        VolumeAutoPack.Result result = VolumeAutoPack.pack(container);

        assertTrue(result.complete(), "incomplete: " + result.incomplete());
        assertEquals(0, container.loose().size());
        assertEquals(24, container.grid().occupiedCells());
        boolean usedStorageHalf = container.grid().placements().values().stream()
                .anyMatch(p -> p.origin().y() < 3);
        assertTrue(usedStorageHalf, "a repack that avoided the storage half would waste half the bag");
    }

    @Test
    void aRepackStillRefusesACellThatStoresNothing() {
        VolumeContainer container = bag(CellTraitMap.of(4, 6, 4, CellTrait.NONE));
        container.addLoose(limb("corpunk:bar", "a"));

        VolumeAutoPack.Result result = VolumeAutoPack.pack(container);

        assertTrue(result.nothingHappened());
        assertEquals(List.of("corpunk:bar"), result.incomplete());
        assertEquals(1, container.loose().size());
    }

    @Test
    void traitsNeverReachTheSave() {
        VolumeContainer container = bag();
        LimbInstance arm = limb("corpunk:bar", "a");
        assertTrue(container.place(arm, new Voxel(0, 3, 0), Orientation.IDENTITY));

        CompoundTag root = new CompoundTag();
        StackVolumeStore.writeRoot(root, container);
        CompoundTag written = root.getCompound(VolumeNbt.KEY);
        assertFalse(written.contains("Tr"), "a trait map is derived from the host, so it is never stored");

        VolumeContainer restored = StackVolumeStore.readRoot(root, SHAPES::get, 4, 6, 4, 16,
                TraitMaps.specimenBag());
        assertEquals(CellTrait.EDITABLE | CellTrait.STORABLE, restored.grid().traitsAt(0, 3, 0));
        assertEquals(CellTrait.STORABLE, restored.grid().traitsAt(0, 0, 0));

        CompoundTag again = new CompoundTag();
        StackVolumeStore.writeRoot(again, restored);
        assertSameDocument(written, again.getCompound(VolumeNbt.KEY),
                "re-deriving traits on load must not make the save drift");
    }

    /** A bag written before traits existed has limbs where a hand edit may no longer put one. */
    @Test
    void aSaveThatAlreadySitsInTheStorageHalfStillLoadsAndWritesBackUnchanged() {
        VolumeContainer legacy = VolumeContainer.fresh(4, 6, 4, SHAPES::get);
        LimbInstance arm = limb("corpunk:bar", "a");
        assertTrue(legacy.place(arm, Voxel.ZERO, Orientation.IDENTITY));
        CompoundTag root = new CompoundTag();
        StackVolumeStore.writeRoot(root, legacy);
        CompoundTag written = root.getCompound(VolumeNbt.KEY);

        VolumeContainer loaded = StackVolumeStore.readRoot(root, SHAPES::get, 4, 6, 4, 16,
                TraitMaps.specimenBag());
        assertFalse(loaded.isReadOnly());
        assertEquals(1, loaded.placed().size(), "loading is not an edit, so traits must not refuse it");
        assertEquals(CellTrait.STORABLE, loaded.grid().traitsAt(0, 0, 0));

        assertFalse(loaded.move(arm.id().toString(), new Voxel(0, 0, 1), Orientation.IDENTITY),
                "the limb is in the storage half, so a hand move is refused");
        CompoundTag again = new CompoundTag();
        StackVolumeStore.writeRoot(again, loaded);
        assertSameDocument(written, again.getCompound(VolumeNbt.KEY),
                "a refused edit must not rewrite the document");
    }

    @Test
    void aContainerWithoutATraitMapKeepsTheOldBehaviour() {
        VolumeContainer container = VolumeContainer.fresh(4, 6, 4, SHAPES::get);
        assertEquals(CellTrait.DEFAULT, container.grid().traitsAt(0, 0, 0));
        assertTrue(container.place(limb("corpunk:bar", "a"), Voxel.ZERO, Orientation.IDENTITY));
        assertTrue(container.place(limb("corpunk:bar", "b"), new Voxel(0, 1, 0), Orientation.IDENTITY));

        VolumeContainer stored = StackVolumeStore.readRoot(new CompoundTag(), SHAPES::get, 4, 6, 4, 16);
        assertEquals(CellTrait.DEFAULT, stored.grid().traitsAt(0, 0, 0),
                "the overload without a trait map must not silently inherit the bag's split");
    }

    /** A refused document loads into a 1x1x1 grid; the trait map has to survive that. */
    @Test
    void aRejectedDocumentStaysReadOnlyWithATraitMapApplied() {
        CompoundTag root = new CompoundTag();
        root.putString(VolumeNbt.KEY, "someone wrote this by hand");

        VolumeContainer rejected = StackVolumeStore.readRoot(root, SHAPES::get, 4, 6, 4, 16,
                TraitMaps.specimenBag());

        assertTrue(rejected.isReadOnly());
        assertEquals(PlacementStatus.NOT_PERMITTED,
                rejected.check(CAP, Voxel.ZERO, Orientation.IDENTITY, null, CellTrait.EDITABLE).status());
        assertFalse(rejected.place(limb("corpunk:cap", "a"), Voxel.ZERO, Orientation.IDENTITY));
    }

    @Test
    void anAppliedTraitMapIsNotAnEdit() {
        VolumeContainer container = bag();
        assertFalse(container.isDirty(), "looking at a bag must not dirty it");
        assertEquals(0, container.grid().revision());
    }
}

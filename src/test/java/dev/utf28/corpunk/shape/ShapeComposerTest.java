package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.limb.LimbGeneration;
import dev.utf28.corpunk.core.volume.BusKind;
import dev.utf28.corpunk.core.volume.ConnectorCell;
import dev.utf28.corpunk.core.volume.LimbModification;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.PinKind;
import dev.utf28.corpunk.core.volume.Precision;
import dev.utf28.corpunk.core.volume.UnitShape;
import dev.utf28.corpunk.core.volume.Voxel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Preset plus delta, which is the whole generated-limb model in one class.
 *
 * <p>The claims worth pinning are the ones a player would notice: an untouched limb is still the preset it
 * always was, a wounded one loses exactly the cells that were named, a pin standing on removed tissue goes
 * with it, and two limbs that took the same damage resolve to the same shape rather than two copies.
 */
class ShapeComposerTest {

    private static final UUID SNAPSHOT = UUID.fromString("00000000-0000-0000-0000-0000000000a1");

    private static final LimbShape POST = LimbShape.of("corpunk:post",
            Set.of(new Voxel(0, 0, 0), new Voxel(0, 1, 0), new Voxel(0, 2, 0), new Voxel(0, 3, 0)),
            new Voxel(0, 3, 0), List.of(
                    new ConnectorCell("root", new Voxel(0, 3, 0), new Voxel(0, 1, 0), BusKind.STRUCTURE,
                            PinKind.FEMALE, "corpunk:standard-8", 1, Set.of()),
                    new ConnectorCell("tip", new Voxel(0, 0, 0), new Voxel(0, -1, 0), BusKind.NERVE,
                            PinKind.MALE, "corpunk:standard-8", 1, Set.of())));

    private static LimbModification missing(int... packed) {
        return new LimbModification(LimbModification.Kind.MISSING, Precision.CUBE, packed, 0L);
    }

    private static LimbGeneration level1(LimbModification... modifications) {
        return LimbGeneration.level1(List.of(modifications), SNAPSHOT);
    }

    @Test
    void anUnidentifiedLimbIsStillItsPreset() {
        assertSame(POST, ShapeComposer.compose(POST, LimbGeneration.UNIDENTIFIED));
        assertSame(POST, ShapeComposer.compose(POST, null));
        assertEquals("corpunk:post", ShapeComposer.derivedId("corpunk:post", LimbGeneration.UNIDENTIFIED));
    }

    @Test
    void anIdentifiedLimbLosesExactlyTheCellsThatWereNamed() {
        LimbShape derived = ShapeComposer.compose(POST, level1(missing(LimbModification.pack(0, 1, 0))));

        assertEquals(Set.of(new Voxel(0, 0, 0), new Voxel(0, 2, 0), new Voxel(0, 3, 0)), derived.cells());
        assertEquals(3, derived.cellCount());
    }

    @Test
    void theDerivedIdIsThePresetIdPlusTheDeltaDigest() {
        LimbGeneration generation = level1(missing(LimbModification.pack(0, 1, 0)));

        LimbShape derived = ShapeComposer.compose(POST, generation);

        assertEquals("corpunk:post#" + generation.deltaDigest(), derived.id());
        assertTrue(derived.id().contains(ShapeComposer.DERIVED_SEPARATOR));
    }

    /** A pin standing on removed tissue has no mating cell, so it must not survive the cut. */
    @Test
    void aConnectorOnARemovedCellGoesWithIt() {
        LimbShape derived = ShapeComposer.compose(POST, level1(missing(LimbModification.pack(0, 0, 0))));

        assertEquals(List.of("root"), derived.connectors().stream().map(ConnectorCell::id).toList());
    }

    @Test
    void aLimbWithEveryCellRemovedHasNoShape() {
        LimbShape derived = ShapeComposer.compose(POST, level1(
                missing(LimbModification.pack(0, 0, 0), LimbModification.pack(0, 1, 0)),
                missing(LimbModification.pack(0, 2, 0), LimbModification.pack(0, 3, 0))));

        assertNull(derived, "nothing left to place is a fact the caller has to see");
    }

    @Test
    void theSameDamageDerivesTheSameShape() {
        LimbShape first = ShapeComposer.compose(POST, level1(missing(LimbModification.pack(0, 1, 0))));
        LimbShape second = ShapeComposer.compose(POST, level1(missing(LimbModification.pack(0, 1, 0))));

        assertEquals(first.id(), second.id());
        assertEquals(first.digest(), second.digest());
    }

    /** Order between modifications matters, so two wounds applied in another order are another limb. */
    @Test
    void aDifferentDeltaDerivesADifferentShape() {
        LimbShape cut = ShapeComposer.compose(POST, level1(missing(LimbModification.pack(0, 1, 0))));
        LimbShape other = ShapeComposer.compose(POST, level1(missing(LimbModification.pack(0, 2, 0))));

        assertNotEquals(cut.id(), other.id());
        assertNotEquals(cut.digest(), other.digest());
    }

    @Test
    void everyKindRemovesWhatItNames() {
        for (LimbModification.Kind kind : LimbModification.Kind.values()) {
            LimbModification modification = new LimbModification(kind, Precision.CUBE,
                    new int[]{LimbModification.pack(0, 2, 0)}, 7L);
            LimbShape derived = ShapeComposer.compose(POST, LimbGeneration.level1(List.of(modification),
                    SNAPSHOT));
            assertEquals(3, derived.cellCount(), kind + " left a cell behind");
        }
    }

    @Test
    void aUnitThatLostAllItsCellsIsDroppedRatherThanLeftEmpty() {
        LimbShape withUnits = LimbShape.of("corpunk:post", POST.cells(), new Voxel(0, 3, 0), List.of(),
                LimbShape.DEFAULT_VOXELS_PER_BLOCK, Set.of(), List.of(
                        new UnitShape("upper", Set.of(new Voxel(0, 2, 0), new Voxel(0, 3, 0)), List.of()),
                        new UnitShape("lower", Set.of(new Voxel(0, 0, 0), new Voxel(0, 1, 0)), List.of())));

        LimbShape derived = ShapeComposer.compose(withUnits,
                level1(missing(LimbModification.pack(0, 0, 0), LimbModification.pack(0, 1, 0))));

        assertEquals(List.of("upper"), derived.units().stream().map(UnitShape::id).toList());
        // of() re-normalises, so the surviving pair sits at the origin again rather than at y=2.
        assertEquals(Set.of(new Voxel(0, 0, 0), new Voxel(0, 1, 0)), derived.units().get(0).cells());
    }

    /**
     * Level 2 describes detail inside a cube. Removing the cube would shrink a limb level 1 already
     * measured, and the snapshot level 2 reads would stop matching the limb it came from.
     */
    @Test
    void aPixelModificationDoesNotRemoveACube() {
        LimbModification pixel = new LimbModification(LimbModification.Kind.CUT, Precision.PIXEL,
                new int[]{LimbModification.pack(0, 1, 0)}, 0L);

        LimbShape derived = ShapeComposer.compose(POST, LimbGeneration.level2(List.of(pixel), SNAPSHOT));

        assertEquals(4, derived.cellCount(), "pixel detail lives inside a cube; the cube is still there");
        assertEquals(POST.digest(), derived.digest());
    }

    @Test
    void anUnknownPresetComposesToNothing() {
        assertNull(ShapeComposer.compose(null, level1(missing(LimbModification.pack(0, 1, 0)))));
    }
}

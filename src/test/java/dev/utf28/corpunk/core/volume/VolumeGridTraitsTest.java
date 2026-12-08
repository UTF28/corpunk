package dev.utf28.corpunk.core.volume;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VolumeGridTraitsTest {

    private static LimbShape bar() {
        return LimbShape.of("corpunk:bar",
                Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0), new Voxel(2, 0, 0)), Voxel.ZERO, List.of());
    }

    @Test
    void aFreshGridStartsAsAHostThatAllowsEverythingM1Needs() {
        VolumeGrid g = new VolumeGrid(4, 6, 4);
        assertEquals(CellTrait.DEFAULT, g.traitsAt(0, 0, 0));
        assertEquals(CellTrait.DEFAULT, g.traitsAt(g.capacity() - 1));
        assertEquals(CellTrait.DEFAULT, g.traitsAt(3, 5, 3));
    }

    @Test
    void readingOutsideTheGridIsNoneRatherThanAnIndexError() {
        VolumeGrid g = new VolumeGrid(2, 2, 2);
        assertEquals(CellTrait.NONE, g.traitsAt(-1, 0, 0));
        assertEquals(CellTrait.NONE, g.traitsAt(2, 0, 0));
        assertEquals(CellTrait.NONE, g.traitsAt(0, 0, 2));
        assertEquals(CellTrait.NONE, g.traitsAt(-1));
        assertEquals(CellTrait.NONE, g.traitsAt(g.capacity()));
    }

    @Test
    void traitsAreStoredPerCellAndDoNotBumpTheRevision() {
        VolumeGrid g = new VolumeGrid(2, 2, 1);
        int revision = g.revision();
        g.setTraits(1, 1, 0, CellTrait.STORABLE);
        assertEquals(CellTrait.STORABLE, g.traitsAt(1, 1, 0));
        assertEquals(CellTrait.DEFAULT, g.traitsAt(0, 0, 0));
        assertEquals(revision, g.revision(), "a trait map describes the host, not an edit");
        // Out of bounds is silently ignored: a trait map is derived, never player input.
        g.setTraits(9, 9, 9, CellTrait.NONE);
        assertEquals(CellTrait.DEFAULT, g.traitsAt(0, 0, 0));
    }

    @Test
    void traitWordsRoundTripAndRestorePadsRatherThanRejecting() {
        VolumeGrid g = new VolumeGrid(2, 2, 2);
        g.setTraits(0, 0, 0, CellTrait.STORABLE);
        g.setTraits(1, 1, 1, CellTrait.EDITABLE);
        int[] words = g.traitWords();
        assertEquals(g.capacity(), words.length);

        VolumeGrid restored = new VolumeGrid(2, 2, 2);
        restored.restoreTraits(words);
        assertArrayEquals(words, restored.traitWords());

        // A save written for a smaller grid must not be able to freeze a bigger one.
        VolumeGrid bigger = new VolumeGrid(4, 4, 4);
        bigger.fillTraits(CellTrait.NONE);
        bigger.restoreTraits(words);
        assertEquals(CellTrait.STORABLE, bigger.traitsAt(0, 0, 0));
        assertEquals(CellTrait.DEFAULT, bigger.traitsAt(3, 3, 3));

        bigger.fillTraits(CellTrait.NONE);
        bigger.restoreTraits(null);
        assertEquals(CellTrait.DEFAULT, bigger.traitsAt(0, 0, 0));
    }

    @Test
    void copyCarriesTraitsWithoutSharingThem() {
        VolumeGrid g = new VolumeGrid(2, 1, 1);
        g.setTraits(0, 0, 0, CellTrait.STORABLE);
        VolumeGrid c = g.copy();
        assertEquals(CellTrait.STORABLE, c.traitsAt(0, 0, 0));
        c.setTraits(0, 0, 0, CellTrait.NONE);
        assertEquals(CellTrait.STORABLE, g.traitsAt(0, 0, 0));
    }

    @Test
    void aMissingTraitRefusesAnOtherwiseLegalPlacement() {
        VolumeGrid g = new VolumeGrid(4, 1, 1);
        g.fillTraits(CellTrait.STORABLE);
        assertEquals(PlacementStatus.CELL_FORBIDDEN,
                g.check(bar(), new Voxel(0, 0, 0), Orientation.IDENTITY, null, CellTrait.EDITABLE).status());
        assertTrue(g.check(bar(), new Voxel(0, 0, 0), Orientation.IDENTITY, null, CellTrait.STORABLE).allowed());

        g.setTraits(0, 0, 0, CellTrait.EDITABLE | CellTrait.STORABLE);
        g.setTraits(1, 0, 0, CellTrait.EDITABLE | CellTrait.STORABLE);
        g.setTraits(2, 0, 0, CellTrait.EDITABLE | CellTrait.STORABLE);
        assertTrue(g.check(bar(), new Voxel(0, 0, 0), Orientation.IDENTITY, null, CellTrait.EDITABLE).allowed());

        // One missing cell in the middle is enough: the gate is per cell, not per shape.
        g.setTraits(1, 0, 0, CellTrait.STORABLE);
        assertEquals(PlacementStatus.CELL_FORBIDDEN,
                g.check(bar(), new Voxel(0, 0, 0), Orientation.IDENTITY, null, CellTrait.EDITABLE).status());
    }

    @Test
    void requiringNothingIsTheOldAnswerExactly() {
        VolumeGrid g = new VolumeGrid(4, 1, 1);
        g.fillTraits(CellTrait.NONE);
        PlacementCheck four = g.check(bar(), new Voxel(0, 0, 0), Orientation.IDENTITY, null);
        PlacementCheck five = g.check(bar(), new Voxel(0, 0, 0), Orientation.IDENTITY, null, CellTrait.NONE);
        assertTrue(four.allowed());
        assertEquals(four.status(), five.status());
        assertEquals(four.cells(), five.cells());
        assertEquals(four.freeCells(), five.freeCells());
    }

    @Test
    void theTraitGateNeverHidesAHarderFailure() {
        VolumeGrid g = new VolumeGrid(3, 1, 1);
        g.fillTraits(CellTrait.NONE);
        assertEquals(PlacementStatus.OUT_OF_BOUNDS,
                g.check(bar(), new Voxel(1, 0, 0), Orientation.IDENTITY, null, CellTrait.EDITABLE).status());

        // Room for a second bar, so the capacity short-circuit cannot answer before the overlap does.
        VolumeGrid taken = new VolumeGrid(6, 1, 1);
        taken.fillTraits(CellTrait.NONE);
        taken.place(bar(), "a", new Voxel(0, 0, 0), Orientation.IDENTITY);
        PlacementCheck clash = taken.check(bar(), new Voxel(0, 0, 0), Orientation.IDENTITY, null,
                CellTrait.EDITABLE);
        assertEquals(PlacementStatus.OVERLAP, clash.status());
        assertEquals(Set.of("a"), clash.conflicts());
    }

    @Test
    void aLimbMovingOverItsOwnCellsStillNeedsTheTrait() {
        VolumeGrid g = new VolumeGrid(4, 1, 1);
        g.fillTraits(CellTrait.EDITABLE);
        g.place(bar(), "a", new Voxel(0, 0, 0), Orientation.IDENTITY);
        assertTrue(g.check(bar(), new Voxel(1, 0, 0), Orientation.IDENTITY, "a", CellTrait.EDITABLE).allowed());

        g.fillTraits(CellTrait.STORABLE);
        assertEquals(PlacementStatus.CELL_FORBIDDEN,
                g.check(bar(), new Voxel(1, 0, 0), Orientation.IDENTITY, "a", CellTrait.EDITABLE).status());
    }
}

package dev.utf28.corpunk.core.volume;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VolumeGridPitchTest {

    private static LimbShape bar() {
        return LimbShape.of("corpunk:bar",
                Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0), new Voxel(2, 0, 0)), Voxel.ZERO, List.of());
    }

    private static LimbShape coarseBar() {
        return LimbShape.of("corpunk:coarse_bar",
                Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0), new Voxel(2, 0, 0)), Voxel.ZERO, List.of(),
                4, Set.of());
    }

    @Test
    void aFreshGridCutsAtTheSamePitchTheShapesAreAuthoredAt() {
        VolumeGrid g = new VolumeGrid(4, 6, 4);
        assertEquals(8, g.pitch());
        assertEquals(LimbShape.DEFAULT_VOXELS_PER_BLOCK, g.pitch());
        assertTrue(g.check(bar(), new Voxel(0, 0, 0), Orientation.IDENTITY, null).allowed());
    }

    @Test
    void aShapeAtAnotherPitchCanNeverBePlaced() {
        VolumeGrid g = new VolumeGrid(4, 6, 4);
        assertEquals(PlacementStatus.PITCH_MISMATCH,
                g.check(coarseBar(), new Voxel(0, 0, 0), Orientation.IDENTITY, null).status());
    }

    @Test
    void theMismatchIsAnsweredBeforeAnythingPositional() {
        // A coarse shape that is also out of bounds, overlapping and trait-forbidden must still report
        // the pitch, because every one of those other answers assumes the cells are the same size.
        VolumeGrid g = new VolumeGrid(4, 1, 1);
        g.fillTraits(CellTrait.NONE);
        g.place(bar(), "a", new Voxel(0, 0, 0), Orientation.IDENTITY);
        assertEquals(PlacementStatus.PITCH_MISMATCH,
                g.check(coarseBar(), new Voxel(3, 0, 0), Orientation.IDENTITY, null, CellTrait.EDITABLE).status());
    }

    @Test
    void aLockedGridStillSaysLockedFirst() {
        VolumeGrid g = new VolumeGrid(4, 1, 1);
        g.setLocked(true);
        assertEquals(PlacementStatus.GRID_LOCKED,
                g.check(coarseBar(), new Voxel(0, 0, 0), Orientation.IDENTITY, null).status());
    }

    @Test
    void pitchIsAPropertyOfTheHostAndSurvivesACopy() {
        VolumeGrid g = new VolumeGrid(4, 4, 4);
        g.setPitch(16);
        VolumeGrid c = g.copy();
        assertEquals(16, c.pitch());
        c.setPitch(8);
        assertEquals(16, g.pitch());
        assertEquals(PlacementStatus.PITCH_MISMATCH,
                g.check(bar(), new Voxel(0, 0, 0), Orientation.IDENTITY, null).status());
        assertTrue(c.check(bar(), new Voxel(0, 0, 0), Orientation.IDENTITY, null).allowed());
    }

    @Test
    void aGridCannotBeCutFinerThanOneVoxelPerBlock() {
        VolumeGrid g = new VolumeGrid(2, 2, 2);
        assertThrows(IllegalArgumentException.class, () -> g.setPitch(0));
        assertThrows(IllegalArgumentException.class, () -> g.setPitch(-8));
        assertEquals(8, g.pitch());
    }
}

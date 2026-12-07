package dev.utf28.corpunk.core.volume;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VolumeGridTest {

    private static LimbShape bar() {
        return LimbShape.of("corpunk:bar",
                Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0), new Voxel(2, 0, 0)), Voxel.ZERO, List.of());
    }

    @Test
    void canonicalIndexIsTheContractEverythingElseDependsOn() {
        VolumeGrid g = new VolumeGrid(4, 6, 3);
        assertEquals(0, g.index(0, 0, 0));
        assertEquals(1, g.index(1, 0, 0));
        assertEquals(4, g.index(0, 1, 0));
        assertEquals(24, g.index(0, 0, 1));
        assertEquals(25, g.index(1, 0, 1));
        int[] back = g.coord(g.index(3, 2, 1));
        assertEquals(3, back[0]);
        assertEquals(2, back[1]);
        assertEquals(1, back[2]);
        assertEquals(72, g.capacity());
    }

    @Test
    void outOfBoundsAndOverlapAreDistinguished() {
        VolumeGrid g = new VolumeGrid(3, 3, 3);
        LimbShape bar = bar();
        assertTrue(g.check(bar, new Voxel(0, 0, 0), Orientation.IDENTITY, null).allowed());
        assertEquals(PlacementStatus.OUT_OF_BOUNDS,
                g.check(bar, new Voxel(1, 0, 0), Orientation.IDENTITY, null).status());

        g.place(bar, "a", new Voxel(0, 0, 0), Orientation.IDENTITY);
        PlacementCheck overlap = g.check(bar, new Voxel(0, 0, 0), Orientation.IDENTITY, null);
        assertEquals(PlacementStatus.OVERLAP, overlap.status());
        assertEquals(Set.of("a"), overlap.conflicts());
        // Moving the same limb across its own cells is not an overlap with itself.
        assertTrue(g.check(bar, new Voxel(0, 0, 0), Orientation.IDENTITY, "a").allowed());
    }

    @Test
    void placementKeysTrackOccupancyAndRevision() {
        VolumeGrid g = new VolumeGrid(4, 1, 1);
        int start = g.revision();
        g.place(bar(), "a", new Voxel(0, 0, 0), Orientation.IDENTITY);
        assertEquals(3, g.occupiedCells());
        assertEquals(1, g.freeCells());
        assertNotNull(g.ownerOf(new Voxel(2, 0, 0)));
        assertEquals("a", g.ownerOf(new Voxel(2, 0, 0)).key());
        assertNull(g.ownerOf(new Voxel(3, 0, 0)));
        assertTrue(g.revision() > start);
        assertEquals(List.of("a"), g.placementKeys());

        assertTrue(g.remove("a"));
        assertFalse(g.remove("a"));
        assertEquals(0, g.occupiedCells());
        assertEquals(4, g.freeCells());
    }

    @Test
    void doublePlacingTheSameKeyIsAnError() {
        VolumeGrid g = new VolumeGrid(6, 1, 1);
        g.place(bar(), "a", new Voxel(0, 0, 0), Orientation.IDENTITY);
        assertThrows(IllegalStateException.class,
                () -> g.place(bar(), "a", new Voxel(3, 0, 0), Orientation.IDENTITY));
    }

    @Test
    void relocateCannotLeaveHoles() {
        VolumeGrid g = new VolumeGrid(4, 2, 1);
        g.place(bar(), "a", new Voxel(0, 0, 0), Orientation.IDENTITY);
        g.relocate("a", new Voxel(1, 0, 0), Orientation.IDENTITY);
        assertEquals(3, g.occupiedCells());
        assertFalse(g.isOccupied(0, 0, 0));
        assertTrue(g.isOccupied(3, 0, 0));
        assertEquals(PlacementStatus.OUT_OF_BOUNDS,
                g.check(bar(), new Voxel(2, 0, 0), Orientation.IDENTITY, "a").status());
    }

    @Test
    void rotateStandsTheBarUp() {
        VolumeGrid g = new VolumeGrid(3, 3, 3);
        g.place(bar(), "a", new Voxel(0, 0, 0), Orientation.IDENTITY);
        LimbShape standing = bar().oriented(Orientation.ROT_Z);
        assertEquals(1, standing.width());
        assertEquals(3, standing.height());
        g.relocate("a", new Voxel(0, 0, 0), Orientation.ROT_Z);
        assertEquals(3, g.occupiedCells());
        assertTrue(g.isOccupied(0, 2, 0));
        assertFalse(g.isOccupied(2, 0, 0));
    }

    @Test
    void lockedGridRefusesEverything() {
        VolumeGrid g = new VolumeGrid(4, 4, 4);
        g.setLocked(true);
        assertEquals(PlacementStatus.GRID_LOCKED,
                g.check(bar(), new Voxel(0, 0, 0), Orientation.IDENTITY, null).status());
        g.setLocked(false);
        assertTrue(g.check(bar(), new Voxel(0, 0, 0), Orientation.IDENTITY, null).allowed());
    }

    @Test
    void oversizedShapeReportsNoCapacity() {
        VolumeGrid g = new VolumeGrid(2, 2, 2);
        assertEquals(PlacementStatus.NO_CAPACITY,
                g.check(bar(), new Voxel(0, 0, 0), Orientation.IDENTITY, null).status());
    }

    @Test
    void forbiddenOrientationIsRefused() {
        LimbShape noSpin = LimbShape.of("corpunk:nospin",
                Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0)), Voxel.ZERO, List.of(),
                8, Set.of(Orientation.ROT_Z.index()));
        VolumeGrid g = new VolumeGrid(4, 4, 4);
        assertEquals(PlacementStatus.ORIENTATION_FORBIDDEN,
                g.check(noSpin, new Voxel(0, 0, 0), Orientation.ROT_Z, null).status());
        assertEquals(PlacementStatus.UNKNOWN_SHAPE,
                g.check(null, new Voxel(0, 0, 0), Orientation.IDENTITY, null).status());
    }

    @Test
    void occupancyBitsRoundTripThroughInts() {
        VolumeGrid g = new VolumeGrid(4, 6, 4);
        g.place(bar(), "a", new Voxel(1, 2, 3), Orientation.IDENTITY);
        int[] bits = g.occupancyBits();

        VolumeGrid restored = new VolumeGrid(4, 6, 4);
        restored.restoreOccupancy(bits);
        assertEquals(g.occupiedCells(), restored.occupiedCells());
        for (int i = 0; i < g.capacity(); i++) {
            int[] c = g.coord(i);
            assertEquals(g.isOccupied(c[0], c[1], c[2]), restored.isOccupied(c[0], c[1], c[2]),
                    "bit mismatch at " + i);
        }
        assertTrue(restored.isOccupied(1, 2, 3));
        assertTrue(restored.isOccupied(3, 2, 3));
        assertFalse(restored.isOccupied(3, 3, 3));
    }

    @Test
    void copyIsIndependent() {
        VolumeGrid g = new VolumeGrid(4, 4, 4);
        g.place(bar(), "a", new Voxel(0, 0, 0), Orientation.IDENTITY);
        VolumeGrid c = g.copy();
        c.remove("a");
        assertEquals(3, g.occupiedCells());
        assertEquals(0, c.occupiedCells());
    }

    @Test
    void ownerMirrorSurvivesRelocateAndRemove() {
        VolumeGrid g = new VolumeGrid(5, 1, 1);
        g.place(bar(), "a", new Voxel(0, 0, 0), Orientation.IDENTITY);
        g.relocate("a", new Voxel(2, 0, 0), Orientation.IDENTITY);
        assertNull(g.ownerOf(new Voxel(0, 0, 0)), "the vacated cell must not still name the limb");
        assertEquals("a", g.ownerOf(new Voxel(2, 0, 0)).key());
        assertEquals("a", g.ownerOf(new Voxel(4, 0, 0)).key());
        g.remove("a");
        assertNull(g.ownerOf(new Voxel(3, 0, 0)));
    }

    @Test
    void bareBitsStillRefuseASecondLimb() {
        // A truncated save can carry occupancy bits with no placement record behind them. The bitset is
        // the authority, so those cells stay taken; naming a culprit is only a convenience for the GUI.
        VolumeGrid g = new VolumeGrid(4, 1, 1);
        g.restoreOccupancy(new int[]{0b0111});
        assertEquals(3, g.occupiedCells());

        LimbShape single = LimbShape.of("corpunk:single", Set.of(Voxel.ZERO), Voxel.ZERO, List.of());
        PlacementCheck clash = g.check(single, new Voxel(0, 0, 0), Orientation.IDENTITY, null);
        assertEquals(PlacementStatus.OVERLAP, clash.status());
        assertTrue(clash.conflicts().isEmpty(), "nothing to name, but still not placeable");

        assertTrue(g.check(single, new Voxel(3, 0, 0), Orientation.IDENTITY, null).allowed());
    }

    @Test
    void degenerateGridsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new VolumeGrid(0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new VolumeGrid(1, 1, -2));
    }

    @Test
    void diffDescribesAMoveAsRemoveThenPlace() {
        VolumeGrid a = new VolumeGrid(4, 4, 4);
        a.place(bar(), "a", new Voxel(0, 0, 0), Orientation.IDENTITY);
        VolumeGrid b = a.copy();
        b.relocate("a", new Voxel(1, 0, 0), Orientation.IDENTITY);

        List<GridOps.GridEdit> edits = GridOps.diff(a, b);
        assertEquals(2, edits.size());
        assertTrue(edits.get(0).removal());
        assertFalse(edits.get(1).removal());

        VolumeGrid replay = a.copy();
        GridOps.apply(replay, edits, id -> bar());
        assertEquals(b.occupiedCells(), replay.occupiedCells());
        assertTrue(replay.isOccupied(3, 0, 0));
        assertFalse(replay.isOccupied(0, 0, 0));
        assertEquals(0, GridOps.diff(b, replay).size(), "replay must converge");
    }
}

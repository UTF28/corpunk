package dev.utf28.corpunk.core.volume;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rotation table is a wire format, so its properties are load-bearing. */
class OrientationTest {

    @Test
    void exactlyTwentyFourAndIdentityFirst() {
        assertEquals(24, Orientation.count());
        assertEquals(0, Orientation.IDENTITY.index());
        assertEquals(24, Orientation.all().size());
    }

    @Test
    void identityLeavesEverythingAlone() {
        for (int x = -2; x <= 2; x++) {
            for (int y = -2; y <= 2; y++) {
                for (int z = -2; z <= 2; z++) {
                    Voxel v = new Voxel(x, y, z);
                    assertEquals(v, Orientation.IDENTITY.apply(v));
                }
            }
        }
    }

    @Test
    void everyRotationIsInvertibleAndClosed() {
        for (Orientation a : Orientation.all()) {
            for (Orientation b : Orientation.all()) {
                Orientation composed = a.compose(b);
                assertTrue(composed.index() >= 0 && composed.index() < 24);
                Voxel probe = new Voxel(1, -2, 3);
                assertEquals(a.apply(b.apply(probe)), composed.apply(probe));
            }
        }
    }

    @Test
    void inverseRoundTrips() {
        for (Orientation a : Orientation.all()) {
            Voxel probe = new Voxel(-4, 5, 2);
            assertEquals(probe, a.compose(a.inverted()).apply(probe));
            assertEquals(Orientation.IDENTITY, a.compose(a.inverted()));
        }
    }

    @Test
    void quarterTurnsReturnHomeAfterFour() {
        for (RotationAxis axis : RotationAxis.values()) {
            for (Orientation start : Orientation.all()) {
                assertEquals(start, start.rotate(axis, 4), axis + " four turns must be identity");
                assertEquals(start, start.rotate(axis, -4));
                assertEquals(start.rotate(axis, 1), start.rotate(axis, 5));
            }
        }
    }

    @Test
    void rotationsPreserveManhattanExtent() {
        Voxel v = new Voxel(3, -1, 2);
        int magnitude = Math.abs(v.x()) + Math.abs(v.y()) + Math.abs(v.z());
        for (Orientation o : Orientation.all()) {
            Voxel r = o.apply(v);
            assertEquals(magnitude, Math.abs(r.x()) + Math.abs(r.y()) + Math.abs(r.z()));
        }
    }

    @Test
    void aligningFindsARealRotation() {
        Voxel from = new Voxel(0, 1, 0);
        for (Voxel to : Orientation.AXIS_SIGNS) {
            Orientation o = Orientation.aligning(from, to);
            assertEquals(to, o.apply(from));
        }
    }

    @Test
    void indicesAreDistinctAndRejectGarbage() {
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (Orientation o : Orientation.all()) assertTrue(seen.add(o.index()));
        assertNotEquals(Orientation.byIndex(1), Orientation.byIndex(2));
        assertThrows(IllegalArgumentException.class, () -> Orientation.byIndex(24));
        assertThrows(IllegalArgumentException.class, () -> Orientation.byIndex(-1));
    }

    @Test
    void rotatedBoxSizeOnlyPermutesTheEdges() {
        Voxel size = new Voxel(3, 7, 4);
        java.util.Set<Integer> expected = java.util.Set.of(3, 4, 7);
        for (Orientation o : Orientation.all()) {
            Voxel s = o.applySize(size);
            assertEquals(expected, java.util.Set.of(s.x(), s.y(), s.z()));
        }
    }
}

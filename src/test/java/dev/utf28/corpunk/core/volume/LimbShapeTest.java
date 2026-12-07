package dev.utf28.corpunk.core.volume;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LimbShapeTest {

    private static LimbShape arm() {
        Set<Voxel> cells = Set.of(
                new Voxel(0, 0, 0), new Voxel(1, 0, 0), new Voxel(2, 0, 0),
                new Voxel(0, 1, 0), new Voxel(1, 1, 0),
                new Voxel(0, 2, 0));
        return LimbShape.of("corpunk:test_arm", cells, new Voxel(0, 2, 0), List.of());
    }

    @Test
    void negativeCellsAreNormalisedToTheOrigin() {
        LimbShape raw = LimbShape.of("corpunk:neg",
                Set.of(new Voxel(-3, 5, -1), new Voxel(-2, 5, -1)), new Voxel(-3, 5, -1), List.of());
        assertEquals(2, raw.width(), "two cells along X");
        assertEquals(1, raw.height());
        assertEquals(1, raw.depth());
        assertTrue(raw.cells().contains(new Voxel(0, 0, 0)));
        assertTrue(raw.cells().contains(new Voxel(1, 0, 0)));
    }

    @Test
    void anchorOutsideTheMeatIsClampedInsteadOfRejected() {
        LimbShape s = LimbShape.of("corpunk:weird", Set.of(new Voxel(0, 0, 0)), new Voxel(9, 9, 9), List.of());
        assertEquals(new Voxel(0, 0, 0), s.anchor());
    }

    @Test
    void digestIsStableAcrossEquivalentConstructions() {
        LimbShape a = LimbShape.of("corpunk:x", Set.of(new Voxel(0, 0, 0), new Voxel(0, 1, 0)),
                Voxel.ZERO, List.of());
        LimbShape b = LimbShape.of("corpunk:y", Set.of(new Voxel(4, 4, 4), new Voxel(4, 5, 4)),
                new Voxel(4, 4, 4), List.of());
        assertEquals(a.digest(), b.digest(), "id must not affect the geometry digest");
        assertEquals(16, a.digest().length(), "digest is a fixed-width 64-bit hex string");
        assertSame(a, a.oriented(Orientation.IDENTITY));
    }

    @Test
    void digestTracksOrientationAndConnectorsButNotIdentity() {
        LimbShape flat = LimbShape.of("corpunk:bar",
                Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0)), Voxel.ZERO, List.of());
        Orientation turn = Orientation.ROT_Z;
        // Rotation-aware on purpose: an arm baked lying down and the committed JSON standing it up are
        // different geometry, and the digest has to say so loudly instead of letting the two ends
        // agree on an identity while disagreeing on every cell.
        assertNotEquals(flat.digest(), flat.oriented(turn).digest());
        assertEquals(flat.digest(), flat.oriented(turn).oriented(turn.inverted()).digest(),
                "a rotation undone must restore the original digest");
        assertNotEqualsSame(flat, flat.oriented(turn));

        ConnectorCell pin = new ConnectorCell("p0", new Voxel(0, 0, 0), new Voxel(0, 1, 0),
                BusKind.STRUCTURE, PinKind.MALE, "corpunk:standard-8", 1, Set.of());
        LimbShape pinned = LimbShape.of("corpunk:bar", flat.cells(), Voxel.ZERO, List.of(pin));
        assertFalse(flat.digest().equals(pinned.digest()), "a pin changes how a limb may mate");
        assertEquals(new Voxel(0, 1, 0), pinned.connectors().get(0).mouth());
    }

    private static void assertNotEqualsSame(Object a, Object b) {
        assertTrue(a != b, "expected distinct instances");
    }

    /**
     * A shape with no rotational symmetry at all: one 4-cell spine is the only set of collinear cells,
     * so it must map to itself; the 1-cell and 2-cell branches differ in length so they cannot swap;
     * and the spine cannot flip because its hub is an endpoint. Trivial stabilizer means the orbit
     * under the 24 rotations has exactly 24 members.
     */
    private static LimbShape scalene() {
        return LimbShape.of("corpunk:scalene", Set.of(
                new Voxel(0, 0, 0), new Voxel(1, 0, 0), new Voxel(2, 0, 0), new Voxel(3, 0, 0),
                new Voxel(0, 1, 0), new Voxel(0, 2, 0), new Voxel(0, 0, 1)), Voxel.ZERO, List.of());
    }

    @Test
    void everyOrientationKeepsTheCellCountAndStaysMemoised() {
        LimbShape shape = scalene();
        Set<String> silhouettes = new HashSet<>();
        Set<String> digests = new HashSet<>();
        for (Orientation o : Orientation.all()) {
            LimbShape first = shape.oriented(o);
            assertSame(first, shape.oriented(o), "orientation must be memoised");
            assertEquals(shape.cellCount(), first.cellCount());
            assertTrue(first.isContiguous());
            silhouettes.add(first.width() + "x" + first.height() + "x" + first.depth());
            digests.add(first.digest());
        }
        // Orientation indices 0..23 are the wire format stored in every save, so a duplicated or
        // mirrored entry in the rotation table has to be caught here rather than in a player's bag.
        assertEquals(24, digests.size(), "an asymmetric limb must show 24 distinct rotations");
        assertEquals(6, silhouettes.size(), "edges 4,3,2 collapse onto the 6 axis permutations");
        assertEquals(24, Orientation.count());
    }

    @Test
    void disconnectedCellsAreRejectedByTheContiguityCheck() {
        LimbShape floating = LimbShape.of("corpunk:broken",
                Set.of(new Voxel(0, 0, 0), new Voxel(4, 4, 4)), Voxel.ZERO, List.of());
        assertFalse(floating.isContiguous());
        assertTrue(arm().isContiguous());
    }

    @Test
    void emptyShapeIsImpossible() {
        assertThrows(IllegalArgumentException.class,
                () -> LimbShape.of("corpunk:nothing", Set.of(), Voxel.ZERO, List.of()));
    }

    @Test
    void forbiddenOrientationsRoundTrip() {
        LimbShape shape = LimbShape.of("corpunk:flat",
                Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0)), Voxel.ZERO, List.of(),
                8, Set.of(3, 17));
        assertFalse(shape.allows(Orientation.byIndex(3)));
        assertFalse(shape.allows(Orientation.byIndex(17)));
        assertTrue(shape.allows(Orientation.IDENTITY));
        assertEquals(2, shape.forbiddenOrientations().size());
        assertEquals(8, shape.voxelsPerBlock());
    }
}

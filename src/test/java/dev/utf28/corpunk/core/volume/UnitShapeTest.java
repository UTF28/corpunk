package dev.utf28.corpunk.core.volume;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnitShapeTest {

    private static Set<Voxel> bar() {
        return Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0), new Voxel(2, 0, 0));
    }

    private static List<UnitShape> split() {
        return List.of(
                new UnitShape("corpunk:upper", Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0))),
                new UnitShape("corpunk:lower", Set.of(new Voxel(2, 0, 0))));
    }

    private static LimbShape withUnits() {
        return LimbShape.of("corpunk:bar", bar(), Voxel.ZERO, List.of(), 8, Set.of(), split());
    }

    @Test
    void aLimbThatDeclaresNothingIsOneImplicitUnit() {
        LimbShape plain = LimbShape.of("corpunk:bar", bar(), Voxel.ZERO, List.of());
        assertTrue(plain.units().isEmpty(), "empty means the whole limb is a single unit");
        assertEquals(3, plain.cellCount());
    }

    @Test
    void unitsMoveWithTheNormalisationShift() {
        // Units are authored in the limb's own coordinates, so an offset limb carries offset units
        // and both arrive at the origin together.
        List<UnitShape> offset = List.of(
                new UnitShape("corpunk:upper", Set.of(new Voxel(5, 0, 0), new Voxel(6, 0, 0))),
                new UnitShape("corpunk:lower", Set.of(new Voxel(7, 0, 0))));
        LimbShape shifted = LimbShape.of("corpunk:bar",
                Set.of(new Voxel(5, 0, 0), new Voxel(6, 0, 0), new Voxel(7, 0, 0)),
                new Voxel(5, 0, 0), List.of(), 8, Set.of(), offset);
        assertEquals(Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0)), shifted.units().get(0).cells());
        assertEquals(Set.of(new Voxel(2, 0, 0)), shifted.units().get(1).cells());
    }

    @Test
    void aUnitMayNotReachOutsideItsLimb() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> LimbShape.of("corpunk:bar", bar(), Voxel.ZERO, List.of(), 8, Set.of(),
                        List.of(new UnitShape("corpunk:stray", Set.of(new Voxel(3, 0, 0))))));
        assertTrue(e.getMessage().contains("does not have"), e.getMessage());
    }

    @Test
    void twoUnitsMayNotShareACell() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> LimbShape.of("corpunk:bar", bar(), Voxel.ZERO, List.of(), 8, Set.of(),
                        List.of(new UnitShape("corpunk:a", Set.of(new Voxel(0, 0, 0))),
                                new UnitShape("corpunk:b", Set.of(new Voxel(0, 0, 0))))));
        assertTrue(e.getMessage().contains("shares a cell"), e.getMessage());
    }

    @Test
    void aUnitPinMustSitOnACellTheUnitOwns() {
        ConnectorCell stray = new ConnectorCell("p0", new Voxel(2, 0, 0), new Voxel(0, 1, 0),
                BusKind.STRUCTURE, PinKind.MALE, "corpunk:standard-8", 1, Set.of());
        assertThrows(IllegalArgumentException.class,
                () -> new UnitShape("corpunk:upper", Set.of(new Voxel(0, 0, 0)), List.of(stray)));
    }

    @Test
    void unitsDoNotChangeTheGeometryDigest() {
        LimbShape plain = LimbShape.of("corpunk:bar", bar(), Voxel.ZERO, List.of());
        LimbShape split = withUnits();
        assertEquals(plain.digest(), split.digest(),
                "the digest is what committed JSON, datagen parity and client bakes agree on");
        assertEquals(2, split.units().size());
    }

    @Test
    void unitsRotateWithTheLimb() {
        ConnectorCell pin = new ConnectorCell("p0", new Voxel(0, 0, 0), new Voxel(-1, 0, 0),
                BusKind.STRUCTURE, PinKind.MALE, "corpunk:standard-8", 1, Set.of());
        LimbShape pinned = LimbShape.of("corpunk:bar", bar(), Voxel.ZERO, List.of(), 8, Set.of(),
                List.of(new UnitShape("corpunk:upper",
                        Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0)), List.of(pin)),
                        new UnitShape("corpunk:lower", Set.of(new Voxel(2, 0, 0)))));

        // ROT_Z carries X onto Y, so the bar stands up and the unit split has to follow it.
        LimbShape standing = pinned.oriented(Orientation.ROT_Z);
        assertEquals(Set.of(new Voxel(0, 0, 0), new Voxel(0, 1, 0), new Voxel(0, 2, 0)), standing.cells());
        assertEquals(Set.of(new Voxel(0, 0, 0), new Voxel(0, 1, 0)), standing.units().get(0).cells());
        assertEquals(Set.of(new Voxel(0, 2, 0)), standing.units().get(1).cells());
        assertEquals(new Voxel(0, -1, 0), standing.units().get(0).connectors().get(0).normal());

        // Every orientation must still leave the units partitioning the limb exactly once.
        for (Orientation o : Orientation.all()) {
            LimbShape turned = pinned.oriented(o);
            Set<Voxel> seen = new java.util.HashSet<>();
            for (UnitShape u : turned.units()) {
                assertTrue(turned.cells().containsAll(u.cells()), "unit escaped the limb under " + o);
                for (Voxel v : u.cells()) {
                    assertTrue(seen.add(v), "units overlap under " + o);
                }
            }
            assertEquals(3, seen.size(), "units lost cells under " + o);
        }
    }

    @Test
    void unitCellsAndPinsAreUnmodifiable() {
        UnitShape unit = new UnitShape("corpunk:upper", Set.of(new Voxel(0, 0, 0)));
        assertThrows(UnsupportedOperationException.class, () -> unit.cells().add(new Voxel(1, 0, 0)));
        assertThrows(UnsupportedOperationException.class,
                () -> unit.connectors().add(new ConnectorCell("p0", new Voxel(0, 0, 0), new Voxel(0, 1, 0),
                        BusKind.STRUCTURE, PinKind.MALE, "corpunk:standard-8", 1, Set.of())));
    }

    @Test
    void aUnitNeedsAnIdAndAtLeastOneCell() {
        assertThrows(IllegalArgumentException.class, () -> new UnitShape("  ", Set.of(Voxel.ZERO)));
        assertThrows(IllegalArgumentException.class, () -> new UnitShape("corpunk:empty", Set.of()));
    }
}

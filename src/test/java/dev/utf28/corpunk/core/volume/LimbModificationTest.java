package dev.utf28.corpunk.core.volume;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A modification is the only thing a generated limb stores, so its two contracts are what the rest of
 * the model leans on: the cell list is a set (sorted, de-duplicated, immutable) and the digest names
 * the content rather than the construction. Break either and a derived shape id stops meaning
 * "this geometry" - it starts meaning "however the caller happened to type it".
 */
class LimbModificationTest {

    private static LimbModification cut(int... cells) {
        return new LimbModification(LimbModification.Kind.CUT, Precision.CUBE, cells, 7L);
    }

    @Test
    void packedCellsSurviveTheirCoordinates() {
        int packed = LimbModification.pack(3, 17, 1023);
        assertEquals(3, LimbModification.cellX(packed));
        assertEquals(17, LimbModification.cellY(packed));
        assertEquals(1023, LimbModification.cellZ(packed));
        assertEquals(0, LimbModification.cellX(LimbModification.pack(0, 0, 0)));
        assertEquals(LimbModification.MAX_CELL,
                LimbModification.cellY(LimbModification.pack(0, LimbModification.MAX_CELL, 0)));
    }

    /**
     * A truncated coordinate is the failure this window exists to prevent: the wound would land on a
     * cell nobody can point at, and the limb would read as damaged somewhere it was not.
     */
    @Test
    void aCoordinateOutsideTheWindowIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> LimbModification.pack(-1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> LimbModification.pack(0, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> LimbModification.pack(0, 0, -1));
        int tooBig = LimbModification.MAX_CELL + 1;
        assertThrows(IllegalArgumentException.class, () -> LimbModification.pack(tooBig, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> LimbModification.pack(0, tooBig, 0));
        assertThrows(IllegalArgumentException.class, () -> LimbModification.pack(0, 0, tooBig));
    }

    /** A raw packed value that overflows the 30-bit window must be refused by the constructor too. */
    @Test
    void aPackedValueOutsideTheWindowIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> cut(-1));
        assertThrows(IllegalArgumentException.class, () -> cut(1 << (3 * LimbModification.CELL_BITS)));
    }

    @Test
    void cellsAreASetNotAList() {
        LimbModification mod = cut(30, 10, 20, 10);
        assertArrayEquals(new int[]{10, 20, 30}, mod.cells());
        assertEquals(3, mod.cellCount());
    }

    /**
     * The digest names a derived shape, and a shape id that shifts when a caller repeats a cell would
     * make two identical limbs cache as two different geometries.
     */
    @Test
    void digestIgnoresCellOrderAndDuplicates() {
        LimbModification a = cut(10, 20, 30);
        LimbModification b = cut(30, 10, 20, 10);
        assertEquals(a.digest(), b.digest());
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
    }

    @Test
    void digestSeparatesKindPrecisionAndSeed() {
        int[] cells = {10, 20};
        LimbModification base = new LimbModification(LimbModification.Kind.CUT, Precision.CUBE, cells, 7L);
        assertNotEquals(base.digest(),
                new LimbModification(LimbModification.Kind.BURN, Precision.CUBE, cells, 7L).digest());
        assertNotEquals(base.digest(),
                new LimbModification(LimbModification.Kind.CUT, Precision.PIXEL, cells, 7L).digest());
        assertNotEquals(base.digest(),
                new LimbModification(LimbModification.Kind.CUT, Precision.CUBE, cells, 8L).digest());
        assertNotEquals(base.digest(), cut(10, 21).digest());
        assertEquals(16, base.digest().length(), "a derived shape id is built from this");
    }

    @Test
    void touchesAnswersForCellsInsideAndOutsideTheWindow() {
        LimbModification mod = cut(LimbModification.pack(2, 3, 4));
        assertTrue(mod.touches(2, 3, 4));
        assertFalse(mod.touches(2, 3, 5));
        // A query outside the window is "no", not an exception: callers ask about every cell of a grid
        // that may be larger than one modification ever covers.
        assertFalse(mod.touches(-1, 3, 4));
        assertFalse(mod.touches(2, LimbModification.MAX_CELL + 1, 4));
    }

    @Test
    void aModificationWithNothingToSayIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> cut());
        assertThrows(IllegalArgumentException.class, () -> cut((int[]) null));
        assertThrows(IllegalArgumentException.class,
                () -> new LimbModification(null, Precision.CUBE, new int[]{1}, 0L));
        assertThrows(IllegalArgumentException.class,
                () -> new LimbModification(LimbModification.Kind.ROT, null, new int[]{1}, 0L));
    }

    @Test
    void theCellArrayCannotBeReachedFromOutside() {
        int[] source = {10, 20};
        LimbModification mod = cut(source);
        source[0] = 999;
        assertArrayEquals(new int[]{10, 20}, mod.cells());

        int[] handedOut = mod.cells();
        handedOut[0] = 999;
        assertArrayEquals(new int[]{10, 20}, mod.cells());
        assertTrue(mod.touches(10, 0, 0));
    }
}

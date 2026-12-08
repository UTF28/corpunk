package dev.utf28.corpunk.core.volume;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CellPixelsTest {

    @Test
    void bitOrderIsTheGridIndexOverATwoWideBox() {
        assertEquals(0, CellPixels.bit(0, 0, 0));
        assertEquals(1, CellPixels.bit(1, 0, 0));
        assertEquals(2, CellPixels.bit(0, 1, 0));
        assertEquals(3, CellPixels.bit(1, 1, 0));
        assertEquals(4, CellPixels.bit(0, 0, 1));
        assertEquals(7, CellPixels.bit(1, 1, 1));
        assertEquals(8, CellPixels.COUNT);
        assertEquals(0xFF, CellPixels.FULL_MASK);
    }

    @Test
    void fullAndEmptyAreTheTwoEndsOfTheSameMask() {
        assertTrue(CellPixels.FULL.isFull());
        assertEquals(8, CellPixels.FULL.count());
        assertTrue(CellPixels.EMPTY.isEmpty());
        assertEquals(0, CellPixels.EMPTY.count());
        for (int x = 0; x < CellPixels.EDGE; x++) {
            for (int y = 0; y < CellPixels.EDGE; y++) {
                for (int z = 0; z < CellPixels.EDGE; z++) {
                    assertTrue(CellPixels.FULL.has(x, y, z));
                    assertFalse(CellPixels.EMPTY.has(x, y, z));
                }
            }
        }
    }

    @Test
    void withTogglesOnePixelAndLeavesTheRestAlone() {
        CellPixels cut = CellPixels.FULL.with(1, 0, 0, false);
        assertFalse(cut.has(1, 0, 0));
        assertEquals(7, cut.count());
        assertTrue(cut.has(0, 0, 0));
        assertTrue(cut.has(1, 1, 1));

        CellPixels restored = cut.with(1, 0, 0, true);
        assertEquals(CellPixels.FULL, restored);
        assertTrue(restored.isFull());
    }

    @Test
    void aPixelOutsideTheCubeIsRefusedRatherThanWrapped() {
        assertThrows(IllegalArgumentException.class, () -> CellPixels.bit(2, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> CellPixels.bit(0, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> CellPixels.bit(0, 0, 2));
        assertThrows(IllegalArgumentException.class, () -> CellPixels.FULL.has(9, 9, 9));
    }

    @Test
    void bitsAboveTheEighthAreTruncatedInsteadOfLeakingIntoANeighbour() {
        assertEquals(0xFF, CellPixels.of(0x1FF).mask());
        assertEquals(0x00, CellPixels.of(0x100).mask());
        assertTrue(CellPixels.of(-1).isFull(), "a negative mask must not read as empty");
    }

    @Test
    void twoMasksWithTheSameBitsAreTheSameValue() {
        // Clearing bits 0, 3, 4 and 7 leaves 1, 2, 5 and 6 set.
        CellPixels cut = CellPixels.FULL.with(0, 0, 0, false).with(1, 1, 0, false)
                .with(0, 0, 1, false).with(1, 1, 1, false);
        assertEquals(0x66, cut.mask());
        assertEquals(CellPixels.of(0x66), cut);
        assertEquals(CellPixels.of(0x66).hashCode(), cut.hashCode());
        assertNotEquals(CellPixels.of(0x66), CellPixels.of(0b0101));
        assertEquals("CellPixels[66]", cut.toString());
    }
}

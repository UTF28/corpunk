package dev.utf28.corpunk.core.volume;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrecisionTest {

    /**
     * The ladder is a contract twice over: tools compare rungs by ordinal, and every modification
     * record stores the rung by name. A reordering would silently make a scalpel cut read as a
     * blunt hit, so both halves are pinned here rather than in a doc.
     */
    @Test
    void theLadderRunsFromBlockToPixel() {
        assertEquals(List.of(Precision.BLOCK, Precision.LIMB, Precision.CUBE, Precision.PIXEL),
                List.of(Precision.values()));
        assertTrue(Precision.BLOCK.ordinal() < Precision.LIMB.ordinal());
        assertTrue(Precision.LIMB.ordinal() < Precision.CUBE.ordinal());
        assertTrue(Precision.CUBE.ordinal() < Precision.PIXEL.ordinal());
    }

    @Test
    void persistedNamesAreTheRungNames() {
        assertEquals("BLOCK", Precision.BLOCK.name());
        assertEquals("LIMB", Precision.LIMB.name());
        assertEquals("CUBE", Precision.CUBE.name());
        assertEquals("PIXEL", Precision.PIXEL.name());
        for (Precision p : Precision.values()) {
            assertSame(p, Precision.valueOf(p.name()), "a save must round-trip to the same rung");
        }
    }
}

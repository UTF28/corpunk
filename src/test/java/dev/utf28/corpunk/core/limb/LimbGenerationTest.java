package dev.utf28.corpunk.core.limb;

import dev.utf28.corpunk.core.volume.LimbModification;
import dev.utf28.corpunk.core.volume.Precision;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The two-tier identification rule is enforced by construction rather than by convention, so these
 * tests are mostly about what must be impossible: a level-2 limb without a level-1 snapshot, a level-1
 * pass carrying pixel-precision detail, and a promotion that skips a tier.
 */
class LimbGenerationTest {

    private static final UUID SNAPSHOT = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    private static final UUID OTHER_SNAPSHOT = UUID.fromString("11111111-2222-3333-4444-555555555555");

    private static LimbModification mod(LimbModification.Kind kind, Precision precision, int cell, long seed) {
        return new LimbModification(kind, precision, new int[]{cell}, seed);
    }

    private static LimbModification cut(int cell) {
        return mod(LimbModification.Kind.CUT, Precision.CUBE, cell, 1L);
    }

    private static LimbModification pixel(int cell) {
        return mod(LimbModification.Kind.BURN, Precision.PIXEL, cell, 2L);
    }

    @Test
    void anUnidentifiedLimbCarriesNothing() {
        LimbGeneration unidentified = LimbGeneration.unidentified();
        assertSame(LimbGeneration.UNIDENTIFIED, unidentified);
        assertEquals(LimbGeneration.State.UNIDENTIFIED, unidentified.state());
        assertTrue(unidentified.modifications().isEmpty());
        assertNull(unidentified.snapshotKey());
        assertTrue(unidentified.isUnidentified());
        assertFalse(unidentified.isIdentified());
    }

    /**
     * Level 2 is read from the level-1 snapshot rather than from whatever is left of the limb, so a
     * generation without a snapshot key would let that pass describe a partial limb as the whole one.
     */
    @Test
    void anIdentifiedLimbMustSayWhereItsSnapshotLives() {
        assertThrows(IllegalArgumentException.class, () -> LimbGeneration.level1(List.of(), null));
        assertThrows(IllegalArgumentException.class, () -> LimbGeneration.level2(List.of(), null));
    }

    @Test
    void theLevelOnePassStopsAtCubePrecision() {
        assertThrows(IllegalArgumentException.class,
                () -> LimbGeneration.level1(List.of(pixel(5)), SNAPSHOT));
        for (Precision precision : List.of(Precision.BLOCK, Precision.LIMB, Precision.CUBE)) {
            LimbGeneration generation = LimbGeneration.level1(
                    List.of(mod(LimbModification.Kind.MISSING, precision, 5, 1L)), SNAPSHOT);
            assertEquals(LimbGeneration.State.LEVEL_1, generation.state());
        }
    }

    @Test
    void theLevelTwoPassMayCarryPixelDetail() {
        LimbGeneration generation = LimbGeneration.level2(List.of(cut(5), pixel(6)), SNAPSHOT);
        assertEquals(LimbGeneration.State.LEVEL_2, generation.state());
        assertEquals(2, generation.modifications().size());
        assertEquals(SNAPSHOT, generation.snapshotKey());
    }

    @Test
    void promotionAppendsTheSecondPassAndKeepsTheSnapshot() {
        LimbGeneration level1 = LimbGeneration.level1(List.of(cut(5)), SNAPSHOT);
        LimbGeneration level2 = level1.toLevel2(List.of(pixel(6)));
        assertEquals(LimbGeneration.State.LEVEL_2, level2.state());
        assertEquals(List.of(cut(5), pixel(6)), level2.modifications());
        assertEquals(SNAPSHOT, level2.snapshotKey());
        assertEquals(LimbGeneration.State.LEVEL_1, level1.state(), "the original stays what it was");
    }

    /** Skipping level 1 is the one transition the design forbids, so it has to be unreachable. */
    @Test
    void onlyALevelOneGenerationCanBePromoted() {
        assertThrows(IllegalStateException.class, () -> LimbGeneration.UNIDENTIFIED.toLevel2(List.of()));
        LimbGeneration level2 = LimbGeneration.level2(List.of(), SNAPSHOT);
        assertThrows(IllegalStateException.class, () -> level2.toLevel2(List.of()));
    }

    @Test
    void aNullPassReadsAsNoModifications() {
        LimbGeneration generation = LimbGeneration.level1(null, SNAPSHOT);
        assertTrue(generation.modifications().isEmpty());
        assertTrue(generation.toLevel2(null).modifications().isEmpty());
    }

    /**
     * The digest names the derived shape, so it must track the geometry and nothing else: the same
     * modifications applied before or after the second pass describe the same limb.
     */
    @Test
    void deltaDigestTracksThePassesButNotTheTier() {
        LimbGeneration level1 = LimbGeneration.level1(List.of(cut(5), cut(6)), SNAPSHOT);
        assertEquals(level1.deltaDigest(), level1.toLevel2(List.of()).deltaDigest());
        assertEquals(16, level1.deltaDigest().length());

        LimbGeneration reordered = LimbGeneration.level1(List.of(cut(6), cut(5)), SNAPSHOT);
        assertNotEquals(level1.deltaDigest(), reordered.deltaDigest(),
                "a burn over a cut is not a cut over a burn");

        LimbGeneration other = LimbGeneration.level1(List.of(cut(5), cut(7)), SNAPSHOT);
        assertNotEquals(level1.deltaDigest(), other.deltaDigest());
    }

    @Test
    void theStoredModificationListCannotBeMutatedFromOutside() {
        List<LimbModification> source = new ArrayList<>();
        source.add(cut(5));
        LimbGeneration generation = LimbGeneration.level1(source, SNAPSHOT);
        source.add(cut(6));
        assertEquals(1, generation.modifications().size());
        assertThrows(UnsupportedOperationException.class, () -> generation.modifications().add(cut(7)));
    }

    @Test
    void equalityCoversTierModificationsAndSnapshot() {
        LimbGeneration a = LimbGeneration.level1(List.of(cut(5)), SNAPSHOT);
        assertEquals(a, LimbGeneration.level1(List.of(cut(5)), SNAPSHOT));
        assertEquals(a.hashCode(), LimbGeneration.level1(List.of(cut(5)), SNAPSHOT).hashCode());

        assertNotEquals(a, LimbGeneration.level1(List.of(cut(5)), OTHER_SNAPSHOT));
        assertNotEquals(a, LimbGeneration.level1(List.of(cut(6)), SNAPSHOT));
        assertNotEquals(a, a.toLevel2(List.of()));
        assertNotEquals(a, LimbGeneration.UNIDENTIFIED);
    }
}

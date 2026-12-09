package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.limb.LimbGeneration;
import dev.utf28.corpunk.core.volume.LimbModification;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Precision;
import dev.utf28.corpunk.core.volume.Voxel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The derived-shape cache: a convenience, never an authority.
 *
 * <p>Every claim here is about what the cache must <em>not</em> do - hold a stale shape after a reload, grow
 * without bound, or answer for a preset it was never given. A cache that were any more authoritative would
 * be a second shape table, and the reason derived shapes are not in {@link ShapeIndex} is that a reload
 * must be able to change what a limb occupies.
 */
class GeneratedShapeIndexTest {

    private static final UUID SNAPSHOT = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    private static final LimbShape POST = LimbShape.of("corpunk:post",
            Set.of(new Voxel(0, 0, 0), new Voxel(0, 1, 0), new Voxel(0, 2, 0)), Voxel.ZERO, List.of());

    @BeforeEach
    void reset() {
        GeneratedShapeIndex.clear();
    }

    private static LimbGeneration cutAt(int y) {
        return LimbGeneration.level1(List.of(new LimbModification(LimbModification.Kind.CUT, Precision.CUBE,
                new int[]{LimbModification.pack(0, y, 0)}, 0L)), SNAPSHOT);
    }

    @Test
    void anUnidentifiedLimbIsNotCachedAtAll() {
        assertSame(POST, GeneratedShapeIndex.compose(POST, LimbGeneration.UNIDENTIFIED));
        assertEquals(0, GeneratedShapeIndex.size(), "the preset is not a derived shape");
    }

    @Test
    void theSameDamageResolvesToTheSameInstance() {
        LimbShape first = GeneratedShapeIndex.compose(POST, cutAt(1));
        LimbShape second = GeneratedShapeIndex.compose(POST, cutAt(1));

        assertSame(first, second, "two limbs with the same wound must share one shape, not two copies");
        assertEquals(1, GeneratedShapeIndex.size());
    }

    @Test
    void theCacheAnswersByDerivedId() {
        LimbGeneration generation = cutAt(1);
        LimbShape composed = GeneratedShapeIndex.compose(POST, generation);

        assertSame(composed, GeneratedShapeIndex.get(ShapeComposer.derivedId("corpunk:post", generation)));
        assertNull(GeneratedShapeIndex.get("corpunk:post"));
        assertNull(GeneratedShapeIndex.get(null));
    }

    @Test
    void anUnknownPresetComposesToNothing() {
        assertNull(GeneratedShapeIndex.compose(null, cutAt(1)));
        assertEquals(0, GeneratedShapeIndex.size());
    }

    /** A reload changes the presets, so everything derived from the old ones has to go. */
    @Test
    void clearingEmptiesTheCacheWithoutChangingTheAnswer() {
        LimbShape before = GeneratedShapeIndex.compose(POST, cutAt(1));
        GeneratedShapeIndex.clear();

        assertEquals(0, GeneratedShapeIndex.size());
        LimbShape after = GeneratedShapeIndex.compose(POST, cutAt(1));
        assertEquals(before.id(), after.id());
        assertEquals(before.digest(), after.digest());
    }

    /** A corpse farm can wound thousands of limbs; the resident set must not grow with them. */
    @Test
    void theResidentSetIsBounded() {
        for (int y = 0; y <= GeneratedShapeIndex.MAX_ENTRIES; y++) {
            LimbShape tall = LimbShape.of("corpunk:tall",
                    Set.of(new Voxel(0, 0, 0), new Voxel(0, 1, 0), new Voxel(0, 2, 0)), Voxel.ZERO,
                    List.of());
            GeneratedShapeIndex.compose(tall, LimbGeneration.level1(List.of(
                    new LimbModification(LimbModification.Kind.CUT, Precision.CUBE,
                            new int[]{LimbModification.pack(0, 0, 0)}, y)), SNAPSHOT));
        }

        assertEquals(GeneratedShapeIndex.MAX_ENTRIES, GeneratedShapeIndex.size());
    }
}

package dev.utf28.corpunk.core.limb;

import dev.utf28.corpunk.core.volume.LimbModification;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Precision;
import dev.utf28.corpunk.core.volume.Voxel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The two-step identification, and the one thing it refuses.
 *
 * <p>The refusal matters more than the steps: a limb promoted straight to level 2 would have a second pass
 * describing a limb nobody measured, and the snapshot it points at would not exist.
 */
class LimbIdentificationServiceTest {

    private static final LimbShape POST = LimbShape.of("corpunk:post",
            Set.of(new Voxel(0, 0, 0), new Voxel(0, 1, 0), new Voxel(0, 2, 0), new Voxel(0, 3, 0),
                    new Voxel(1, 0, 0), new Voxel(1, 1, 0), new Voxel(1, 2, 0), new Voxel(1, 3, 0)),
            new Voxel(0, 3, 0), List.of());

    private static LimbInstance limb(double vitality, Set<String> tags) {
        return new LimbInstance(LimbInstance.deterministicId("identify", List.of("corpunk:post")),
                LimbId.parse("corpunk:post"), "corpunk:post",
                LimbAttributes.of(Map.of("corpunk:mass", 1.5)), vitality, Origin.unknown(), 42L, tags);
    }

    @Test
    void levelOneTurnsAnUnidentifiedLimbIntoAGeneratedOne() {
        LimbInstance identified = LimbIdentificationService.identifyLevel1(limb(0.4, Set.of("corpunk:limb")),
                POST, 7L);

        assertNotNull(identified);
        assertEquals(LimbGeneration.State.LEVEL_1, identified.generation().state());
        assertFalse(identified.generation().modifications().isEmpty());
        for (LimbModification modification : identified.generation().modifications()) {
            assertEquals(Precision.CUBE, modification.precision(), "the first pass is the cube pass");
        }
        assertNotNull(identified.generation().snapshotKey());
    }

    @Test
    void theSameLimbAndSeedIdentifyTheSameWayTwice() {
        LimbInstance first = LimbIdentificationService.identifyLevel1(limb(0.4, Set.of("corpunk:limb")),
                POST, 7L);
        LimbInstance second = LimbIdentificationService.identifyLevel1(limb(0.4, Set.of("corpunk:limb")),
                POST, 7L);

        assertEquals(first.generation().deltaDigest(), second.generation().deltaDigest());
        assertEquals(first.generation().snapshotKey(), second.generation().snapshotKey());
    }

    @Test
    void anotherSeedFindsAnotherWound() {
        LimbInstance first = LimbIdentificationService.identifyLevel1(limb(0.4, Set.of("corpunk:limb")),
                POST, 7L);
        LimbInstance second = LimbIdentificationService.identifyLevel1(limb(0.4, Set.of("corpunk:limb")),
                POST, 8L);

        assertFalse(first.generation().deltaDigest().equals(second.generation().deltaDigest()));
    }

    /** A fresh limb has nothing wrong with it, so there is nothing to find. */
    @Test
    void aPristineLimbIsNotIdentified() {
        assertNull(LimbIdentificationService.identifyLevel1(limb(1.0, Set.of("corpunk:limb")), POST, 7L));
    }

    @Test
    void aLimbCannotBeIdentifiedTwice() {
        LimbInstance identified = LimbIdentificationService.identifyLevel1(limb(0.4, Set.of("corpunk:limb")),
                POST, 7L);

        assertNull(LimbIdentificationService.identifyLevel1(identified, POST, 7L));
    }

    /** The refusal that makes the two-tier design mean anything. */
    @Test
    void levelTwoIsRefusedOnAnUnidentifiedLimb() {
        assertNull(LimbIdentificationService.identifyLevel2(limb(0.4, Set.of("corpunk:limb")), POST, 7L));
    }

    @Test
    void levelTwoAddsPixelDetailOnTopOfLevelOne() {
        LimbInstance level1 = LimbIdentificationService.identifyLevel1(limb(0.4, Set.of("corpunk:limb")),
                POST, 7L);
        LimbInstance level2 = LimbIdentificationService.identifyLevel2(level1, POST, 7L);

        assertNotNull(level2);
        assertEquals(LimbGeneration.State.LEVEL_2, level2.generation().state());
        assertEquals(level1.generation().snapshotKey(), level2.generation().snapshotKey(),
                "level 2 still reads the level-1 snapshot");
        assertTrue(level2.generation().modifications().stream()
                        .anyMatch(m -> m.precision() == Precision.PIXEL),
                "the second pass is the pixel pass");
        assertTrue(level2.generation().modifications().size()
                > level1.generation().modifications().size());
    }

    @Test
    void aSnapshotIsFiledForAnIdentifiedLimbOnly() {
        LimbInstance level1 = LimbIdentificationService.identifyLevel1(limb(0.4, Set.of("corpunk:limb")),
                POST, 7L);

        assertNotNull(LimbIdentificationService.snapshot(POST));
        assertNull(LimbIdentificationService.snapshot(null));
        assertEquals(LimbIdentificationService.snapshotKey(level1, 7L),
                LimbIdentificationService.snapshotKey(level1, 7L));
    }

    @Test
    void aLimbFromSomethingDeadLosesAPieceAsWellAsDecaying() {
        LimbInstance undead = LimbIdentificationService.identifyLevel1(
                limb(0.4, Set.of("corpunk:limb", "corpunk:undead")), POST, 7L);

        assertTrue(undead.generation().modifications().stream()
                .anyMatch(m -> m.kind() == LimbModification.Kind.MISSING));
    }

    @Test
    void nothingIsFoundWithoutALimbOrAPreset() {
        assertNull(LimbIdentificationService.identifyLevel1(null, POST, 7L));
        assertNull(LimbIdentificationService.identifyLevel1(limb(0.4, Set.of()), null, 7L));
        assertNull(LimbIdentificationService.identifyLevel2(null, POST, 7L));
        assertNull(LimbIdentificationService.identifyLevel2(limb(0.4, Set.of()), null, 7L));
    }

    @Test
    void theSnapshotKeyIsNotRandom() {
        UUID first = LimbIdentificationService.snapshotKey(limb(0.4, Set.of()), 7L);
        UUID second = LimbIdentificationService.snapshotKey(limb(0.4, Set.of()), 7L);

        assertEquals(first, second);
        assertFalse(first.equals(LimbIdentificationService.snapshotKey(limb(0.4, Set.of()), 8L)));
    }
}

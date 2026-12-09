package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Voxel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Which preset a limb starts from, including the case where the anatomy file says nothing at all.
 *
 * <p>Both shipped anatomies are covered on purpose: {@code zombie.json} names a shape for each arm and
 * {@code generic_humanoid.json} names none, so a resolver that only honoured the explicit route would
 * leave half the game's corpses with no geometry.
 */
class LimbTemplatesTest {

    @AfterEach
    void reset() {
        LimbTemplates.clear();
    }

    @Test
    void theSideMovesFromTheFrontOfTheLimbIdToTheBackOfTheShapeId() {
        assertEquals("corpunk:arm_left", LimbTemplates.deriveShapeId("corpunk:left_arm"));
        assertEquals("corpunk:arm_right", LimbTemplates.deriveShapeId("corpunk:right_arm"));
        assertEquals("corpunk:leg_left", LimbTemplates.deriveShapeId("corpunk:left_leg"));
        assertEquals("othermod:tentacle_right", LimbTemplates.deriveShapeId("othermod:right_tentacle"));
    }

    @Test
    void aLimbWithNoSideKeepsItsOwnName() {
        assertEquals("corpunk:head", LimbTemplates.deriveShapeId("corpunk:head"));
        assertEquals("corpunk:torso", LimbTemplates.deriveShapeId("corpunk:torso"));
    }

    /** {@code left_} on its own is a name, not a side: there is no limb to point it at. */
    @Test
    void aBareSideIsNotTreatedAsAPrefix() {
        assertEquals("corpunk:left", LimbTemplates.deriveShapeId("corpunk:left"));
    }

    @Test
    void anIdThatIsNotNamespacedIsPassedThroughUntouched() {
        assertEquals("not an id", LimbTemplates.deriveShapeId("not an id"));
        assertNull(LimbTemplates.deriveShapeId(null));
    }

    @Test
    void anAnatomyRefBeatsEverythingElse() {
        LimbTemplates.replace(Map.of("corpunk:left_arm", "corpunk:arm_left"));

        assertEquals("corpunk:arm_left",
                LimbTemplates.presetShapeId("corpunk:left_arm", "corpunk:something_else"));
    }

    @Test
    void withoutARefTheInstanceShapeIdIsUsed() {
        assertEquals("corpunk:arm_left",
                LimbTemplates.presetShapeId("corpunk:left_arm", "corpunk:arm_left"));
    }

    @Test
    void withoutEitherTheConventionDecides() {
        assertEquals("corpunk:arm_left", LimbTemplates.presetShapeId("corpunk:left_arm", null));
        assertEquals("corpunk:arm_left", LimbTemplates.presetShapeId("corpunk:left_arm", "  "));
    }

    /** A pack that wrote {@code "ref": ""} meant "I did not say", not "resolve to nothing". */
    @Test
    void ablankRefIsNotARef() {
        LimbTemplates.replace(Map.of("corpunk:left_arm", "   "));

        assertEquals("corpunk:arm_left", LimbTemplates.presetShapeId("corpunk:left_arm", null));
        assertEquals(0, LimbTemplates.refs().size());
    }

    @Test
    void theTableIsACopySoACallerCannotRewriteIt() {
        LimbTemplates.replace(Map.of("corpunk:left_arm", "corpunk:arm_left"));

        assertEquals(1, LimbTemplates.refs().size());
        LimbTemplates.clear();
        assertEquals(0, LimbTemplates.refs().size());
    }

    @Test
    void thePresetLookupIsTotalAndHandsBackTheShapeTableItWasGiven() {
        LimbShape arm = LimbShape.of("corpunk:arm_left", Set.of(Voxel.ZERO), Voxel.ZERO, List.of());

        assertSame(arm, LimbTemplates.presetLookup(id -> arm).apply("corpunk:arm_left"));
        assertNull(LimbTemplates.presetLookup(id -> arm).apply(null));
        assertNull(LimbTemplates.presetLookup(null).apply("corpunk:arm_left"));
    }
}

package dev.utf28.corpunk.core.anatomy;

import dev.utf28.corpunk.core.limb.BodySocket;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The procedural rung has one hard job: never hand the player a corpse with nothing on it. Everything
 * else here is about the quality of the guess - bands must be contiguous so any point a sword can reach
 * belongs to a limb, the numbers must scale with the box instead of stalling at player size, and two
 * servers must derive the same spec, because limb ids and shape digests end up in saved NBT.
 */
class FallbackFactoryTest {

    private static final int MAX_EDGE = 16;

    /** The player's own box, which {@code generic_humanoid.json} was authored against. */
    private static final FallbackFactory.Box PLAYER = FallbackFactory.Box.of(0.6, 1.9, 0.6);
    /** A cow: 1.4 tall on a 0.9 wide box, so shorter relative to its girth than any humanoid. */
    private static final FallbackFactory.Box COW = FallbackFactory.Box.of(0.9, 1.4, 0.9);

    private static AnatomySpec procedural(String id, FallbackFactory.Box box) {
        return FallbackFactory.procedural(id, box, MAX_EDGE);
    }

    private static AnatomySpec.LimbSpec part(AnatomySpec spec, String socket) {
        AnatomySpec.LimbSpec found = spec.bySocket(BodySocket.of(socket));
        assertTrue(found != null, "no " + socket + " in " + spec.parts());
        return found;
    }

    private static double mass(AnatomySpec spec, String socket) {
        return part(spec, socket).baseAttributes().getOrDefault("corpunk:mass", -1.0);
    }

    @Test
    void aPlayerSizedGuessCarriesTheAuthoredMasses() {
        AnatomySpec spec = procedural("minecraft:player", PLAYER);

        assertEquals(6, spec.parts().size());
        assertEquals(2.4, mass(spec, "head"), 0.001);
        assertEquals(14.0, mass(spec, "torso"), 0.001, "the reference box means scale 1.0, so a guessed"
                + " body and an authored one must state the same numbers");
        assertEquals(3.1, mass(spec, "arm_l"), 0.001);
        assertEquals(4.6, mass(spec, "leg_l"), 0.001);
        assertClose(List.of(0.0, 1.71, 0.0), part(spec, "head").hitCenter(), 0.001, "head centre");
        assertClose(List.of(-0.31, 1.18, 0.0), part(spec, "arm_l").hitCenter(), 0.001, "arm centre");
        assertClose(List.of(-0.12, 0.38, 0.0), part(spec, "leg_l").hitCenter(), 0.001, "leg centre");
    }

    /**
     * Duplicate sockets would lose a limb silently: {@code ResolutionLadder.inherit} keys parts by
     * socket, so the second one never reaches the grid.
     */
    @Test
    void everyPartOccupiesItsOwnSocketAndItsOwnLimbType() {
        for (FallbackFactory.Box box : List.of(PLAYER, COW, FallbackFactory.Box.of(1.0, 0.4, 1.0))) {
            AnatomySpec spec = procedural("minecraft:test", box);
            Set<BodySocket> sockets = new HashSet<>();
            Set<String> limbs = new HashSet<>();
            for (AnatomySpec.LimbSpec p : spec.parts()) {
                assertTrue(sockets.add(p.socket()), p.socket() + " declared twice on " + box);
                assertTrue(limbs.add(p.limb().asString()), p.limb() + " declared twice on " + box);
            }
        }
    }

    /**
     * The reason hit boxes are bands rather than a silhouette guess: {@code LimbHitMapper} must answer
     * for any point on the body, and a gap between torso and legs would silently miss.
     */
    @Test
    void theBandsCoverTheWholeBodyWithNoUntouchableGap() {
        for (FallbackFactory.Box box : List.of(PLAYER, COW, FallbackFactory.Box.of(1.0, 0.4, 1.0),
                FallbackFactory.Box.of(3.0, 8.0, 3.0))) {
            AnatomySpec spec = procedural("minecraft:test", box);
            for (AnatomySpec.LimbSpec p : spec.parts()) {
                assertTrue(p.hitRadius().get(1) > 0, p.socket() + " is flat, so it can never be hit");
            }
            double step = box.height() / 200.0;
            for (double y = 0; y <= box.height() + 1e-9; y += step) {
                assertTrue(reaches(spec, y), "nothing on " + FallbackFactory.planFor(box) + " covers y="
                        + Math.round(y * 1000.0) / 1000.0 + " of a " + box.height() + " tall body");
            }
        }
    }

    /** A hit at the body's centre line must land somewhere, not only at x=z=0 of a tall giant. */
    @Test
    void theWidestPointOfEveryBandIsReachable() {
        AnatomySpec spec = procedural("minecraft:cow", COW);

        for (AnatomySpec.LimbSpec p : spec.parts()) {
            assertTrue(p.hitRadius().get(0) > 0 && p.hitRadius().get(2) > 0, p.socket() + " has no girth");
        }
    }

    private static boolean reaches(AnatomySpec spec, double y) {
        for (AnatomySpec.LimbSpec p : spec.parts()) {
            double centre = p.hitCenter().get(1);
            double half = p.hitRadius().get(1);
            if (y >= centre - half - 1e-6 && y <= centre + half + 1e-6) return true;
        }
        return false;
    }

    @Test
    void planFollowsProportionNotJustHeight() {
        assertEquals(FallbackFactory.PLAN_BIPED, FallbackFactory.planFor(PLAYER));
        assertEquals(FallbackFactory.PLAN_BIPED, FallbackFactory.planFor(FallbackFactory.Box.of(0.6, 2.9, 0.6)));
        assertEquals(FallbackFactory.PLAN_QUADRUPED, FallbackFactory.planFor(COW));
        assertEquals(FallbackFactory.PLAN_BLOB, FallbackFactory.planFor(FallbackFactory.Box.of(1.0, 0.4, 1.0)));

        AnatomySpec cow = procedural("minecraft:cow", COW);
        assertEquals(4, cow.parts().stream().filter(p -> p.socket().id().startsWith("leg_")).count(),
                "a quadruped keeps four legs");
        assertNull(cow.bySocket(BodySocket.ARM_L), "a cow has no arms to detach");
        assertEquals(List.of("corpunk:front_left_leg", "corpunk:front_right_leg", "corpunk:back_left_leg",
                "corpunk:back_right_leg"), cow.parts().stream()
                .filter(p -> p.socket().id().startsWith("leg_")).map(p -> p.limb().asString()).toList());
        assertTrue(part(cow, "head").hitCenter().get(2) > 0,
                "+Z is the direction the entity faces, so the head belongs at the front");
    }

    @Test
    void evenADegenerateBoxStillHasMeat() {
        AnatomySpec spec = procedural("minecraft:nothing", FallbackFactory.Box.of(0, 0, 0));

        assertTrue(spec.parts().size() >= 2, String.valueOf(spec.parts()));
        assertEquals(List.of(1, 1, 1), spec.cavity(), "a zero box still needs one cell to harvest");
        assertEquals(0, spec.parts().stream().filter(p -> p.hitRadius().stream().anyMatch(r -> r <= 0)).count());
    }

    @Test
    void aBiggerBodyIsProportionallyBiggerNotAStretchedPlayer() {
        AnatomySpec small = procedural("minecraft:zombie", FallbackFactory.Box.of(0.8, 1.6, 0.8));
        AnatomySpec large = procedural("minecraft:zombie", FallbackFactory.Box.of(1.6, 3.2, 1.6));

        for (String socket : List.of("head", "torso", "arm_l", "leg_l")) {
            assertClose(scale(part(small, socket).hitCenter(), 2.0), part(large, socket).hitCenter(), 0.02,
                    socket + " centre");
            assertClose(scale(part(small, socket).hitRadius(), 2.0), part(large, socket).hitRadius(), 0.02,
                    socket + " radius");
        }
        assertEquals(mass(small, "torso") * 8, mass(large, "torso"), 0.05,
                "mass tracks volume, so a body with twice every dimension is eight times the meat");
    }

    @Test
    void theCavityIsCarvedFromTheTorsoAndStaysInsideTheGrid() {
        assertEquals(List.of(5, 6, 3), procedural("minecraft:player", PLAYER).cavity());
        assertEquals(List.of(7, 5, 6), procedural("minecraft:cow", COW).cavity());

        List<Integer> giant = procedural("minecraft:titan", FallbackFactory.Box.of(20, 40, 20)).cavity();
        assertTrue(giant.stream().allMatch(d -> d >= 1 && d <= MAX_EDGE),
                "a 40-tall body must still fit the configured grid: " + giant);
    }

    @Test
    void twiceOnTheSameBoxIsTheSameSpec() {
        assertEquals(procedural("mod:beast", COW), procedural("mod:beast", COW),
                "a spec that drifts between calls would make two servers disagree about one corpse");
    }

    @Test
    void aGeneratedIdCannotBeMistakenForAFile() {
        AnatomySpec spec = procedural("OtherMod:Cyber_Zombie", COW);

        assertEquals("corpunk:procedural/othermod/cyber_zombie", spec.id());
        assertEquals(Integer.MAX_VALUE, spec.priority(), "a guess must never outrank an authored spec");
        assertEquals("", spec.fallback(), "a derived body has no ancestor to inherit from");
        assertTrue(spec.entityTypes().isEmpty(), "it describes nothing that a pack declared");
        assertTrue(spec.parts().stream().allMatch(p -> p.shapeRef().isEmpty()),
                "a derived body has no baked shape to reference yet");
        assertTrue(spec.parts().stream().allMatch(p -> p.derive().equals(List.of("collision"))));
        assertEquals(List.of("torso_core"), spec.cavityConnectors());
    }

    @Test
    void anUnknownEntityWithoutAnIdIsStillDescribed() {
        AnatomySpec spec = procedural(null, PLAYER);

        assertEquals("corpunk:procedural/unknown/biped", spec.id());
        assertEquals(6, spec.parts().size());
    }

    private static List<Double> scale(List<Double> v, double factor) {
        return v.stream().map(d -> d * factor).toList();
    }

    private static void assertClose(List<Double> expected, List<Double> actual, double tolerance, String what) {
        assertEquals(expected.size(), actual.size(), what);
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(expected.get(i), actual.get(i), tolerance,
                    what + " axis " + i + ": expected " + expected + " found " + actual);
        }
    }
}

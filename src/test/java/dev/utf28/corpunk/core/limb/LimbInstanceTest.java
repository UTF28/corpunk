package dev.utf28.corpunk.core.limb;

import dev.utf28.corpunk.core.decay.DecayModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link LimbInstance} is the value that travels through the whole mod: item NBT, capability, network
 * snapshot, graft math. Its copy-on-write and identity rules are load-bearing for save/load.
 */
class LimbInstanceTest {

    private static final LimbId ARM = LimbId.parse("corpunk:left_arm");

    private static LimbInstance limb(UUID id, Map<String, Double> attrs, double vitality) {
        return new LimbInstance(id, ARM, "corpunk:arm_left", LimbAttributes.of(attrs), vitality,
                Origin.unknown(), 0L, Set.of("corpunk:limb"));
    }

    private static LimbInstance fresh(Map<String, Double> attrs, double vitality) {
        return limb(UUID.nameUUIDFromBytes(("limb-" + attrs + '-' + vitality).getBytes()), attrs, vitality);
    }

    @Test
    void withMethodsReturnCopiesAndLeaveTheOriginalAlone() {
        LimbInstance original = fresh(Map.of("corpunk:mass", 3.0), 1.0);

        LimbInstance wounded = original.withVitality(0.4);
        assertEquals(1.0, original.vitality(), 1.0e-9, "the value type must not mutate in place");
        assertEquals(0.4, wounded.vitality(), 1.0e-9);
        assertEquals(original.id(), wounded.id(), "a decayed limb is still the same object");

        LimbInstance heavier = original.withAttribute("corpunk:mass", 9.0);
        assertEquals(3.0, original.attributes().get("corpunk:mass", -1.0), 1.0e-9);
        assertEquals(9.0, heavier.attributes().get("corpunk:mass", -1.0), 1.0e-9);

        LimbInstance relabelled = original.withId(UUID.nameUUIDFromBytes("other".getBytes()));
        assertNotEquals(original.id(), relabelled.id());
        assertEquals(original.limbId(), relabelled.limbId(), "only the instance uuid changed");

        LimbInstance stamped = original.withCreatedGameTime(123_456L);
        assertEquals(0L, original.createdGameTime());
        assertEquals(123_456L, stamped.createdGameTime());
    }

    @Test
    void equalityIsInstanceIdentityNotContent() {
        UUID id = UUID.nameUUIDFromBytes("same-limb".getBytes());
        LimbInstance fesh = limb(id, Map.of("corpunk:mass", 3.0), 1.0);
        LimbInstance rotted = fesh.withVitality(0.1)
                .withAttribute("corpunk:mass", 0.5)
                .withCreatedGameTime(9_999L);

        assertEquals(fesh, rotted, "the same physical limb decayed is still the same limb");
        assertEquals(fesh.hashCode(), rotted.hashCode());

        assertNotEquals(fesh, limb(UUID.nameUUIDFromBytes("other-limb".getBytes()),
                Map.of("corpunk:mass", 3.0), 1.0));
    }

    @Test
    void deterministicIdMakesRepeatableHarvests() {
        UUID first = LimbInstance.deterministicId("corpunk:corpse-1", List.of("zombie", "left_arm"));
        assertEquals(first, LimbInstance.deterministicId("corpunk:corpse-1",
                List.of("zombie", "left_arm")),
                "re-identifying a corpse must not fabricate a second copy of the same limb");

        assertEquals(first, LimbInstance.deterministicId("corpunk:corpse-1",
                List.of("ZOMBIE", "LEFT_ARM")), "components are case-folded");
        assertNotEquals(first, LimbInstance.deterministicId("corpunk:corpse-2",
                List.of("zombie", "left_arm")));
        assertNotEquals(first, LimbInstance.deterministicId("corpunk:corpse-1",
                List.of("left_arm", "zombie")), "component order is part of the identity");
        assertNotEquals(first, LimbInstance.deterministicId("corpunk:corpse-1x",
                List.of("zombie", "left_arm")), "namespace cannot bleed into the first component");
    }

    @Test
    void qualityIsAttributeSumWeightedByVitality() {
        LimbInstance strong = fresh(Map.of("corpunk:mass", 4.0, "corpunk:grip", 2.0), 1.0);
        assertEquals(6.0, strong.quality(), 1.0e-9);
        assertEquals(3.0, strong.withVitality(0.5).quality(), 1.0e-9,
                "a dead arm is half as good as a living one");
        assertEquals(0.0, strong.withVitality(0.0).quality(), 1.0e-9);
        assertEquals(strong.quality(),
                fresh(Map.of("corpunk:mass", 4.0, "corpunk:grip", 2.0), 1.0).quality(),
                "quality is a pure function, so both clients agree in tooltips");
    }

    @Test
    void negativeAttributesDoNotSubtractFromQuality() {
        LimbInstance mixed = fresh(Map.of("corpunk:mass", 5.0, "corpunk:curse", -3.0), 1.0);
        assertEquals(5.0, mixed.quality(), 1.0e-9,
                "drawbacks are surfaced separately rather than hidden inside a composite score");
        assertTrue(mixed.attributes().has("corpunk:curse"));
    }

    @Test
    void vitalityIsClampedToTheUnitInterval() {
        assertEquals(1.0, fresh(Map.of(), 5.0).vitality(), 1.0e-9);
        assertEquals(0.0, fresh(Map.of(), -2.0).vitality(), 1.0e-9);
        assertEquals(0.0, fresh(Map.of(), Double.NaN).vitality(), 1.0e-9,
                "NaN from a bad datapack must not poison every downstream multiply");
        assertEquals(0.0, fresh(Map.of(), Double.POSITIVE_INFINITY).withVitality(Double.NaN).vitality(), 1.0e-9);
    }

    @Test
    void shapeIdDefaultsToTheLimbId() {
        LimbInstance implicit = new LimbInstance(UUID.randomUUID(), ARM, null,
                LimbAttributes.EMPTY, 1.0, Origin.unknown(), 0L, Set.of());
        assertEquals("corpunk:left_arm", implicit.shapeId(),
                "anatomy specs may omit shape.ref; the limb id is then the shape id");
    }

    @Test
    void tagsAreUnmodifiableViews() {
        LimbInstance tagged = new LimbInstance(UUID.randomUUID(), ARM, "corpunk:arm_left",
                LimbAttributes.of(Map.of("corpunk:mass", 1.0)), 1.0, Origin.unknown(), 0L,
                Set.of("corpunk:limb", "corpunk:flesh"));

        assertTrue(tagged.hasTag("corpunk:flesh"));
        assertFalse(tagged.hasTag("corpunk:mechanical"));
        assertEquals(2, tagged.tags().size());
        assertThrows(UnsupportedOperationException.class,
                () -> tagged.tags().add("corpunk:injected"));
    }

    @Test
    void attributesAreImmutableValueObjects() {
        LimbAttributes base = LimbAttributes.of(Map.of("corpunk:mass", 3.0));
        LimbAttributes extended = base.with("corpunk:grip", 1.5);

        assertEquals(1, base.size());
        assertEquals(2, extended.size());
        assertEquals(0.0, base.get("corpunk:grip", 0.0), 1.0e-9);
        assertFalse(base.has("corpunk:grip"));

        LimbAttributes merged = base.merged(LimbAttributes.of(Map.of("corpunk:mass", 7.0)));
        assertEquals(7.0, merged.get("corpunk:mass", -1.0), 1.0e-9, "the newer value wins in a merge");
        assertEquals(3.0, base.get("corpunk:mass", -1.0), 1.0e-9);
        assertEquals(0, LimbAttributes.EMPTY.size());
    }

    @Test
    void factoryProducesADistinctInstanceEachCall() {
        LimbInstance a = LimbInstance.of(ARM, "corpunk:arm_left",
                LimbAttributes.of(Map.of("corpunk:mass", 3.0)), Set.of("corpunk:limb"));
        LimbInstance b = LimbInstance.of(ARM, "corpunk:arm_left",
                a.attributes(), Set.of("corpunk:limb"));

        assertNotEquals(a.id(), b.id(), "two arms off the same corpse are still two physical objects");
        assertEquals(a.limbId(), b.limbId());
        assertEquals(a.attributes().asMap(), b.attributes().asMap());
        assertEquals(1.0, a.vitality(), 1.0e-9, "freshly harvested meat starts alive");
        assertTrue(a.hasTag("corpunk:limb"));
    }

    @Test
    void nullCollectionsBecomeEmptyOnes() {
        LimbInstance sparse = new LimbInstance(UUID.randomUUID(), ARM, "corpunk:arm_left",
                null, 1.0, null, 0L, null);
        assertEquals(0, sparse.attributes().size());
        assertEquals(0, sparse.tags().size());
        assertEquals(Origin.unknown(), sparse.origin());
    }

    private static final DecayModel.Params FLESH = DecayModel.Params.zombieArm();
    private static final long NOW = 1_700_000_000_000L;

    @Test
    void theFirstSettleGivesALegacyLimbABaselineWithoutChargingIt() {
        LimbInstance legacy = fresh(Map.of(), 0.8);
        assertEquals(0L, legacy.settledAtMillis(), "nothing has priced this limb yet");

        LimbInstance settled = legacy.settle(NOW, FLESH);
        assertEquals(0.8, settled.vitality(), 1.0e-9,
                "an old limb cannot say how long it has been rotting, and guessing would rob or gift the player");
        assertEquals(NOW, settled.settledAtMillis());
    }

    @Test
    void settlingTwiceAtTheSameInstantChargesNothing() {
        LimbInstance once = fresh(Map.of(), 1.0).settle(NOW, FLESH).settle(NOW + 600_000L, FLESH);
        LimbInstance twice = once.settle(NOW + 600_000L, FLESH);

        assertEquals(once.vitality(), twice.vitality(), 1.0e-12, "looking at a limb must not rot it");
        assertEquals(once.settledAtMillis(), twice.settledAtMillis());
    }

    @Test
    void aClockBehindTheBaselineMovesNothing() {
        LimbInstance settled = fresh(Map.of(), 1.0).settle(NOW, FLESH);
        LimbInstance behind = settled.settle(NOW - 600_000L, FLESH);

        assertEquals(settled.vitality(), behind.vitality(), 1.0e-12, "meat does not un-rot");
        assertEquals(NOW, behind.settledAtMillis(),
                "dragging the baseline back would charge the same span again when the clock catches up");
    }

    @Test
    void twoSettlementsChargeTheSameAsOne() {
        long half = (long) FLESH.halfLifeMillis();
        LimbInstance stepped = fresh(Map.of(), 1.0).settle(NOW, FLESH)
                .settle(NOW + half / 2, FLESH)
                .settle(NOW + half, FLESH);
        LimbInstance direct = fresh(Map.of(), 1.0).settle(NOW, FLESH).settle(NOW + half, FLESH);

        assertEquals(0.5, stepped.vitality(), 1.0e-9);
        assertEquals(direct.vitality(), stepped.vitality(), 1.0e-9,
                "however often a limb is looked at, the same span costs the same");
    }

    @Test
    void anInstalledLimbSpoilsQuickerThanOneInABag() {
        LimbInstance bag = fresh(Map.of(), 1.0).settle(NOW, FLESH).settle(NOW + 600_000L, FLESH, false);
        LimbInstance host = fresh(Map.of(), 1.0).settle(NOW, FLESH).settle(NOW + 600_000L, FLESH, true);
        assertTrue(host.vitality() < bag.vitality(),
                "installation is a wound; an attached limb must spoil quicker than one in a bag");
    }

    @Test
    void anUnpricedLimbIsLeftExactlyAsItWas() {
        LimbInstance legacy = fresh(Map.of(), 0.8);
        LimbInstance untouched = legacy.settle(NOW, null);
        assertEquals(0.8, untouched.vitality(), 1.0e-9);
        assertEquals(0L, untouched.settledAtMillis(), "a missing curve is not a reason to invent a baseline");
    }

    @Test
    void writingVitalityByHandKeepsTheBaseline() {
        LimbInstance settled = fresh(Map.of(), 1.0).settle(NOW, FLESH);
        assertEquals(NOW, settled.withVitality(0.3).settledAtMillis(),
                "a hand-written number is still a reading taken at the baseline, not a new one");
    }
}

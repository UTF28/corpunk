package dev.utf28.corpunk.core.attr;

import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.Origin;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The detach-exactness invariant lives here: one aggregated modifier per (host, forge attribute),
 * keyed by a deterministic uuid. Break it and removing one arm wipes the other arm's bonus.
 */
class GraftMathTest {

    private static final UUID HOST = UUID.nameUUIDFromBytes("host-player".getBytes());

    /** mass maps 1:1 onto limb_mass, grip is doubled onto grip_strength, charm is flavour-only. */
    private static final class StubBridge implements AttributeBridge {
        private final Map<String, AttributeDef> defs = new java.util.LinkedHashMap<>();

        StubBridge() {
            defs.put("corpunk:mass", AttributeDef.toForge("corpunk:mass", "corpunk:limb_mass", 1.0, 0));
            defs.put("corpunk:grip", AttributeDef.toForge("corpunk:grip", "corpunk:grip_strength", 2.0, 0));
            defs.put("corpunk:charm", AttributeDef.flavour("corpunk:charm"));
            defs.put("corpunk:vessel_caliber",
                    AttributeDef.toForge("corpunk:vessel_caliber", "corpunk:limb_mass", 0.0, 0));
        }

        @Override
        public Map<String, AttributeDef> definitions() {
            return defs;
        }

        @Override
        public List<String> forgeKeys() {
            return List.of("corpunk:limb_mass", "corpunk:grip_strength");
        }
    }

    private static LimbInstance limb(String path, Map<String, Double> attrs, double vitality) {
        UUID id = LimbInstance.deterministicId("corpunk:harvest", List.of(path));
        return new LimbInstance(id, LimbId.parse("corpunk:" + path), "corpunk:" + path + "_shape",
                LimbAttributes.of(attrs), vitality, Origin.unknown(), 0L, Set.of("corpunk:limb"));
    }

    @Test
    void modifierUuidIsDeterministicAndScopedToHostAndAttribute() {
        assertEquals(GraftMath.modifierUuid(HOST, "corpunk:limb_mass"),
                GraftMath.modifierUuid(HOST, "corpunk:limb_mass"));
        assertNotEquals(GraftMath.modifierUuid(HOST, "corpunk:limb_mass"),
                GraftMath.modifierUuid(HOST, "corpunk:grip_strength"));
        assertNotEquals(GraftMath.modifierUuid(HOST, "corpunk:limb_mass"),
                GraftMath.modifierUuid(UUID.nameUUIDFromBytes("other".getBytes()), "corpunk:limb_mass"));
    }

    @Test
    void aggregateAppliesScaleAndVitality() {
        StubBridge bridge = new StubBridge();
        LimbInstance left = limb("left_arm", Map.of("corpunk:mass", 3.0, "corpunk:grip", 1.0), 1.0);

        Map<String, Double> single = GraftMath.aggregate(List.of(left), bridge);
        assertEquals(3.0, single.get("corpunk:limb_mass"), 1.0e-9);
        assertEquals(2.0, single.get("corpunk:grip_strength"), 1.0e-9, "scale 2.0 must be applied");

        LimbInstance halfDead = limb("left_arm", Map.of("corpunk:mass", 3.0), 0.5);
        assertEquals(1.5, GraftMath.aggregate(List.of(halfDead), bridge)
                .get("corpunk:limb_mass"), 1.0e-9);
    }

    @Test
    void flavourAndZeroScaleAttributesContributeNothing() {
        StubBridge bridge = new StubBridge();
        LimbInstance pretty = limb("head",
                Map.of("corpunk:charm", 9.0, "corpunk:vessel_caliber", 5.0), 1.0);

        assertTrue(GraftMath.aggregate(List.of(pretty), bridge).isEmpty(),
                "forgeKey == null and scale == 0 must both be skipped");
        assertFalse(bridge.def("corpunk:charm").contributes());
        assertFalse(bridge.def("corpunk:vessel_caliber").contributes());
        assertEquals(0, GraftMath.planFor(pretty, bridge).size(),
                "a flavour key and a zero-scale key must both drop out of the plan entirely");
    }

    @Test
    void removingOneLimbLeavesTheOtherExactlyAsIfItWereAlone() {
        StubBridge bridge = new StubBridge();
        LimbInstance left = limb("left_arm", Map.of("corpunk:mass", 3.0, "corpunk:grip", 1.0), 1.0);
        LimbInstance right = limb("right_arm", Map.of("corpunk:mass", 2.0, "corpunk:grip", 0.5), 1.0);

        // The host-side model: one modifier per forge attribute, value rewritten from the aggregate.
        Map<String, Double> host = new java.util.HashMap<>();
        java.util.function.BiConsumer<List<LimbInstance>, Void> refresh = (installed, ignored) -> {
            host.clear();
            host.putAll(GraftMath.aggregate(installed, bridge));
        };

        refresh.accept(List.of(left, right), null);
        assertEquals(5.0, host.get("corpunk:limb_mass"), 1.0e-9);
        assertEquals(3.0, host.get("corpunk:grip_strength"), 1.0e-9);

        refresh.accept(List.of(right), null);
        Map<String, Double> alone = GraftMath.aggregate(List.of(right), bridge);
        assertEquals(alone, host, "detach must be indistinguishable from having only installed the survivor");
        assertEquals(2.0, host.get("corpunk:limb_mass"), 1.0e-9);
    }

    @Test
    void detachingEverythingClearsEveryModifier() {
        StubBridge bridge = new StubBridge();
        List<LimbInstance> installed = List.of(
                limb("left_arm", Map.of("corpunk:mass", 3.0), 1.0),
                limb("right_arm", Map.of("corpunk:mass", 2.0), 1.0));

        assertFalse(GraftMath.aggregate(installed, bridge).isEmpty());
        assertEquals(Map.of(), GraftMath.aggregate(List.of(), bridge));
        assertEquals(Map.of(), GraftMath.operationsFor(List.of(), bridge));
    }

    @Test
    void planCarriesTheLimbInstanceUuidAsProvenanceOnly() {
        StubBridge bridge = new StubBridge();
        LimbInstance left = limb("left_arm", Map.of("corpunk:mass", 3.0, "corpunk:grip", 1.0), 1.0);
        List<ModifierPlan> plans = GraftMath.planFor(left, bridge);

        assertEquals(2, plans.size());
        for (ModifierPlan plan : plans) {
            assertEquals(left.id(), plan.limbId(),
                    "the limb uuid belongs in the plan, never as the host modifier uuid");
            assertNotEquals(left.id(), GraftMath.modifierUuid(HOST, plan.forgeKey()));
            assertTrue(plan.value() > 0.0);
            assertTrue(plan.sourceKey().startsWith("corpunk:"));
        }
    }

    @Test
    void operationsAreReportedPerForgeAttribute() {
        StubBridge bridge = new StubBridge();
        LimbInstance left = limb("left_arm", Map.of("corpunk:mass", 3.0, "corpunk:grip", 1.0), 1.0);
        Map<String, Integer> ops = GraftMath.operationsFor(List.of(left), bridge);

        assertEquals(0, ops.get("corpunk:limb_mass"));
        assertEquals(0, ops.get("corpunk:grip_strength"));
        assertFalse(ops.containsKey("corpunk:charm"));
    }

    @Test
    void clampedDefinitionsBoundTheirContribution() {
        AttributeDef capped = AttributeDef.toForge("corpunk:mass", "corpunk:limb_mass", 1.0, 0)
                .clamped(0.0, 1.5);
        assertEquals(1.5, capped.contribute(10.0, 1.0), 1.0e-9);
        assertEquals(0.0, new AttributeDef("corpunk:mass", "corpunk:limb_mass", -1.0, 0, 0.0, 1.5)
                .contribute(1.0, 1.0), 1.0e-9);
    }

    @Test
    void deadLimbContributesZero() {
        StubBridge bridge = new StubBridge();
        LimbInstance dead = limb("left_arm", Map.of("corpunk:mass", 3.0), 0.0);
        assertEquals(0.0, GraftMath.aggregate(List.of(dead), bridge)
                .getOrDefault("corpunk:limb_mass", -1.0), 1.0e-9);
    }
}

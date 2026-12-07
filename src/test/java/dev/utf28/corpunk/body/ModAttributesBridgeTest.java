package dev.utf28.corpunk.body;

import dev.utf28.corpunk.core.attr.AttributeDef;
import dev.utf28.corpunk.core.attr.GraftMath;
import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.registry.ModAttributes;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The grafting table, read as data. Nothing else in the mod repeats these numbers, so this is the only
 * place that can notice a row pointing at an attribute nobody registers, a scale that turned a kilogram into
 * a tonne, or a clamp that swallowed a curse.
 */
class ModAttributesBridgeTest {

    private static final ModAttributesBridge BRIDGE = ModAttributesBridge.INSTANCE;

    private static LimbInstance limb(String path, Map<String, Double> attributes, double vitality) {
        return new LimbInstance(UUID.nameUUIDFromBytes(path.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                LimbId.parse("corpunk:" + path), "corpunk:test", LimbAttributes.of(attributes), vitality,
                null, 0L, Set.of());
    }

    @Test
    void everyKeyTheBridgeClaimsHasADefinition() {
        for (String key : ModAttributesBridge.KEYS) {
            AttributeDef def = BRIDGE.def(key);
            assertTrue(def != null, key + " is listed in KEYS but resolves to nothing");
            assertEquals(key, def.key(), "a row whose key field disagrees with its map entry never matches");
        }
        assertEquals(ModAttributesBridge.KEYS, java.util.List.copyOf(
                new java.util.TreeSet<>(BRIDGE.definitions().keySet())), "the table and its declared key"
                + " list drifted apart");
    }

    @Test
    void eachDatapackKeyMapsToTheExpectedHostAttribute() {
        assertEquals(ModAttributes.id(ModAttributes.LIMB_MASS), BRIDGE.def("corpunk:mass").forgeKey());
        assertEquals(ModAttributes.id(ModAttributes.GRIP_STRENGTH), BRIDGE.def("corpunk:grip").forgeKey());
        assertEquals(ModAttributes.id(ModAttributes.NERVE_CONDUCTIVITY),
                BRIDGE.def("corpunk:nerve_density").forgeKey());
        assertEquals(ModAttributes.id(ModAttributes.MANA_CONDUIT),
                BRIDGE.def("corpunk:mana_conduit").forgeKey());
        for (String key : ModAttributesBridge.KEYS) {
            AttributeDef def = BRIDGE.def(key);
            if (!def.contributes()) continue;
            assertEquals(1.0, def.scale(), 1e-9, key + " must not rescale: the datapack numbers are the"
                    + " host units");
            assertEquals(AttributeDef.ADD_VALUE, def.operation(), key + " is added, never multiplied, so a"
                    + " stack of limbs cannot compound");
        }
    }

    /** Vessel caliber is a real datapack number with no host meaning until the circulation systems land. */
    @Test
    void vesselCaliberIsFlavourAndChangesNothing() {
        AttributeDef vessel = BRIDGE.def("corpunk:vessel_caliber");
        assertNull(vessel.forgeKey());
        assertFalse(vessel.contributes());
        assertEquals(List.of(), GraftMath.planFor(limb("torso",
                Map.of("corpunk:vessel_caliber", 0.4), 1.0), BRIDGE),
                "a flavour row must not reach the host");
    }

    /**
     * The clamp is a per-limb ceiling, not a host ceiling: {@code RangedAttribute} handles the host, and a
     * single 5000 kg arm is nonsense the table has to stop before it becomes the aggregate.
     */
    @Test
    void clampsCapOneLimbsSlice() {
        assertEquals(4096.0, BRIDGE.def("corpunk:mass").contribute(5000.0, 1.0), 1e-9);
        assertEquals(-1024.0, BRIDGE.def("corpunk:grip").contribute(-5000.0, 1.0), 1e-9,
                "a cursed limb drains grip, but no more than the attribute can hold");
        assertEquals(-2.0, BRIDGE.def("corpunk:grip").contribute(-4.0, 0.5), 1e-9,
                "vitality halves the damage as it halves the gain");
        AttributeDef mass = BRIDGE.def("corpunk:mass");
        assertTrue(mass.contribute(3.4, 1.0) >= mass.min() && mass.contribute(3.4, 1.0) <= mass.max(),
                "an in-range value must pass through the clamp untouched");
    }

    /** A pack written for a future version may name attributes this build does not know. */
    @Test
    void unknownAndNullKeysResolveToNothing() {
        assertNull(BRIDGE.def("corpunk:charm"));
        assertNull(BRIDGE.def(null));
        assertEquals(List.of(), GraftMath.planFor(limb("torso", Map.of("corpunk:charm", 9.0), 1.0), BRIDGE),
                "an attribute nobody mapped must be skipped, not guessed");
    }

    @Test
    void theTableCannotBeEditedThroughTheInterface() {
        assertThrows(UnsupportedOperationException.class, () -> BRIDGE.definitions().put("corpunk:x",
                AttributeDef.flavour("corpunk:x")));
    }

    /** GraftMath plus this table, which is the pairing the game actually uses. */
    @Test
    void aggregateSumsOnlyContributingRows() {
        LimbInstance arm = limb("arm_left", Map.of("corpunk:mass", 3.4, "corpunk:nerve_density", 0.88,
                "corpunk:vessel_caliber", 0.18), 1.0);
        LimbInstance leg = limb("leg_left", Map.of("corpunk:mass", 4.6, "corpunk:grip", -1.0), 0.5);

        Map<String, Double> sums = GraftMath.aggregate(List.of(arm, leg), BRIDGE);

        assertEquals(Set.of(ModAttributes.id(ModAttributes.LIMB_MASS),
                        ModAttributes.id(ModAttributes.NERVE_CONDUCTIVITY),
                        ModAttributes.id(ModAttributes.GRIP_STRENGTH)),
                sums.keySet(), "vitality must scale the leg's slice and vessel caliber must stay out");
        assertEquals(5.7, sums.get(ModAttributes.id(ModAttributes.LIMB_MASS)), 1e-9);
        assertEquals(0.88, sums.get(ModAttributes.id(ModAttributes.NERVE_CONDUCTIVITY)), 1e-9);
        assertEquals(-0.5, sums.get(ModAttributes.id(ModAttributes.GRIP_STRENGTH)), 1e-9);
        assertEquals(Set.of(AttributeDef.ADD_VALUE),
                new java.util.HashSet<>(GraftMath.operationsFor(List.of(arm, leg), BRIDGE).values()));
        assertEquals(2, GraftMath.planFor(arm, BRIDGE).size(),
                "the arm's plan lists mass and nerve, and skips the flavour row");
    }
}

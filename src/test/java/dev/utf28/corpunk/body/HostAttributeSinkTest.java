package dev.utf28.corpunk.body;

import dev.utf28.corpunk.core.attr.AttributeDef;
import dev.utf28.corpunk.core.attr.GraftMath;
import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.registry.ModAttributes;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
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
 * The promise ADR-0005 makes to a server: a graft can be taken back off. Every case here runs against a
 * bare {@link AttributeMap} built from locally constructed attributes, which is possible because
 * {@code AttributeMap(AttributeSupplier)} is public on 1.20.1 - so the invariant that matters most at 4am
 * (nobody left a hidden +400 kg on a player) is checked in {@code ./gradlew test} rather than only in game.
 *
 * <p>What this cannot check offline is persistence: {@code AttributeInstance#save()} resolves the attribute
 * through {@code BuiltInRegistries}, so the "transient modifiers never reach the entity's NBT" half of the
 * promise is an L3 case in {@code docs/test/测试规范.md} §5.
 */
class HostAttributeSinkTest {

    private static final UUID HOST = UUID.fromString("00000000-0000-0000-0000-00000000000a");

    private final Attribute limbMass = attribute(ModAttributes.LIMB_MASS, 10.0);
    private final Attribute grip = attribute(ModAttributes.GRIP_STRENGTH, 0.0);
    private final Attribute nerve = attribute(ModAttributes.NERVE_CONDUCTIVITY, 1.0);
    private final Attribute mana = attribute(ModAttributes.MANA_CONDUIT, 0.0);

    private AttributeMap map;
    private HostAttributeSink.Resolver resolver;

    @BeforeEach
    void buildBody() {
        // A supplier is the only way an attribute exists on a body, so an unattached one must be skipped
        // rather than invented - which is exactly what a mob that another mod stripped would look like.
        map = new AttributeMap(AttributeSupplier.builder().add(limbMass).add(nerve).build());
        Map<String, Attribute> byKey = Map.of(
                ModAttributes.id(ModAttributes.LIMB_MASS), limbMass,
                ModAttributes.id(ModAttributes.GRIP_STRENGTH), grip,
                ModAttributes.id(ModAttributes.NERVE_CONDUCTIVITY), nerve,
                ModAttributes.id(ModAttributes.MANA_CONDUIT), mana);
        resolver = byKey::get;
    }

    private static Attribute attribute(String path, double defaultValue) {
        return new RangedAttribute(ModAttributes.descriptionId(path), defaultValue, -1e6, 1e6)
                .setSyncable(true);
    }

    private static LimbInstance limb(String path, Map<String, Double> attributes, double vitality) {
        return new LimbInstance(UUID.nameUUIDFromBytes(path.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                LimbId.parse("corpunk:" + path), "corpunk:test", LimbAttributes.of(attributes), vitality,
                null, 0L, Set.of());
    }

    private static AttributeInstance instance(AttributeMap map, Attribute attribute) {
        AttributeInstance out = map.getInstance(attribute);
        assertNotNull(out, "the test supplier is missing an attribute");
        return out;
    }

    @Test
    void oneAggregateModifierPerAttribute() {
        List<LimbInstance> limbs = List.of(
                limb("arm_left", Map.of("corpunk:mass", 3.4), 1.0),
                limb("arm_right", Map.of("corpunk:mass", 2.1), 1.0));
        List<HostAttributeSink.Applied> applied =
                HostAttributeSink.apply(map, HOST, ModAttributesBridge.INSTANCE, limbs, resolver);

        assertEquals(List.of(ModAttributes.id(ModAttributes.LIMB_MASS)), namesOf(applied));
        Set<AttributeModifier> modifiers = instance(map, limbMass).getModifiers();
        assertEquals(1, modifiers.size(), "two arms must not mean two modifiers");
        AttributeModifier written = modifiers.iterator().next();
        assertEquals(GraftMath.modifierUuid(HOST, ModAttributes.id(ModAttributes.LIMB_MASS)),
                written.getId(), "the uuid must be the host-and-attribute one, not a limb's own");
        assertEquals(5.5, written.getAmount(), 1e-9);
        assertEquals(AttributeModifier.Operation.ADDITION, written.getOperation());
        assertEquals(15.5, instance(map, limbMass).getValue(), 1e-9, "base 10 + graft 5.5");
    }

    /** The relog case: apply runs again on a body that already carries the previous aggregate. */
    @Test
    void applyingTwiceDoesNotStack() {
        List<LimbInstance> limbs = List.of(limb("arm_left", Map.of("corpunk:mass", 3.4), 1.0));
        HostAttributeSink.apply(map, HOST, ModAttributesBridge.INSTANCE, limbs, resolver);
        List<HostAttributeSink.Applied> again =
                HostAttributeSink.apply(map, HOST, ModAttributesBridge.INSTANCE, limbs, resolver);

        assertEquals(1, again.size());
        assertEquals(1, instance(map, limbMass).getModifiers().size());
        assertEquals(13.4, instance(map, limbMass).getValue(), 1e-9, "3.4 once, not twice");
    }

    /**
     * ADR-0005's whole argument in one test: the write walks the bridge's key list, so a key that no limb
     * touches any more is still visited - and its modifier deleted. A write driven by the sums alone would
     * leave 3.4 kg on a body with no arms.
     */
    @Test
    void unloadingEveryLimbReturnsEveryBaseValue() {
        HostAttributeSink.apply(map, HOST, ModAttributesBridge.INSTANCE, List.of(
                limb("arm_left", Map.of("corpunk:mass", 3.4, "corpunk:nerve_density", 0.8), 1.0)), resolver);
        assertEquals(13.4, instance(map, limbMass).getValue(), 1e-9);
        assertEquals(1.8, instance(map, nerve).getValue(), 1e-9);

        List<HostAttributeSink.Applied> after =
                HostAttributeSink.apply(map, HOST, ModAttributesBridge.INSTANCE, List.of(), resolver);

        assertEquals(List.of(), after, "nothing should be written when nothing is installed");
        assertEquals(10.0, instance(map, limbMass).getValue(), 1e-9);
        assertEquals(1.0, instance(map, nerve).getValue(), 1e-9);
        assertEquals(0, HostAttributeSink.clear(map, HOST, ModAttributesBridge.INSTANCE.forgeKeys(),
                resolver), "there is nothing left to clear twice");
    }

    /** Vitality is the decay channel: a half-dead arm is a half-useful arm, with no decay code involved. */
    @Test
    void vitalityScalesWhatReachesTheHost() {
        HostAttributeSink.apply(map, HOST, ModAttributesBridge.INSTANCE,
                List.of(limb("arm_left", Map.of("corpunk:mass", 4.0), 0.5)), resolver);
        assertEquals(12.0, instance(map, limbMass).getValue(), 1e-9);

        HostAttributeSink.apply(map, HOST, ModAttributesBridge.INSTANCE,
                List.of(limb("arm_left", Map.of("corpunk:mass", 4.0), 0.0)), resolver);
        assertEquals(10.0, instance(map, limbMass).getValue(), 1e-9, "a dead limb carries nothing");
        assertEquals(0, instance(map, limbMass).getModifiers().size(), "not even a zero-value modifier");
    }

    /** Another mod's modifier on the same attribute survives, and is visibly not ours. */
    @Test
    void foreignModifiersAreNeitherCountedNorDeleted() {
        UUID foreign = UUID.nameUUIDFromBytes("other-mod".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        instance(map, limbMass).addPermanentModifier(new AttributeModifier(foreign, "other:bonus", 2.0,
                AttributeModifier.Operation.ADDITION));

        HostAttributeSink.apply(map, HOST, ModAttributesBridge.INSTANCE,
                List.of(limb("arm_left", Map.of("corpunk:mass", 3.4), 1.0)), resolver);
        assertEquals(15.4, instance(map, limbMass).getValue(), 1e-9);
        assertEquals(2, instance(map, limbMass).getModifiers().size());

        HostAttributeSink.clear(map, HOST, ModAttributesBridge.INSTANCE.forgeKeys(), resolver);
        assertEquals(1, instance(map, limbMass).getModifiers().size(), "the foreign modifier is not ours to"
                + " remove");
        assertFalse(HostAttributeSink.owns(HOST, ModAttributes.id(ModAttributes.LIMB_MASS),
                instance(map, limbMass).getModifier(foreign)));
    }

    /**
     * {@code corpunk:grip_strength} is a registered attribute the shipped bodies do not fill, and the
     * supplier here has no {@code mana_conduit} at all. Neither may throw, and the readout has to say which
     * is which: an unattached attribute and an untouched one look identical in a bug report otherwise.
     */
    @Test
    void missingAttributesAreSkippedAndReported() {
        List<HostAttributeSink.Applied> applied = HostAttributeSink.apply(map, HOST,
                ModAttributesBridge.INSTANCE,
                List.of(limb("arm_left", Map.of("corpunk:mass", 3.4, "corpunk:grip", 2.0), 1.0)), resolver);
        assertEquals(1, applied.size(), "grip has no instance on a body without it");
        assertNull(map.getInstance(grip));

        List<HostAttributeSink.Reading> rows = HostAttributeSink.read(map, HOST,
                ModAttributesBridge.INSTANCE.forgeKeys(), resolver);
        assertEquals(4, rows.size(), "every host attribute gets a row so a missing one is visible");
        assertEquals(List.of(ModAttributes.id(ModAttributes.GRIP_STRENGTH),
                        ModAttributes.id(ModAttributes.MANA_CONDUIT)),
                unattached(rows), "grip and mana are the two this body cannot hold");

        HostAttributeSink.Reading mass = row(rows, ModAttributes.id(ModAttributes.LIMB_MASS));
        assertTrue(mass.attached());
        assertEquals(13.4, mass.total(), 1e-9);
        assertEquals(1, mass.modifiers().size());
        assertTrue(mass.modifiers().get(0).corpunk(), "the one modifier on it is ours");
    }

    /** Unreadable input must not be an exception on a reload thread. */
    @Test
    void resolverGapsDoNotThrow() {
        HostAttributeSink.Resolver none = key -> null;
        assertEquals(List.of(), HostAttributeSink.apply(map, HOST, ModAttributesBridge.INSTANCE,
                List.of(limb("arm_left", Map.of("corpunk:mass", 3.4), 1.0)), none));
        assertEquals(0, HostAttributeSink.clear(map, HOST, ModAttributesBridge.INSTANCE.forgeKeys(), none));
        for (HostAttributeSink.Reading row : HostAttributeSink.read(map, HOST,
                ModAttributesBridge.INSTANCE.forgeKeys(), none)) {
            assertFalse(row.attached(), row.forgeKey());
        }
        assertEquals(10.0, instance(map, limbMass).getValue(), 1e-9);
    }

    @Test
    void modifierNamesAreGraftedAndShort() {
        assertEquals("corpunk:graft:limb_mass",
                HostAttributeSink.modifierName(ModAttributes.id(ModAttributes.LIMB_MASS)));
        assertEquals("corpunk:graft:odd", HostAttributeSink.modifierName("odd"));
        HostAttributeSink.apply(map, HOST, ModAttributesBridge.INSTANCE,
                List.of(limb("arm_left", Map.of("corpunk:mass", 3.4), 1.0)), resolver);
        AttributeModifier written = instance(map, limbMass).getModifiers().iterator().next();
        assertTrue(written.getName().startsWith(HostAttributeSink.MODIFIER_PREFIX), written.getName());
        assertTrue(written.getName().length() < Attribute.MAX_NAME_LENGTH, "vanilla truncates longer names"
                + " in the attribute screen");
    }

    /**
     * The rewrite is additive-safe: an operation of 1 really is MULTIPLY_BASE, not MULTIPLY_TOTAL. The
     * {@code AttributeDef} numbers are a datapack-facing int, so nothing else proves they still mean what
     * Forge thinks they mean.
     */
    @Test
    void operationNumbersMatchForge() {
        assertEquals(AttributeModifier.Operation.ADDITION,
                AttributeModifier.Operation.fromValue(AttributeDef.ADD_VALUE));
        assertEquals(AttributeModifier.Operation.MULTIPLY_BASE,
                AttributeModifier.Operation.fromValue(AttributeDef.MULTIPLY_BASE));
        assertEquals(AttributeModifier.Operation.MULTIPLY_TOTAL,
                AttributeModifier.Operation.fromValue(AttributeDef.MULTIPLY_TOTAL));

        HostAttributeSink.rewrite(map, HOST, List.of(ModAttributes.id(ModAttributes.LIMB_MASS)),
                Map.of(ModAttributes.id(ModAttributes.LIMB_MASS), 0.5),
                Map.of(ModAttributes.id(ModAttributes.LIMB_MASS), AttributeDef.MULTIPLY_BASE),
                key -> limbMass);
        assertEquals(15.0, instance(map, limbMass).getValue(), 1e-9, "base 10 + 10 * 0.5");
    }

    private static List<String> namesOf(List<HostAttributeSink.Applied> applied) {
        return applied.stream().map(HostAttributeSink.Applied::forgeKey).toList();
    }

    private static List<String> unattached(List<HostAttributeSink.Reading> rows) {
        return rows.stream().filter(r -> !r.attached()).map(HostAttributeSink.Reading::forgeKey).toList();
    }

    private static HostAttributeSink.Reading row(List<HostAttributeSink.Reading> rows, String key) {
        return rows.stream().filter(r -> r.forgeKey().equals(key)).findFirst().orElseThrow();
    }

    /** Guards the sorted-uniqueness promise {@code AttributeBridge#forgeKeys} is documented with. */
    @Test
    void bridgeKeysAreDistinctAndSorted() {
        List<String> keys = ModAttributesBridge.INSTANCE.forgeKeys();
        assertEquals(new HashSet<>(keys).size(), keys.size(), "a duplicate key would double a modifier");
        assertEquals(keys.stream().sorted().toList(), keys);
        assertEquals(new HashSet<>(ModAttributes.PATHS.stream().map(ModAttributes::id).toList()),
                new HashSet<>(keys), "the bridge writes attributes the registry never registers");
    }
}

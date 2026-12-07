package dev.utf28.corpunk.util;

import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static dev.utf28.corpunk.util.NbtAssert.assertSameDocument;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * "Log out, log back in, nothing changed" is an M1 acceptance criterion, and this is the half of it
 * that a unit test can prove. Note the field-by-field comparison: {@link LimbInstance#equals} is
 * identity by uuid on purpose (two limbs in a grid must not collapse into one), so it cannot assert
 * that a restore kept the payload.
 */
class LimbNbtTest {

    private static final UUID ID = LimbInstance.deterministicId("harvest", List.of("minecraft:zombie", "arm_l"));
    private static final UUID SOURCE = UUID.fromString("11111111-2222-3333-4444-555555555555");

    private static LimbInstance arm(double vitality) {
        return new LimbInstance(ID, LimbId.parse("corpunk:left_arm"), "corpunk:arm_left",
                LimbAttributes.of(Map.of("corpunk:mass", 3.1, "corpunk:nerve_density", 0.42,
                        "corpunk:vessel_caliber", 3.0)),
                vitality, new Origin("minecraft:zombie", SOURCE, "minecraft:overworld", 12345L),
                987_654_321L, Set.of("corpunk:limb", "corpunk:arm", "corpunk:flesh"));
    }

    private static void assertSameLimb(LimbInstance expected, LimbInstance actual) {
        assertEquals(expected.id(), actual.id());
        assertEquals(expected.limbId(), actual.limbId());
        assertEquals(expected.shapeId(), actual.shapeId());
        // Vit is a float on the wire, so a save narrows a double; 1e-6 is far finer than necrosis.
        assertEquals(expected.vitality(), actual.vitality(), 1e-6);
        assertEquals(expected.createdGameTime(), actual.createdGameTime());
        assertEquals(expected.attributes().asMap(), actual.attributes().asMap());
        assertEquals(expected.tags(), actual.tags());
        assertEquals(expected.origin(), actual.origin());
    }

    @Test
    void everyFieldTheInstanceCarriesSurvivesTheTag() {
        LimbInstance original = arm(0.85);
        assertSameLimb(original, LimbNbt.fromNbt(LimbNbt.toNbt(original), ""));
    }

    @Test
    void theNbtFormRoundTripsThroughJsonWithoutChangingATagType() {
        CompoundTag original = LimbNbt.toNbt(arm(1.0));
        String json = NbtJsonBridge.stringify(original, LimbNbt.SCHEMA);
        // Not a gzip comparison: CompoundTag keeps children in a hash map, so the write path and the
        // read path can serialize the same eight fields in different orders. Every tag id still has
        // to match, which is what assertSameDocument checks.
        assertSameDocument(original, NbtJsonBridge.parse(json, LimbNbt.SCHEMA), "json was " + json);
    }

    @Test
    void integralAttributeValuesStayDoublesAcrossTheBridge() {
        LimbInstance limb = new LimbInstance(ID, LimbId.parse("corpunk:left_arm"), "corpunk:arm_left",
                LimbAttributes.of(Map.of("corpunk:mass", 3.0)), 1.0, Origin.unknown(), 0L, Set.of());
        CompoundTag original = LimbNbt.toNbt(limb);
        assertEquals(Tag.TAG_DOUBLE, original.getCompound(LimbNbt.KEY_ATTRIBUTES)
                .get("corpunk:mass").getId());
        CompoundTag back = NbtJsonBridge.parse(NbtJsonBridge.stringify(original, LimbNbt.SCHEMA), LimbNbt.SCHEMA);
        assertEquals(Tag.TAG_DOUBLE, back.getCompound(LimbNbt.KEY_ATTRIBUTES).get("corpunk:mass").getId());
    }

    @Test
    void keyOrderNeverLeaksIntoTheBytes() {
        CompoundTag first = LimbNbt.toNbt(new LimbInstance(ID, LimbId.parse("corpunk:left_arm"),
                "corpunk:arm_left", LimbAttributes.of(Map.of("corpunk:mass", 3.1, "corpunk:grip", 1.25)),
                1.0, Origin.unknown(), 0L, Set.of("b", "a")));
        Set<String> reversed = new LinkedHashSet<>(List.of("a", "b"));
        CompoundTag second = LimbNbt.toNbt(new LimbInstance(ID, LimbId.parse("corpunk:left_arm"),
                "corpunk:arm_left", LimbAttributes.of(Map.of("corpunk:grip", 1.25, "corpunk:mass", 3.1)),
                1.0, Origin.unknown(), 0L, reversed));
        assertEquals(NbtJsonBridge.stringify(first, LimbNbt.SCHEMA),
                NbtJsonBridge.stringify(second, LimbNbt.SCHEMA));
    }

    @Test
    void theJsonKeysAreTheOnesTheGuideRenders() {
        String json = NbtJsonBridge.stringify(LimbNbt.toNbt(arm(0.5)), LimbNbt.SCHEMA);
        for (String key : List.of(LimbNbt.KEY_ID, LimbNbt.KEY_LIMB, LimbNbt.KEY_SHAPE,
                LimbNbt.KEY_VITALITY, LimbNbt.KEY_CREATED, LimbNbt.KEY_ATTRIBUTES, LimbNbt.KEY_TAGS,
                LimbNbt.KEY_ORIGIN, LimbNbt.ORIGIN_ENTITY, LimbNbt.ORIGIN_SOURCE,
                LimbNbt.ORIGIN_DIMENSION, LimbNbt.ORIGIN_HARVESTED)) {
            assertTrue(json.contains("\"" + key + "\""), key + " missing from " + json);
        }
        // Sorted write, so the first key alphabetically is Attr.
        assertTrue(json.startsWith("{\"Attr\""), json);
    }

    @Test
    void aMissingIdentityReportsThePointerThatContainsIt() {
        CompoundTag tag = LimbNbt.toNbt(arm(1.0));
        tag.remove(LimbNbt.KEY_ID);
        NbtJsonBridge.BridgeException e = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> LimbNbt.fromNbt(tag, "/Slots/0"));
        assertEquals("/Slots/0/U", e.pointer());

        tag.putString(LimbNbt.KEY_ID, "not-a-uuid");
        NbtJsonBridge.BridgeException bad = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> LimbNbt.fromNbt(tag, "/Slots/0"));
        assertEquals("/Slots/0/U", bad.pointer());
        assertTrue(bad.getMessage().contains("not a uuid"), bad.getMessage());
    }

    @Test
    void aMissingLimbIdIsAnErrorBecauseThereIsNoSaneDefault() {
        CompoundTag tag = LimbNbt.toNbt(arm(1.0));
        tag.remove(LimbNbt.KEY_LIMB);
        assertEquals("/Slots/0/T", assertThrows(NbtJsonBridge.BridgeException.class,
                () -> LimbNbt.fromNbt(tag, "/Slots/0")).pointer());
    }

    @Test
    void optionalFieldsFallBackInsteadOfFailing() {
        CompoundTag tag = new CompoundTag();
        tag.putString(LimbNbt.KEY_ID, ID.toString());
        tag.putString(LimbNbt.KEY_LIMB, "corpunk:left_arm");
        LimbInstance limb = LimbNbt.fromNbt(tag, "");
        assertEquals("corpunk:left_arm", limb.shapeId());
        assertEquals(1.0, limb.vitality(), 1e-9);
        assertEquals(0L, limb.createdGameTime());
        assertEquals(Origin.unknown(), limb.origin());
        assertEquals(0, limb.attributes().size());
        assertEquals(0, limb.tags().size());
    }

    @Test
    void anEmptyOriginSourceReadsBackAsNoSource() {
        LimbInstance forged = new LimbInstance(ID, LimbId.parse("corpunk:left_arm"), "corpunk:arm_left",
                LimbAttributes.EMPTY, 1.0, Origin.unknown(), 0L, Set.of());
        assertSameLimb(forged, LimbNbt.fromNbt(LimbNbt.toNbt(forged), ""));
    }

    @Test
    void listEntriesCarryTheirIndexInThePointer() {
        CompoundTag broken = LimbNbt.toNbt(arm(1.0));
        broken.remove(LimbNbt.KEY_LIMB);
        ListTag list = new ListTag();
        list.add(LimbNbt.toNbt(arm(1.0)));
        list.add(broken);
        NbtJsonBridge.BridgeException e = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> LimbNbt.fromList(list, "/Loose"));
        assertEquals("/Loose/1/T", e.pointer());
    }
}

package dev.utf28.corpunk.util;

import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static dev.utf28.corpunk.util.NbtAssert.assertSameDocument;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * "Log out, log back in, nothing changed" is an M1 acceptance criterion, and this is the half of it
 * that a unit test can prove. Note the field-by-field comparison: {@link LimbInstance#equals} is
 * identity by uuid on purpose (two limbs in a grid must not collapse into one), so it cannot assert
 * that a restore kept the payload.
 *
 * <p>The item-stack envelope is tested here too, for the same reason the bridge lives here: it is the
 * limb's storage contract, and {@code LimbItem} - an {@code Item} subclass - cannot be touched from a
 * plain unit run.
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
        assertEquals(expected.settledAtMillis(), actual.settledAtMillis());
    }

    @Test
    void everyFieldTheInstanceCarriesSurvivesTheTag() {
        LimbInstance original = arm(0.85);
        assertSameLimb(original, LimbNbt.fromNbt(LimbNbt.toNbt(original), ""));
    }

    /**
     * The decay baseline is the one field a save may not lose: drop it and the next read re-prices the
     * whole span the limb already paid for.
     */
    @Test
    void aSettledBaselineSurvivesTheTag() {
        LimbInstance settled = arm(0.85).withSettledAt(1_700_000_000_000L);
        CompoundTag tag = LimbNbt.toNbt(settled);
        assertEquals(1_700_000_000_000L, tag.getLong(LimbNbt.KEY_SETTLED));
        assertSameLimb(settled, LimbNbt.fromNbt(tag, ""));
    }

    /** A limb nobody has priced yet must stay byte-identical to the pre-baseline format. */
    @Test
    void anUnsettledLimbWritesNoBaselineAtAll() {
        CompoundTag tag = LimbNbt.toNbt(arm(1.0));
        assertFalse(tag.contains(LimbNbt.KEY_SETTLED), "the key exists only once something settled the limb");
        assertEquals(0L, LimbNbt.fromNbt(tag, "").settledAtMillis());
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
        assertEquals(0L, limb.settledAtMillis(), "an old tag has no baseline, so the first read must create one");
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

    /**
     * The stack envelope, which is a second wire-format name: {@code corpunk_limb} is what a specimen bag,
     * a save file and {@code /give} all agree on (数据格式 §3.3). It lives on {@link LimbNbt} rather than on
     * {@code LimbItem} so this is testable at all - initializing an {@code Item} subclass drags in the
     * registry stack, which no plain unit run bootstraps.
     */
    @Test
    void theStackEnvelopeCarriesTheLimbUnchanged() {
        LimbInstance original = arm(0.72);
        CompoundTag tag = LimbNbt.wrap(original);

        assertEquals("corpunk_limb", LimbNbt.TAG_KEY);
        assertEquals(1, tag.getAllKeys().size(), "nothing else on the stack belongs to us");
        LimbInstance read = LimbNbt.unwrap(tag);
        assertNotNull(read);
        assertSameLimb(original, read);
    }

    /** An untagged {@code /give}, an item from an older build, a specimen bag: all read as "no limb". */
    @Test
    void theAbsenceOfALimbIsNotAnError() {
        assertNull(LimbNbt.unwrap(null));
        assertNull(LimbNbt.unwrap(new CompoundTag()));

        CompoundTag wrongType = new CompoundTag();
        wrongType.put(LimbNbt.TAG_KEY, StringTag.valueOf("I am not a limb"));
        assertNull(LimbNbt.unwrap(wrongType));
    }

    /**
     * Why {@link LimbNbt#unwrap} swallows what {@link LimbNbt#fromNbt} reports as a pointer-bearing
     * error: the tooltip is built client-side on every hover, and an operator's half-typed
     * {@code /give @s corpunk:limb{corpunk_limb:{T:"corpunk:left_arm"}}} must read as a corrupt item
     * rather than take the render loop down.
     */
    @Test
    void aHalfWrittenLimbIsRejectedQuietly() {
        CompoundTag partial = new CompoundTag();
        partial.putString(LimbNbt.KEY_LIMB, "corpunk:left_arm");
        assertNull(LimbNbt.unwrap(envelope(partial)), "a limb without a uuid must not read as a limb");

        CompoundTag brokenUuid = new CompoundTag();
        brokenUuid.putString(LimbNbt.KEY_ID, "not-a-uuid");
        brokenUuid.putString(LimbNbt.KEY_LIMB, "corpunk:left_arm");
        brokenUuid.put(LimbNbt.KEY_ATTRIBUTES, new CompoundTag());
        brokenUuid.put(LimbNbt.KEY_TAGS, new ListTag());
        assertNull(LimbNbt.unwrap(envelope(brokenUuid)));
    }

    private static CompoundTag envelope(CompoundTag limb) {
        CompoundTag root = new CompoundTag();
        root.put(LimbNbt.TAG_KEY, limb);
        return root;
    }
}

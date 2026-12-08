package dev.utf28.corpunk.util;

import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbGeneration;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.core.volume.LimbModification;
import dev.utf28.corpunk.core.volume.Precision;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.Test;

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
 * The {@code Gen} field is optional on purpose: every limb an existing save holds is unidentified, and
 * adding a field to those documents would be a save migration rather than a feature. These tests pin
 * both halves - an untouched limb writes nothing new, and an identified one survives the trip with its
 * tier, snapshot key and modification list intact.
 */
class LimbNbtGenerationTest {

    private static final UUID ID = LimbInstance.deterministicId("harvest", List.of("minecraft:zombie", "arm_l"));
    private static final UUID SNAPSHOT = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");

    private static LimbModification mod(LimbModification.Kind kind, Precision precision, int cell, long seed) {
        return new LimbModification(kind, precision, new int[]{cell}, seed);
    }

    private static LimbInstance limbWith(LimbGeneration generation) {
        return new LimbInstance(ID, LimbId.parse("corpunk:left_arm"), "corpunk:arm_left",
                LimbAttributes.of(Map.of("corpunk:mass", 3.1)), 0.85,
                new Origin("minecraft:zombie", null, "minecraft:overworld", 12345L),
                987_654_321L, Set.of("corpunk:arm"), generation);
    }

    private static CompoundTag identifiedTag() {
        return LimbNbt.toNbt(limbWith(LimbGeneration.level1(
                List.of(mod(LimbModification.Kind.CUT, Precision.CUBE, 5, 1L),
                        mod(LimbModification.Kind.ROT, Precision.LIMB, 9, 2L)), SNAPSHOT)));
    }

    @Test
    void anUnidentifiedLimbWritesNothingExtra() {
        CompoundTag tag = LimbNbt.toNbt(limbWith(LimbGeneration.UNIDENTIFIED));
        assertFalse(tag.contains(LimbNbt.KEY_GENERATION), "adding identification must not migrate old saves");
        assertTrue(LimbNbt.fromNbt(tag, "").generation().isUnidentified());
        assertFalse(NbtJsonBridge.stringify(tag, LimbNbt.SCHEMA).contains("\"" + LimbNbt.KEY_GENERATION + "\""));
    }

    @Test
    void theWholeIdentificationSurvivesTheTag() {
        LimbGeneration expected = LimbGeneration.level1(
                List.of(mod(LimbModification.Kind.CUT, Precision.CUBE, 5, 1L),
                        mod(LimbModification.Kind.ROT, Precision.LIMB, 9, 2L)), SNAPSHOT);
        LimbGeneration actual = LimbNbt.fromNbt(identifiedTag(), "").generation();

        assertEquals(LimbGeneration.State.LEVEL_1, actual.state());
        assertEquals(SNAPSHOT, actual.snapshotKey());
        assertEquals(expected.modifications(), actual.modifications());
        assertEquals(expected, actual);
        assertEquals(expected.deltaDigest(), actual.deltaDigest());
    }

    /**
     * Level 2 legitimately carries pixel-precision modifications, which the level-1 constructor
     * refuses. Reading one back through a level-1 construction would reject a save this build wrote.
     */
    @Test
    void aLevelTwoPassWithPixelDetailSurvivesTheTag() {
        LimbGeneration expected = LimbGeneration.level1(
                List.of(mod(LimbModification.Kind.CUT, Precision.CUBE, 5, 1L)), SNAPSHOT)
                .toLevel2(List.of(mod(LimbModification.Kind.BURN, Precision.PIXEL, 6, 2L)));
        LimbGeneration actual = LimbNbt.fromNbt(LimbNbt.toNbt(limbWith(expected)), "").generation();

        assertEquals(LimbGeneration.State.LEVEL_2, actual.state());
        assertEquals(expected.modifications(), actual.modifications());
        assertEquals(expected, actual);
    }

    @Test
    void theGenerationRoundTripsThroughJsonWithoutChangingATagType() {
        CompoundTag original = identifiedTag();
        String json = NbtJsonBridge.stringify(original, LimbNbt.SCHEMA);
        assertTrue(json.contains("\"" + LimbNbt.KEY_GENERATION + "\""), json);
        assertSameDocument(original, NbtJsonBridge.parse(json, LimbNbt.SCHEMA), "json was " + json);
    }

    @Test
    void anEmptyGenerationCompoundReadsAsUnidentified() {
        CompoundTag tag = identifiedTag();
        tag.put(LimbNbt.KEY_GENERATION, new CompoundTag());
        assertTrue(LimbNbt.fromNbt(tag, "").generation().isUnidentified());
    }

    @Test
    void aLevelOneSaveCarryingPixelDetailIsRefusedWithAPointer() {
        CompoundTag tag = LimbNbt.toNbt(limbWith(LimbGeneration.level2(
                List.of(mod(LimbModification.Kind.BURN, Precision.PIXEL, 6, 2L)), SNAPSHOT)));
        tag.getCompound(LimbNbt.KEY_GENERATION).putString(LimbNbt.GEN_STATE, LimbGeneration.State.LEVEL_1.name());

        NbtJsonBridge.BridgeException e = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> LimbNbt.fromNbt(tag, ""));
        assertEquals("/Gen", e.pointer());
        assertTrue(e.getMessage().contains(Precision.PIXEL.name()), e.getMessage());
    }

    @Test
    void anUnknownTierNameIsRefusedWithAPointer() {
        CompoundTag tag = identifiedTag();
        tag.getCompound(LimbNbt.KEY_GENERATION).putString(LimbNbt.GEN_STATE, "LEVEL_9");
        NbtJsonBridge.BridgeException e = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> LimbNbt.fromNbt(tag, ""));
        assertEquals("/Gen/St", e.pointer());
    }

    @Test
    void aBrokenSnapshotKeyIsRefusedWithAPointer() {
        CompoundTag tag = identifiedTag();
        tag.getCompound(LimbNbt.KEY_GENERATION).putString(LimbNbt.GEN_SNAPSHOT, "not-a-uuid");
        NbtJsonBridge.BridgeException e = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> LimbNbt.fromNbt(tag, ""));
        assertEquals("/Gen/Snap", e.pointer());
        assertTrue(e.getMessage().contains("not a uuid"), e.getMessage());
    }

    @Test
    void aBrokenModificationIsBlamedOnItsIndex() {
        CompoundTag tag = identifiedTag();
        tag.getCompound(LimbNbt.KEY_GENERATION)
                .getList(LimbNbt.GEN_MODS, net.minecraft.nbt.Tag.TAG_COMPOUND)
                .getCompound(1)
                .putIntArray(LimbNbt.MOD_CELLS, new int[]{-1});
        NbtJsonBridge.BridgeException e = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> LimbNbt.fromNbt(tag, ""));
        assertEquals("/Gen/Mods/1", e.pointer());
    }

    @Test
    void anUnknownModificationKindIsRefusedWithAPointer() {
        CompoundTag tag = identifiedTag();
        tag.getCompound(LimbNbt.KEY_GENERATION)
                .getList(LimbNbt.GEN_MODS, net.minecraft.nbt.Tag.TAG_COMPOUND)
                .getCompound(0)
                .putString(LimbNbt.MOD_KIND, "SLICE");
        NbtJsonBridge.BridgeException e = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> LimbNbt.fromNbt(tag, ""));
        assertEquals("/Gen/Mods/0/K", e.pointer());
    }

    @Test
    void aGenerationThatIsNotACompoundIsRefusedWithAPointer() {
        CompoundTag tag = identifiedTag();
        tag.put(LimbNbt.KEY_GENERATION, StringTag.valueOf("I am not a generation"));
        NbtJsonBridge.BridgeException e = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> LimbNbt.fromNbt(tag, ""));
        assertEquals("/Gen", e.pointer());
    }

    /**
     * The tooltip path runs on every hover, so a hand-edited item has to read as "no limb" rather than
     * take the render loop down - the same reason {@code LimbNbt.unwrap} already swallows a broken uuid.
     */
    @Test
    void aHalfWrittenGenerationIsRejectedQuietlyOnAStack() {
        CompoundTag limb = identifiedTag();
        limb.getCompound(LimbNbt.KEY_GENERATION).putString(LimbNbt.GEN_SNAPSHOT, "not-a-uuid");
        CompoundTag root = new CompoundTag();
        root.put(LimbNbt.TAG_KEY, limb);

        assertNotNull(LimbNbt.unwrap(identifiedEnvelope()));
        assertNull(LimbNbt.unwrap(root));
    }

    private static CompoundTag identifiedEnvelope() {
        CompoundTag root = new CompoundTag();
        root.put(LimbNbt.TAG_KEY, identifiedTag());
        return root;
    }

    @Test
    void theModificationListIsWrittenInOrder() {
        CompoundTag gen = identifiedTag().getCompound(LimbNbt.KEY_GENERATION);
        ListTag mods = gen.getList(LimbNbt.GEN_MODS, net.minecraft.nbt.Tag.TAG_COMPOUND);
        assertEquals(2, mods.size());
        assertEquals(LimbModification.Kind.CUT.name(), mods.getCompound(0).getString(LimbNbt.MOD_KIND));
        assertEquals(LimbModification.Kind.ROT.name(), mods.getCompound(1).getString(LimbNbt.MOD_KIND));
        assertEquals(Precision.LIMB.name(), mods.getCompound(1).getString(LimbNbt.MOD_PRECISION));
        assertEquals(2L, mods.getCompound(1).getLong(LimbNbt.MOD_SEED));
    }
}

package dev.utf28.corpunk.util;

import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.ShortTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import static dev.utf28.corpunk.util.NbtAssert.compressed;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The claim under test is stronger than "JSON converts back and forth": a stored document must come
 * back with the <em>same tag types</em>, because {@code VolumeNbt} compares compressed bytes when it
 * decides whether a save changed, and a ShortTag that came home as an IntTag is a silent diff.
 */
class NbtJsonBridgeTest {

    private static final NbtJsonBridge.Schema ALL = NbtJsonBridge.Schema.generic()
            .field("b", NbtJsonBridge.Kind.BYTE)
            .field("s", NbtJsonBridge.Kind.SHORT)
            .field("i", NbtJsonBridge.Kind.INT)
            .field("l", NbtJsonBridge.Kind.LONG)
            .field("f", NbtJsonBridge.Kind.FLOAT)
            .field("d", NbtJsonBridge.Kind.DOUBLE)
            .field("flag", NbtJsonBridge.Kind.BOOL)
            .field("text", NbtJsonBridge.Kind.STRING)
            .field("ba", NbtJsonBridge.Kind.BYTE_ARRAY)
            .field("ia", NbtJsonBridge.Kind.INT_ARRAY)
            .field("la", NbtJsonBridge.Kind.LONG_ARRAY)
            .field("list", NbtJsonBridge.Kind.LIST)
            .field("obj", NbtJsonBridge.Kind.COMPOUND)
            .schema("obj", NbtJsonBridge.Schema.generic().field("inner", NbtJsonBridge.Kind.SHORT));

    private static CompoundTag everything() {
        CompoundTag tag = new CompoundTag();
        tag.putByte("b", (byte) -7);
        tag.putShort("s", (short) 300);
        tag.putInt("i", 70_000);
        tag.putLong("l", 9_000_000_000L);
        tag.putFloat("f", 0.7f);
        tag.putDouble("d", 3.14159265358979);
        tag.putByte("flag", (byte) 1);
        tag.putString("text", "corpunk:left_arm");
        tag.put("ba", new ByteArrayTag(new byte[]{1, -1, 0}));
        tag.put("ia", new IntArrayTag(new int[]{1, 2, 3}));
        tag.put("la", new LongArrayTag(new long[]{4L, 5L}));
        ListTag list = new ListTag();
        list.add(StringTag.valueOf("a"));
        list.add(StringTag.valueOf("b"));
        tag.put("list", list);
        CompoundTag obj = new CompoundTag();
        obj.putShort("inner", (short) 4);
        tag.put("obj", obj);
        return tag;
    }

    @Test
    void everyKindSurvivesTheJsonTripByteForByte() {
        CompoundTag original = everything();
        String json = NbtJsonBridge.stringify(original, ALL);
        CompoundTag back = NbtJsonBridge.parse(json, ALL);
        assertArrayEquals(compressed(original), compressed(back), () -> "json was " + json);
    }

    @Test
    void writingTwiceProducesTheSameBytesRegardlessOfInsertionOrder() {
        CompoundTag first = new CompoundTag();
        first.putInt("i", 1);
        first.putString("text", "x");
        first.putShort("s", (short) 2);
        CompoundTag second = new CompoundTag();
        second.putShort("s", (short) 2);
        second.putString("text", "x");
        second.putInt("i", 1);
        assertEquals(NbtJsonBridge.stringify(first, ALL), NbtJsonBridge.stringify(second, ALL));
    }

    @Test
    void theSchemaPicksTheWidthTheJsonLiteralCannotCarry() {
        assertEquals(Tag.TAG_SHORT, NbtJsonBridge.parse("{\"n\":3}",
                NbtJsonBridge.Schema.generic().field("n", NbtJsonBridge.Kind.SHORT)).get("n").getId());
        assertEquals(Tag.TAG_LONG, NbtJsonBridge.parse("{\"n\":3}",
                NbtJsonBridge.Schema.generic().field("n", NbtJsonBridge.Kind.LONG)).get("n").getId());
        assertEquals(Tag.TAG_DOUBLE, NbtJsonBridge.parse("{\"n\":3}",
                NbtJsonBridge.Schema.generic().field("n", NbtJsonBridge.Kind.DOUBLE)).get("n").getId());
        // Nothing pinned: an integral literal is the smallest sensible guess.
        assertEquals(Tag.TAG_INT, NbtJsonBridge.parse("{\"n\":3}").get("n").getId());
        assertEquals(Tag.TAG_DOUBLE, NbtJsonBridge.parse("{\"n\":3.5}").get("n").getId());
    }

    @Test
    void keysThatAreDataRatherThanFieldNamesFollowTheValuesSchema() {
        NbtJsonBridge.Schema schema = NbtJsonBridge.Schema.generic()
                .field("s", NbtJsonBridge.Kind.SHORT)
                .field("Attr", NbtJsonBridge.Kind.COMPOUND)
                .values("Attr", NbtJsonBridge.Schema.generic().unknownIs(NbtJsonBridge.Kind.DOUBLE));
        CompoundTag attrs = new CompoundTag();
        attrs.putInt("corpunk:mass", 3);
        CompoundTag tag = new CompoundTag();
        tag.put("Attr", attrs);
        tag.putShort("s", (short) 4);
        CompoundTag back = NbtJsonBridge.parse(NbtJsonBridge.stringify(tag, schema), schema);
        // A hand-written file may well store an int where an attribute wants a double; the schema
        // normalises it, which is what keeps LimbNbt's reqDouble honest.
        assertTrue(back.get("Attr") instanceof CompoundTag);
        assertEquals(Tag.TAG_DOUBLE, ((CompoundTag) back.get("Attr")).get("corpunk:mass").getId());
        // The data map must not leak onto its siblings: s is still a field of this document.
        assertEquals(Tag.TAG_SHORT, back.get("s").getId());
    }

    @Test
    void quotedNumbersAreAcceptedWhereTheSchemaWantsAnInteger() {
        CompoundTag back = NbtJsonBridge.parse("{\"s\":\"4\",\"d\":\"2.5\"}",
                NbtJsonBridge.Schema.generic()
                        .field("s", NbtJsonBridge.Kind.SHORT)
                        .field("d", NbtJsonBridge.Kind.DOUBLE));
        assertEquals(ShortTag.valueOf((short) 4), back.get("s"));
        assertEquals(DoubleTag.valueOf(2.5), back.get("d"));
    }

    @Test
    void aBooleanFieldIsStillAByteTagOnTheWire() {
        NbtJsonBridge.Schema schema = NbtJsonBridge.Schema.generic()
                .field("flag", NbtJsonBridge.Kind.BOOL);
        CompoundTag tag = new CompoundTag();
        tag.putByte("flag", (byte) 0);
        String json = NbtJsonBridge.stringify(tag, schema);
        assertEquals("{\"flag\":false}", json);
        assertArrayEquals(compressed(tag), compressed(NbtJsonBridge.parse(json, schema)));
        assertEquals(ByteTag.valueOf((byte) 1), NbtJsonBridge.parse("{\"flag\":true}", schema).get("flag"));
    }

    @Test
    void outOfRangeLiteralsReportThePointerNotAClassCast() {
        NbtJsonBridge.Schema schema = NbtJsonBridge.Schema.generic()
                .field("s", NbtJsonBridge.Kind.SHORT);
        NbtJsonBridge.BridgeException e = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> NbtJsonBridge.parse("{\"s\":70000}", schema));
        assertEquals("/s", e.pointer());
        assertTrue(e.getMessage().contains("SHORT"), e.getMessage());
    }

    @Test
    void aStringWhereANumberWasDeclaredIsRejectedWithThePointer() {
        NbtJsonBridge.Schema schema = NbtJsonBridge.Schema.generic()
                .field("i", NbtJsonBridge.Kind.INT);
        NbtJsonBridge.BridgeException e = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> NbtJsonBridge.parse("{\"i\":\"not a number\"}", schema));
        assertEquals("/i", e.pointer());
    }

    @Test
    void nullJsonHasNoNbtRepresentation() {
        NbtJsonBridge.BridgeException e = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> NbtJsonBridge.parse("null"));
        assertEquals("", e.pointer());
    }

    @Test
    void unparsableJsonReportsTheDocumentRoot() {
        NbtJsonBridge.BridgeException e = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> NbtJsonBridge.parse("{oops"));
        assertEquals("", e.pointer());
        assertTrue(e.getMessage().contains("not parseable"), e.getMessage());
    }

    @Test
    void strictReadersPointAtTheFieldTheyWanted() {
        CompoundTag slot = new CompoundTag();
        slot.putInt("P", 3);
        NbtJsonBridge.BridgeException missing = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> NbtJsonBridge.reqString(slot, "U", "/Slots/0"));
        assertEquals("/Slots/0/U", missing.pointer());
        NbtJsonBridge.BridgeException wrongType = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> NbtJsonBridge.reqString(slot, "P", "/Slots/0"));
        assertEquals("/Slots/0/P", wrongType.pointer());
        assertTrue(wrongType.getMessage().contains("INT"), wrongType.getMessage());
    }

    @Test
    void intArraysDistinguishEmptyFromAbsent() {
        CompoundTag tag = new CompoundTag();
        tag.put("ia", new IntArrayTag(new int[0]));
        assertEquals(0, NbtJsonBridge.reqIntArray(tag, "ia", "", 0, true).length);
        // 1.20.1 hands back an empty array for a missing key, so required must be asked for.
        assertEquals(0, NbtJsonBridge.reqIntArray(tag, "missing", "", -1, false).length);
        NbtJsonBridge.BridgeException e = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> NbtJsonBridge.reqIntArray(tag, "missing", "/Occ", 2, true));
        assertEquals("/Occ/missing", e.pointer());
        NbtJsonBridge.BridgeException size = assertThrows(NbtJsonBridge.BridgeException.class,
                () -> NbtJsonBridge.reqIntArray(tag, "ia", "", 3, true));
        assertEquals("/ia", size.pointer());
    }

    @Test
    void absentFieldsAreOnlyTolerantWhereThatIsDocumented() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("present", 5);
        assertEquals(5, NbtJsonBridge.reqInt(tag, "present", ""));
        assertThrows(NbtJsonBridge.BridgeException.class, () -> NbtJsonBridge.reqInt(tag, "absent", ""));
        assertEquals(0, NbtJsonBridge.reqList(tag, "absent", "").size());
        assertEquals(0, NbtJsonBridge.reqCompound(tag, "absent", "").getAllKeys().size());
    }
}

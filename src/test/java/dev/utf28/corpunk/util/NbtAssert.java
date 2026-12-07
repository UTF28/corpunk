package dev.utf28.corpunk.util;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;


/**
 * Byte-level NBT equality, which is the only assertion that actually proves a codec kept the tag
 * types: {@code CompoundTag.equals} calls {@code equals} per tag, and an IntTag next to a ShortTag
 * of the same value is not equal but is easy to miss in a failure message.
 *
 * <p>Raw bytes are compared as {@link #describe canonical text}, not as the gzip stream, because
 * {@code CompoundTag} stores children in a {@code HashMap}: two tags with the same content written
 * in different orders can serialize to different byte orders without any semantic difference, and
 * pinning that would pin JDK bucket internals rather than the NBT format. Everything the format
 * <em>does</em> carry - every tag id, including the element type recorded in a list header, which
 * SNBT hides for an empty {@code []} - is spelled out here, so a SHORT that comes back as a BYTE,
 * or a string list that comes back untyped, fails with a pointer-like path in the message.
 *
 * <p>{@link #assertBytesIdentical stays available for the writes a single code path produces,
 * where the insertion order is fixed and byte equality is the real requirement (datagen diffs,
 * saving twice without an edit in between).
 */
public final class NbtAssert {

    private NbtAssert() {
    }

    public static byte[] compressed(CompoundTag tag) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            NbtIo.writeCompressed(tag, out);
        } catch (IOException e) {
            throw new UncheckedIOException("an in-memory stream cannot fail", e);
        }
        return out.toByteArray();
    }

    /** Same document, same bytes: for two writes whose construction order is identical. */
    public static void assertBytesIdentical(CompoundTag expected, CompoundTag actual, String context) {
        byte[] before = compressed(expected);
        byte[] after = compressed(actual);
        if (Arrays.equals(before, after)) {
            return;
        }
        throw new org.opentest4j.AssertionFailedError(context + "\n  identical documents wrote "
                + before.length + " and " + after.length + " gzip bytes, first difference at "
                + firstDiff(before, after) + "\n  before: " + describe(expected)
                + "\n  after:  " + describe(actual));
    }

    /**
     * Same document, ignoring the order children happen to sit in a hash map: the assertion for a
     * codec round trip, where the write path and the read path cannot be expected to insert alike.
     */
    public static void assertSameDocument(CompoundTag expected, CompoundTag actual, String context) {
        String before = describe(expected);
        String after = describe(actual);
        if (before.equals(after)) {
            return;
        }
        throw new org.opentest4j.AssertionFailedError(context + "\n  first difference at char "
                + firstTextDiff(before, after) + "\n  before: " + before + "\n  after:  " + after);
    }

    /** Type-annotated, key-sorted rendering; equal strings mean equal NBT apart from key order. */
    public static String describe(Tag tag) {
        StringBuilder sb = new StringBuilder();
        append(sb, tag);
        return sb.toString();
    }

    private static void append(StringBuilder sb, Tag tag) {
        if (tag == null) {
            sb.append("null");
            return;
        }
        switch (tag.getId()) {
            case Tag.TAG_COMPOUND -> {
                CompoundTag compound = (CompoundTag) tag;
                Map<String, Tag> sorted = new TreeMap<>();
                for (String key : compound.getAllKeys()) {
                    sorted.put(key, compound.get(key));
                }
                sb.append('{');
                boolean first = true;
                for (Map.Entry<String, Tag> e : sorted.entrySet()) {
                    if (!first) sb.append(',');
                    first = false;
                    sb.append(e.getKey()).append(':');
                    append(sb, e.getValue());
                }
                sb.append('}');
            }
            case Tag.TAG_LIST -> {
                ListTag list = (ListTag) tag;
                // The header type is what makes an empty Conn:[] distinguishable from a typed one.
                sb.append("LIST<").append(NbtJsonBridge.typeName(headerType(list))).append('>')
                        .append('(').append(list.size()).append(")[");
                for (int i = 0; i < list.size(); i++) {
                    if (i > 0) sb.append(',');
                    append(sb, list.get(i));
                }
                sb.append(']');
            }
            case Tag.TAG_BYTE_ARRAY -> sb.append("BYTE_ARRAY").append(Arrays.toString(
                    ((net.minecraft.nbt.ByteArrayTag) tag).getAsByteArray()));
            case Tag.TAG_INT_ARRAY -> sb.append("INT_ARRAY").append(Arrays.toString(
                    ((net.minecraft.nbt.IntArrayTag) tag).getAsIntArray()));
            case Tag.TAG_LONG_ARRAY -> sb.append("LONG_ARRAY").append(Arrays.toString(
                    ((net.minecraft.nbt.LongArrayTag) tag).getAsLongArray()));
            default -> sb.append(NbtJsonBridge.typeName(tag.getId())).append('(')
                    .append(tag.getAsString()).append(')');
        }
    }

    /**
     * {@code ListTag} keeps its element type in a private field with no accessor in 1.20.1, but
     * {@code write} emits it as the first byte, which is exactly the value being asked for.
     */
    private static int headerType(ListTag list) {
        if (!list.isEmpty()) {
            return list.get(0).getId();
        }
        byte[] bytes = payload(list);
        return bytes.length == 0 ? Tag.TAG_END : bytes[0] & 0xFF;
    }

    private static byte[] payload(Tag tag) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            tag.write(new DataOutputStream(out));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    private static int firstDiff(byte[] a, byte[] b) {
        int limit = Math.min(a.length, b.length);
        for (int i = 0; i < limit; i++) {
            if (a[i] != b[i]) {
                return i;
            }
        }
        return limit;
    }

    private static int firstTextDiff(String a, String b) {
        int limit = Math.min(a.length(), b.length());
        for (int i = 0; i < limit; i++) {
            if (a.charAt(i) != b.charAt(i)) {
                return i;
            }
        }
        return limit;
    }

    /** Kept for tests that want the sorted key order the codec is supposed to produce. */
    public static List<String> sortedKeys(CompoundTag tag) {
        List<String> keys = new ArrayList<>(tag.getAllKeys());
        keys.sort(String::compareTo);
        return keys;
    }
}

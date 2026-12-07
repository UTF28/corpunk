package dev.utf28.corpunk.net;

import dev.utf28.corpunk.core.net.WireKind;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * The bounded primitives every corpunk packet reads and writes through, so that the hostile-input rules live
 * in one file instead of four.
 *
 * <p><b>Why a packet is written defensively at all.</b> A {@code SimpleChannel} hands a mod a byte stream from
 * a peer it cannot inspect: an older build, a forked build, or a purpose-made client. The failure mode this
 * guards against is not a wrong answer but a crash that takes the connection down - and a dropped connection
 * on a shared server costs every player their session, not just the one who sent the packet. So a malformed
 * message is a {@code null} (drop) with one log line, never an exception that escapes the decode lambda.
 *
 * <p><b>The NBT bomb is the worst case, hence {@link #readBody}.</b> {@code readNbt()} without an accounter
 * will happily allocate a gigabyte for a packet that arrived in fifteen kilobytes of compressed stream. Passing
 * {@link NbtAccounter} caps the decompressed bytes, which turns the worst possible memory spike in the mod into
 * a dropped packet.
 */
final class WireIo {

    /** Longest tolerated string field: a registry id or a code, not prose. */
    static final int MAX_KEY = 256;
    /** Longest tolerated list: far above any anatomy or limb set, low enough that a bad count fails at once. */
    static final int MAX_LIST = 4096;
    /** Hard ceiling on the NBT a single packet may decompress to. A 3x7x3 volume of two dozen limbs is a few
     *  kilobytes; this is headroom for a big anatomy, not for a bomb. */
    static final long MAX_NBT_BYTES = 2L * 1024 * 1024;

    private WireIo() {
    }

    /** Write side clips rather than throws: {@code writeUtf(String, int)} raises {@code EncoderException} once
     *  the limit is crossed, and a server must not die because a datapack chose a long registry name. */
    static void writeKey(FriendlyByteBuf buf, String value) {
        String safe = value == null ? "" : value;
        buf.writeUtf(safe.length() > MAX_KEY ? safe.substring(0, MAX_KEY) : safe, MAX_KEY);
    }

    /** @return the string, or {@code null} when the peer sent an over-long field (a protocol violation). */
    static String readKey(FriendlyByteBuf buf) {
        String raw = buf.readUtf(MAX_KEY + 1);
        return raw.length() > MAX_KEY ? null : raw;
    }

    static void writeKeys(FriendlyByteBuf buf, List<String> keys) {
        List<String> safe = keys == null ? List.of() : keys;
        int n = Math.min(safe.size(), MAX_LIST);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) writeKey(buf, safe.get(i));
    }

    /** @return the list, or {@code null} when the count is impossible or a field is over-long. */
    static List<String> readKeys(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        if (n < 0 || n > Math.min(MAX_LIST, buf.readableBytes())) return null;
        List<String> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String key = readKey(buf);
            if (key == null) return null;
            out.add(key);
        }
        return out;
    }

    /** Size-capped NBT read. {@code writeNbt} is null-tolerant on the write side, so an absent tag is a normal
     *  "nothing to say" rather than a violation. */
    static CompoundTag readBody(FriendlyByteBuf buf) {
        return buf.readNbt(new NbtAccounter(MAX_NBT_BYTES));
    }

    static int readRevision(FriendlyByteBuf buf) {
        int revision = buf.readVarInt();
        return revision < 0 ? -1 : revision;
    }

    /** One place for the "a decode lambda failed" log line, so every packet drops with the same shape. */
    static void dropped(WireKind kind, Throwable cause) {
        dev.utf28.corpunk.CP.log().warn("corpunk dropped a {} packet it could not read: {}",
                kind == null ? "unknown" : kind.label(), cause.toString());
    }
}

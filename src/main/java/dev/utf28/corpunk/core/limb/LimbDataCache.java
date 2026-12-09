package dev.utf28.corpunk.core.limb;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Generated limb data that has not been written back yet, keyed by uuid.
 *
 * <p><b>Nothing here is the truth.</b> The truth is the limb item's NBT (or, past the size thresholds, the
 * world's {@code SavedData}); this is a write-behind buffer, and emptying it loses nothing but the work of
 * writing it again. That is what makes the thresholds safe to hit: a flush is a performance decision, not a
 * durability one.
 *
 * <p><b>Two different limits, doing two different jobs.</b> The flush thresholds ({@link #MAX_ENTRIES},
 * {@link #MAX_BYTES}) bound how much sits in memory. The storage thresholds ({@link #MAX_LIMB_BYTES},
 * {@link #MAX_PACK_BYTES}) decide <em>where</em> a blob can live at all: an item stack tag has to stay
 * small enough to be carried in every inventory sync, and a blob that would blow that budget goes to the
 * world instead. Conflating the two would mean flushing more often does nothing about a blob that simply
 * does not fit.
 *
 * <p>Game-free: it is a map with a byte count, and its tests are the reason the offline layer exists.
 */
public final class LimbDataCache {

    /** More resident blobs than this and the next put triggers a flush. */
    public static final int MAX_ENTRIES = 16;

    /** More resident bytes than this and the next put triggers a flush. */
    public static final long MAX_BYTES = 1L << 20;

    /** A single blob past this size cannot live in an item stack tag. */
    public static final long MAX_LIMB_BYTES = 32L * 1024;

    /** A whole pack past this size cannot live in an item stack tag either. */
    public static final long MAX_PACK_BYTES = 256L * 1024;

    /** Where a blob may be stored. */
    public enum Tier {
        /** Small enough for the limb item's own tag. */
        INLINE,
        /** Too big for a stack; the item keeps only the uuid and the world keeps the data. */
        WORLD
    }

    private final Map<UUID, byte[]> resident = new LinkedHashMap<>();
    private long bytes;

    public void put(UUID key, byte[] payload) {
        if (key == null || payload == null) return;
        byte[] previous = resident.put(key, payload.clone());
        if (previous != null) bytes -= previous.length;
        bytes += payload.length;
    }

    /** A copy, so a caller cannot edit what is still waiting to be written. */
    public byte[] get(UUID key) {
        byte[] payload = key == null ? null : resident.get(key);
        return payload == null ? null : payload.clone();
    }

    public boolean contains(UUID key) {
        return key != null && resident.containsKey(key);
    }

    public boolean remove(UUID key) {
        byte[] previous = key == null ? null : resident.remove(key);
        if (previous == null) return false;
        bytes -= previous.length;
        return true;
    }

    public int size() {
        return resident.size();
    }

    public long bytes() {
        return bytes;
    }

    public boolean isEmpty() {
        return resident.isEmpty();
    }

    /** Whether the next write should be preceded by a flush. */
    public boolean shouldFlush() {
        return resident.size() > MAX_ENTRIES || bytes > MAX_BYTES;
    }

    /**
     * Everything that was waiting, in insertion order, and an empty cache.
     *
     * <p>The caller writes these back; until it does, a crash loses them, which is the trade the plan
     * accepted by choosing a resident cache over writing on every edit.
     */
    public List<Entry> drain() {
        List<Entry> out = new ArrayList<>(resident.size());
        for (Map.Entry<UUID, byte[]> entry : resident.entrySet()) {
            out.add(new Entry(entry.getKey(), entry.getValue()));
        }
        resident.clear();
        bytes = 0;
        return out;
    }

    public void clear() {
        resident.clear();
        bytes = 0;
    }

    /**
     * Where a blob may live.
     *
     * <p>Either threshold is enough on its own: one enormous limb is as unplaceable as a pack that is
     * merely too full, and "the pack is over budget" is not a reason to move a tiny blob that would fit.
     */
    public static Tier tierFor(long limbBytes, long packBytes) {
        return limbBytes > MAX_LIMB_BYTES || packBytes > MAX_PACK_BYTES ? Tier.WORLD : Tier.INLINE;
    }

    /** One blob on its way out; the payload is the cache's own copy and is safe to keep. */
    public record Entry(UUID key, byte[] payload) {

        public long bytes() {
            return payload.length;
        }
    }
}

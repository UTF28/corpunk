package dev.utf28.corpunk.core.limb;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The write-behind buffer, and the two different limits it carries.
 *
 * <p>The flush thresholds bound memory and the storage thresholds decide where a blob may live, so each
 * gets its own test: conflating them would let "flush more often" look like a fix for a blob that simply
 * does not fit in an item stack.
 */
class LimbDataCacheTest {

    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-0000000000d2");

    private static byte[] blob(int size) {
        return new byte[size];
    }

    @Test
    void aBlobComesBackAsACopy() {
        LimbDataCache cache = new LimbDataCache();
        byte[] payload = blob(8);
        cache.put(A, payload);

        payload[0] = 1;
        assertEquals(0, cache.get(A)[0], "the cache must not hand out a reference to what it will write");
        cache.get(A)[0] = 2;
        assertEquals(0, cache.get(A)[0]);
    }

    @Test
    void replacingABlobDoesNotDoubleCountIt() {
        LimbDataCache cache = new LimbDataCache();
        cache.put(A, blob(100));
        cache.put(A, blob(30));

        assertEquals(30, cache.bytes());
        assertEquals(1, cache.size());
    }

    @Test
    void moreEntriesThanTheLimitAsksForAFlush() {
        LimbDataCache cache = new LimbDataCache();
        for (int i = 0; i < LimbDataCache.MAX_ENTRIES; i++) {
            cache.put(UUID.nameUUIDFromBytes(("k" + i).getBytes(StandardCharsets.UTF_8)), blob(1));
            assertFalse(cache.shouldFlush(), "entry " + i + " is still inside the budget");
        }
        cache.put(B, blob(1));

        assertTrue(cache.shouldFlush());
    }

    @Test
    void moreBytesThanTheLimitAsksForAFlush() {
        LimbDataCache cache = new LimbDataCache();
        cache.put(A, blob((int) LimbDataCache.MAX_BYTES));
        assertFalse(cache.shouldFlush(), "exactly the budget is still inside it");

        cache.put(B, blob(1));

        assertTrue(cache.shouldFlush());
    }

    @Test
    void drainingEmptiesTheCacheAndKeepsInsertionOrder() {
        LimbDataCache cache = new LimbDataCache();
        cache.put(A, blob(4));
        cache.put(B, blob(6));

        List<LimbDataCache.Entry> drained = cache.drain();

        assertEquals(List.of(A, B), drained.stream().map(LimbDataCache.Entry::key).toList());
        assertEquals(6, drained.get(1).bytes());
        assertTrue(cache.isEmpty());
        assertEquals(0, cache.bytes());
    }

    @Test
    void removingABlobTakesItsBytesWithIt() {
        LimbDataCache cache = new LimbDataCache();
        cache.put(A, blob(10));

        assertTrue(cache.remove(A));
        assertFalse(cache.remove(A));
        assertEquals(0, cache.bytes());
        assertNull(cache.get(A));
        assertFalse(cache.contains(A));
    }

    @Test
    void nullIsNotAKeyAndNotAPayload() {
        LimbDataCache cache = new LimbDataCache();
        cache.put(null, blob(4));
        cache.put(A, null);

        assertTrue(cache.isEmpty());
        assertNull(cache.get(null));
        assertFalse(cache.contains(null));
    }

    @Test
    void oneEnormousLimbCannotLiveInAStack() {
        assertEquals(LimbDataCache.Tier.WORLD,
                LimbDataCache.tierFor(LimbDataCache.MAX_LIMB_BYTES + 1, 0));
        assertEquals(LimbDataCache.Tier.INLINE,
                LimbDataCache.tierFor(LimbDataCache.MAX_LIMB_BYTES, 0));
    }

    @Test
    void aPackOverBudgetMovesEvenASmallLimb() {
        assertEquals(LimbDataCache.Tier.WORLD,
                LimbDataCache.tierFor(16, LimbDataCache.MAX_PACK_BYTES + 1));
        assertEquals(LimbDataCache.Tier.INLINE,
                LimbDataCache.tierFor(16, LimbDataCache.MAX_PACK_BYTES));
    }

    @Test
    void drainingTwiceYieldsNothingTheSecondTime() {
        LimbDataCache cache = new LimbDataCache();
        cache.put(A, blob(4));

        assertEquals(1, cache.drain().size());
        assertEquals(0, cache.drain().size());
        assertArrayEquals(blob(0), new byte[0]);
    }
}

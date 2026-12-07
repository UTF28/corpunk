package dev.utf28.corpunk.core.net;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The rule that makes an out-of-order snapshot harmless. It has no Minecraft in it, so these assertions run in
 * the offline layer, which is the point: the convergence argument should not need two game clients.
 */
class RevisionGuardTest {

    @Test
    void theFirstSnapshotAlwaysApplies() {
        assertTrue(RevisionGuard.applies(RevisionGuard.UNSEEN, 0));
        assertTrue(RevisionGuard.applies(RevisionGuard.UNSEEN, 9_999));
        assertEquals(0, RevisionGuard.advance(RevisionGuard.UNSEEN, 0));
    }

    @Test
    void aNewerRevisionWins() {
        assertTrue(RevisionGuard.applies(3, 4));
        assertEquals(4, RevisionGuard.advance(3, 4));
    }

    /** Equal is accepted on purpose: that is what a repair request looks like from the client's side. */
    @Test
    void anEqualRevisionIsAcceptedNotDropped() {
        assertTrue(RevisionGuard.applies(7, 7));
        assertFalse(RevisionGuard.stale(7, 7));
        assertEquals(7, RevisionGuard.advance(7, 7));
    }

    @Test
    void anOlderRevisionIsDropped() {
        assertFalse(RevisionGuard.applies(7, 6));
        assertTrue(RevisionGuard.stale(7, 6));
    }

    /** Rewinding the watermark on a drop would make every later packet stale too - a permanently frozen mirror. */
    @Test
    void aDroppedPacketLeavesTheWatermarkAlone() {
        assertEquals(7, RevisionGuard.advance(7, 1));
        assertTrue(RevisionGuard.applies(7, 8), "the packet after the dropped one still applies");
    }

    @Test
    void aNegativeRevisionIsNeverApplied() {
        assertFalse(RevisionGuard.applies(RevisionGuard.UNSEEN, -2), "below the sentinel is a protocol error");
        assertFalse(RevisionGuard.applies(5, -1));
    }

    /** The property the whole design rests on: any arrival order of the same set ends at the newest state. */
    @Test
    void anyArrivalOrderConvergesOnTheNewest() {
        int[] order = {0, 4, 2, 1, 4, 7, 3, 7, 5, 7, 6};
        int watermark = RevisionGuard.UNSEEN;
        int accepted = 0;
        for (int incoming : order) {
            if (RevisionGuard.applies(watermark, incoming)) {
                accepted++;
                watermark = RevisionGuard.advance(watermark, incoming);
            }
        }
        assertEquals(7, watermark);
        assertTrue(accepted >= 4, "duplicate revisions are accepted, they are not counted as damage");
    }

    @Test
    void describeMentionsStalenessOnlyForADrop() {
        assertTrue(RevisionGuard.describe(5, 9).startsWith("accepted"));
        assertTrue(RevisionGuard.describe(RevisionGuard.UNSEEN, 0).contains("no mirror"));
        assertTrue(RevisionGuard.describe(5, 5).contains("redundant"));
        assertTrue(RevisionGuard.describe(5, 2).startsWith("dropped as stale"));
    }
}

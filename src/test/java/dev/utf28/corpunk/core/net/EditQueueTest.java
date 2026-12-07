package dev.utf28.corpunk.core.net;

import dev.utf28.corpunk.core.net.EditQueue.Entry;
import dev.utf28.corpunk.core.net.EditQueue.IntentKind;
import dev.utf28.corpunk.core.net.EditQueue.Verdict;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The contract the 9 edit packets will be written against: a drag collapses, a delta survives, a flood is
 * refused without corrupting the queue, and continuous editing still produces a snapshot. None of it needs
 * Minecraft, which is the whole reason the rule lives in {@code core/net} instead of in the handler.
 */
class EditQueueTest {

    @Test
    void aSingleEditIsQueuedInOrder() {
        EditQueue queue = new EditQueue();
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.PLACE, "arm_l", 100));
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.REMOVE, "leg_r", 100));
        List<Entry> pending = queue.pending();
        assertEquals(2, pending.size());
        assertEquals(IntentKind.PLACE, pending.get(0).kind());
        assertEquals("arm_l", pending.get(0).subject());
        assertEquals(IntentKind.REMOVE, pending.get(1).kind());
        assertTrue(pending.get(0).seq() < pending.get(1).seq(), "sequence numbers must order offers");
    }

    @Test
    void consecutiveAbsoluteEditsOnOneSubjectCollapseToTheNewest() {
        EditQueue queue = new EditQueue();
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.PLACE, "arm_l", 100));
        for (int i = 1; i < 20; i++) {
            assertEquals(Verdict.MERGED, queue.offer(IntentKind.PLACE, "arm_l", 100),
                    "the 20th place of a drag must not be a 20th edit");
        }
        assertEquals(1, queue.pendingCount());
        assertEquals(IntentKind.PLACE, queue.pending().get(0).kind());
    }

    @Test
    void aMergeKeepsTheOriginalArrivalTickSoContinuousEditingStillFlushes() {
        EditQueue queue = new EditQueue();
        queue.offer(IntentKind.PLACE, "arm_l", 100);
        assertFalse(queue.isDue(100));
        for (long tick = 100; tick <= 120; tick++) {
            queue.offer(IntentKind.PLACE, "arm_l", tick);
        }
        assertTrue(queue.isDue(102), "a merge that pushed the deadline back would starve the mirror forever");
        List<Entry> drained = queue.drain(102);
        assertEquals(1, drained.size());
        assertEquals(100, drained.get(0).arrivalTick());
        assertTrue(queue.isEmpty());
    }

    @Test
    void aRelativeEditAfterAnAbsoluteOneSurvivesTheCollapse() {
        EditQueue queue = new EditQueue();
        queue.offer(IntentKind.PLACE, "arm_l", 100);
        queue.offer(IntentKind.PLACE, "arm_l", 101);
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.ROTATE, "arm_l", 101));
        List<Entry> pending = queue.pending();
        assertEquals(2, pending.size(), "a quarter turn is not the same edit as the place that preceded it");
        assertEquals(IntentKind.PLACE, pending.get(0).kind());
        assertEquals(IntentKind.ROTATE, pending.get(1).kind());
    }

    @Test
    void anAbsoluteEditAfterARelativeOneAlsoSurvives() {
        EditQueue queue = new EditQueue();
        queue.offer(IntentKind.ROTATE, "arm_l", 100);
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.MOVE, "arm_l", 100));
        assertEquals(2, queue.pendingCount(), "collapsing the move into the rotate would lose a position");
    }

    @Test
    void aRemoveNeverMergesWithAPlaceAndViceVersa() {
        EditQueue queue = new EditQueue();
        queue.offer(IntentKind.PLACE, "arm_l", 100);
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.REMOVE, "arm_l", 100));
        queue.offer(IntentKind.PLACE, "arm_l", 100);
        List<Entry> pending = queue.pending();
        assertEquals(3, pending.size(),
                "the displaced limb has to be produced, so a remove cannot be swallowed by a place");
        assertEquals(List.of(IntentKind.PLACE, IntentKind.REMOVE, IntentKind.PLACE),
                pending.stream().map(Entry::kind).toList());
    }

    @Test
    void graftsAndExtractsNeverMergeEvenWhenIdentical() {
        EditQueue queue = new EditQueue();
        for (int i = 0; i < 5; i++) {
            assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.GRAFT, "arm_l", 100));
        }
        assertEquals(5, queue.pendingCount(), "two grafts are two world mutations, not one refined intent");
    }

    @Test
    void editsOnDifferentSubjectsNeverCollapse() {
        EditQueue queue = new EditQueue();
        queue.offer(IntentKind.PLACE, "arm_l", 100);
        queue.offer(IntentKind.PLACE, "arm_r", 100);
        assertEquals(2, queue.pendingCount(), "only the tail is mergeable, so an interleave stays two edits");
    }

    @Test
    void aWholeContainerEditUsesAnEmptySubjectAndStillMerges() {
        EditQueue queue = new EditQueue();
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.AUTO_PACK, "", 100));
        assertEquals(Verdict.MERGED, queue.offer(IntentKind.AUTO_PACK, null, 100));
        assertEquals(1, queue.pendingCount());
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.LAYER, "", 100),
                "a layer change is not an auto-pack, even though neither has a subject");
        assertEquals(2, queue.pendingCount());
        assertEquals(Verdict.REJECTED_BLANK, queue.offer(IntentKind.PLACE, "  ", 100),
                "a place with no limb key is nonsense and must not reach the container");
    }

    @Test
    void nothingIsDueInsideTheWindowAndDrainIsSilent() {
        EditQueue queue = new EditQueue();
        queue.offer(IntentKind.MOVE, "arm_l", 100);
        assertFalse(queue.isDue(100));
        assertEquals(2, queue.ticksUntilDue(100));
        assertEquals(List.of(), queue.drain(100), "draining early would push a snapshot mid-drag");
        assertEquals(1, queue.pendingCount());
        assertEquals(Verdict.MERGED, queue.offer(IntentKind.MOVE, "arm_l", 100));
        assertEquals(1, queue.pendingCount(), "an early drain must not consume the queue");
        List<Entry> flushed = queue.drain(102);
        assertEquals(1, flushed.size());
        assertEquals(List.of(), queue.drain(103), "a drained queue owes nothing further");
        assertEquals(List.of(), queue.drain(200));
    }

    @Test
    void thePendingCapStopsAStreamOfFreshSubjectsAndChangesNothingWhenHit() {
        EditQueue queue = new EditQueue(2, 3, 64);
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.ROTATE, "a", 100));
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.ROTATE, "b", 100));
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.ROTATE, "c", 100));
        List<Entry> before = queue.pending();
        assertEquals(Verdict.REJECTED_FULL, queue.offer(IntentKind.ROTATE, "d", 100));
        assertEquals(before, queue.pending(), "a rejection must be all-or-nothing");
        assertEquals(3, queue.drain(102).size(), "the three accepted edits are still owed");
    }

    @Test
    void theBurstLimitRefusesWorkTheQueueWouldOtherwiseAcceptForever() {
        EditQueue queue = new EditQueue(2, 64, 2);
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.GRAFT, "a", 100));
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.GRAFT, "b", 100));
        assertEquals(Verdict.REJECTED_THROTTLED, queue.offer(IntentKind.GRAFT, "c", 100));
        assertEquals(0, queue.budgetLeft());
        assertEquals(Verdict.REJECTED_THROTTLED, queue.offer(IntentKind.PLACE, "z", 101));
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.GRAFT, "d", 102),
                "the window has to reopen, or a throttled client is banned for the rest of the session");
        assertEquals(1, queue.budgetLeft());
    }

    @Test
    void aMergedOfferCostsNoBurstBudgetSoDraggingIsNotFlooding() {
        EditQueue queue = new EditQueue(2, 64, 2);
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.PLACE, "arm_l", 100));
        for (int i = 0; i < 50; i++) {
            assertEquals(Verdict.MERGED, queue.offer(IntentKind.PLACE, "arm_l", 100));
        }
        assertEquals(1, queue.budgetLeft(), "twenty places of one drag are one edit");
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.ROTATE, "arm_l", 100));
    }

    @Test
    void theLongestMergeRunStillFlushesExactlyOncePerWindow() {
        EditQueue queue = new EditQueue();
        long tick = 1000;
        int flushes = 0;
        for (int i = 0; i < 500; i++) {
            queue.offer(IntentKind.PLACE, "arm_l", tick);
            if (i % 3 == 0) queue.offer(IntentKind.ROTATE, "arm_l", tick);
            List<Entry> drained = queue.drain(tick);
            flushes += drained.isEmpty() ? 0 : 1;
            assertTrue(drained.size() <= 3, "a merge run must stay bounded no matter how fast edits arrive");
            tick++;
        }
        // A window closes 2 ticks after the oldest surviving edit, so the ceiling is one flush every 3 ticks.
        assertTrue(flushes >= 500 / (EditQueue.DEFAULT_WINDOW_TICKS + 1) - 5,
                "a continuously editing player must keep getting snapshots, saw " + flushes);
    }

    @Test
    void clearingOwesNothingAndLeavesTheWindowFresh() {
        EditQueue queue = new EditQueue(2, 3, 2);
        queue.offer(IntentKind.PLACE, "arm_l", 100);
        queue.offer(IntentKind.ROTATE, "arm_l", 100);
        queue.clear();
        assertTrue(queue.isEmpty());
        assertFalse(queue.isDue(500), "an empty queue is not a pending snapshot");
        assertEquals(List.of(), queue.drain(500));
        assertEquals(2, queue.budgetLeft());
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.PLACE, "arm_l", 500));
    }

    @Test
    void subjectsAreTrimmedAndClippedTheSameWayTheWireReadsThem() {
        EditQueue queue = new EditQueue();
        queue.offer(IntentKind.PLACE, "  arm_l  ", 100);
        assertEquals("arm_l", queue.pending().get(0).subject());
        String huge = "x".repeat(EditQueue.MAX_SUBJECT_LEN + 500);
        assertEquals(Verdict.ACCEPTED, queue.offer(IntentKind.PLACE, huge, 100));
        queue.offer(IntentKind.REMOVE, "arm_l", 100);
        assertEquals(EditQueue.MAX_SUBJECT_LEN, queue.pending().get(1).subject().length(),
                "an over-long subject must be clipped, never forwarded to the container");
        assertNotEquals(huge, queue.pending().get(1).subject());
    }

    @Test
    void everyIntentDeclaresWhetherItCanAbsorbItsPredecessor() {
        assertTrue(IntentKind.PLACE.mergeableInto(IntentKind.PLACE), "a repeated place is one refined edit");
        assertFalse(IntentKind.PLACE.mergeableInto(IntentKind.MOVE),
                "the move may be impossible until the place lands, so both must run");
        assertFalse(IntentKind.ROTATE.mergeableInto(IntentKind.PLACE), "a quarter turn is a delta");
        assertFalse(IntentKind.PLACE.mergeableInto(IntentKind.ROTATE), "and cannot be absorbed by one either");
        assertFalse(IntentKind.LAYER.mergeableInto(IntentKind.AUTO_PACK),
                "both use the empty subject, so a cross-kind merge would silently drop the layer change");
        assertFalse(IntentKind.GRAFT.mergeableInto(IntentKind.GRAFT), "world mutations are never redundant");
        assertFalse(IntentKind.REMOVE.isAbsolute());
        assertTrue(IntentKind.LAYER.isAbsolute() && IntentKind.AUTO_PACK.isAbsolute());
        for (IntentKind kind : IntentKind.values()) {
            assertEquals(kind.isAbsolute(), kind.mergeableInto(kind),
                    kind + " must merge with itself exactly when it is absolute");
        }
    }

    @Test
    void theRejectionTextSeparatesNonsenseFromFlooding() {
        EditQueue queue = new EditQueue(2, 1, 1);
        queue.offer(IntentKind.PLACE, "arm_l", 100);
        assertTrue(Verdict.REJECTED_BLANK.rejected());
        assertTrue(Verdict.REJECTED_FULL.rejected());
        assertTrue(Verdict.REJECTED_THROTTLED.rejected());
        assertFalse(Verdict.MERGED.rejected());
        assertFalse(Verdict.ACCEPTED.rejected());
        assertTrue(EditQueue.describe(Verdict.REJECTED_FULL, IntentKind.PLACE, "arm_r", queue)
                .contains("1 edits already queued"));
        assertTrue(EditQueue.describe(Verdict.REJECTED_BLANK, IntentKind.REMOVE, null, queue)
                .contains("no subject"));
        assertTrue(EditQueue.describe(Verdict.ACCEPTED, IntentKind.ROTATE, "arm_l", queue)
                .contains("queued rotate arm_l"));
    }
}

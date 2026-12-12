package dev.utf28.corpunk.net;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * The order the server hands volume snapshots out in, across every container and every player.
 *
 * <p><b>Why a sequence and not the grid revision.</b> A grid revision counts placements inside one grid, so it
 * says nothing about which bag a document describes: a second bag whose grid was edited less often than the
 * first looks older to a client that compares revisions, and the snapshot it was just sent gets dropped. One
 * counter that only ever grows answers "which snapshot is newer" without the client having to know what it
 * opened.
 *
 * <p>It is process-wide on purpose. Every packet a client receives was stamped after the one before it, so the
 * subsequence one client sees is monotonic too - and a reconnect to the same server keeps growing instead of
 * restarting below the watermark that client still holds. The mirror is emptied on login instead, because a
 * restarted server is the one case where the order really does begin again.
 */
public final class SnapshotOrder {

    private static final AtomicInteger LAST = new AtomicInteger();

    private SnapshotOrder() {
    }

    /** @return a stamp strictly greater than every stamp handed out before it by this process */
    public static int next() {
        return LAST.incrementAndGet();
    }
}

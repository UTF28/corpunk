package dev.utf28.corpunk.core.net;

/**
 * The rule that decides whether an incoming snapshot may overwrite the mirror a client already holds.
 *
 * <p><b>Why this is the interesting part of the network layer.</b> Packets over a real connection arrive in
 * order, but corpunk sends a snapshot from more than one place - on join, on respawn, after an accepted edit,
 * in answer to a request - and a request can be answered <em>after</em> a newer push has already landed. So a
 * stale snapshot is not a hypothetical: it is what a player sees as "the limb I just attached vanished, then
 * came back". Dropping by revision is what makes the client's view converge on the server's regardless of
 * which answer arrives last.
 *
 * <p><b>An equal revision is accepted.</b> The server's revision counts accepted edits, so two packets with
 * the same revision describe the same state; accepting the second is how a repair request works at all. The
 * cost is re-parsing a document that was already applied, which is exactly the case that a dropped first
 * packet needs to recover from.
 *
 * <p><b>A lower revision is dropped, and the watermark does not move.</b> Rewinding the watermark on a drop
 * would let the packet that follows the dropped one be judged stale too, which turns one lost datagram into a
 * permanently frozen mirror.
 */
public final class RevisionGuard {

    /** "Nothing has ever been applied here." Negative, so it cannot collide with a real revision (those start
     *  at 0 and only ever increase). */
    public static final int UNSEEN = -1;

    private RevisionGuard() {
    }

    /** @return whether a snapshot at {@code incoming} should be applied over one at {@code seen}. */
    public static boolean applies(int seen, int incoming) {
        if (incoming < 0) return false;
        return seen == UNSEEN || incoming >= seen;
    }

    /** @return the watermark to keep after seeing {@code incoming}: advanced when the packet applied, untouched
     *         when it was stale. Idempotent, so calling it with an already-applied revision is harmless. */
    public static int advance(int seen, int incoming) {
        if (!applies(seen, incoming)) return seen;
        return Math.max(seen, incoming);
    }

    /** @return whether a packet was refused because it described an older state - the branch worth counting,
     *         since a nonzero count on a healthy connection is the signature of a server that snapshots from
     *         two places out of order. */
    public static boolean stale(int seen, int incoming) {
        return !applies(seen, incoming);
    }

    /** The one-line explanation used by {@code /corpunk debug net} and by the receive log. */
    public static String describe(int seen, int incoming) {
        if (seen == UNSEEN) return "accepted (no mirror yet, revision " + incoming + ")";
        if (incoming > seen) return "accepted (" + seen + " -> " + incoming + ")";
        if (incoming == seen) return "accepted (redundant, revision " + seen + ")";
        return "dropped as stale (have " + seen + ", got " + incoming + ")";
    }
}

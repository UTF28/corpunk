package dev.utf28.corpunk.core.net;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One editor's pending volume edits, collapsed and rate limited. The server-side half of "the player dragged
 * a limb across the grid": a drag is twenty {@code PLACE}s and the world only ever needs the last one, but a
 * {@code ROTATE} after a {@code PLACE} is not noise - it is a second, different change.
 *
 * <p>The rule that makes those two statements agree is that <em>only an intent can eat an identical intent
 * on the same subject, and only when it is already at the tail</em>. An absolute intent carries the whole
 * target state (origin + orientation), so the newest one is a superset of the one it replaces. A relative
 * intent ({@link IntentKind#ROTATE}'s quarter-turn, {@link IntentKind#GRAFT}'s item spawn) carries a delta,
 * so dropping it silently loses an edit the player made and the client's mirror would keep disagreeing with
 * the server forever.
 *
 * <p>Merging keeps the <em>older</em> entry's arrival tick on purpose. If a merge pushed the deadline back,
 * a player who keeps editing at one edit per window would never see a snapshot, and "the mirror lost sync"
 * is exactly the failure this class exists to prevent. That gives the merge window a hard guarantee instead
 * of a polite one: the flush happens at {@code oldestArrivalTick + windowTicks} no matter how much arrives
 * in between.
 *
 * <p>Two limits, because they stop two different things. {@code maxPending} bounds the work queued behind a
 * client inventing fresh subjects (memory), and {@code burstPerWindow} bounds accepted work per window so a
 * client cannot stream {@code GRAFT} forever at the head of a draining queue (throughput). A merged offer
 * costs nothing: the drag case is the point of the class, and charging it would throttle honest input while
 * a flood of distinct subjects still only costs one slot each.
 *
 * <p>Deliberately Minecraft-free: no entity, no {@code IVolumeContainer}, no packet. The queue says what
 * must happen and in what order; {@code net/VolumeEditCoordinator} (C4b) is what makes it happen, and the
 * unit tests below can therefore assert the starvation and ordering guarantees without a game.
 */
public final class EditQueue {

    /** Default merge window: long enough to swallow a drag, short enough that the panel never feels laggy. */
    public static final int DEFAULT_WINDOW_TICKS = 2;

    /** Default cap on distinct edits waiting for one flush. */
    public static final int DEFAULT_MAX_PENDING = 64;

    /** Default cap on edits that cost the server real work inside one window. */
    public static final int DEFAULT_BURST_PER_WINDOW = 16;

    /** Subject ids are the same strings that go on the wire, so the same length cap and blank rule apply. */
    public static final int MAX_SUBJECT_LEN = 256;

    /**
     * Whether an intent describes a final state or a change to it, which is the only property the merge rule
     * needs. Keeping it on the kind instead of a {@code switch} in the caller means a new intent cannot
     * forget to declare itself mergeable.
     */
    public enum IntentKind {
        /** Put a limb down at an absolute origin and orientation. */
        PLACE(Merge.ABSOLUTE),
        /** Slide an existing limb to an absolute origin. */
        MOVE(Merge.ABSOLUTE),
        /** Jump to a slice layer, absolute by definition. */
        LAYER(Merge.ABSOLUTE),
        /** Auto-pack the loose pile: a whole-grid rewrite, so a second one supersedes the first. */
        AUTO_PACK(Merge.ABSOLUTE),
        /** Re-decide the whole layout, placed limbs included; same reasoning, so it merges with itself. */
        TIDY(Merge.ABSOLUTE),
        /** A quarter turn - a delta, so it never merges. */
        ROTATE(Merge.RELATIVE),
        /** Take a limb off; the displaced limb has to be produced, so two removes are two edits. */
        REMOVE(Merge.RELATIVE),
        /** Credit a limb onto a host: world mutation with items attached. */
        GRAFT(Merge.RELATIVE),
        /** Take a limb off a host and drop it: same. */
        EXTRACT(Merge.RELATIVE);

        /** The two behaviours the queue distinguishes; see {@link #mergeableInto}. */
        public enum Merge {
            ABSOLUTE, RELATIVE
        }

        private final Merge merge;

        IntentKind(Merge merge) {
            this.merge = merge;
        }

        public boolean isAbsolute() {
            return merge == Merge.ABSOLUTE;
        }

        /**
         * Can {@code newer} replace {@code older} without losing an edit? Only the very same absolute kind:
         * a second {@code PLACE} states the outcome the first was heading toward, but a {@code MOVE} after a
         * {@code PLACE} may be an edit the server cannot perform until that place lands. The same-kind
         * restriction also removes a real aliasing hazard - {@link #LAYER} and {@link #AUTO_PACK} both use
         * the empty subject, so cross-kind merging would quietly drop one of them.
         */
        public boolean mergeableInto(IntentKind older) {
            return this == older && isAbsolute();
        }
    }

    /**
     * Why an offer did not enter the queue, in the client's terms as much as the server's: {@code FULL} and
     * {@code THROTTLED} are both "you sent too much", {@code INVALID} is "you sent nonsense", and only the
     * last one is worth a disconnect-adjacent log line.
     */
    public enum Verdict {
        ACCEPTED, MERGED, REJECTED_BLANK, REJECTED_FULL, REJECTED_THROTTLED;

        public boolean rejected() {
            return this == REJECTED_BLANK || this == REJECTED_FULL || this == REJECTED_THROTTLED;
        }
    }

    /**
     * A queued edit. {@code seq} is the offer order and never reused; {@code arrivalTick} is the tick the
     * <em>surviving</em> entry first appeared, which is what the flush deadline is measured from.
     */
    public record Entry(IntentKind kind, String subject, int seq, long arrivalTick) {
    }

    private final List<Entry> pending = new ArrayList<>();
    private final int windowTicks;
    private final int maxPending;
    private final int burstPerWindow;

    private long windowStart = Long.MIN_VALUE;
    private int acceptedInWindow;
    private int nextSeq = 1;

    public EditQueue() {
        this(DEFAULT_WINDOW_TICKS, DEFAULT_MAX_PENDING, DEFAULT_BURST_PER_WINDOW);
    }

    public EditQueue(int windowTicks, int maxPending, int burstPerWindow) {
        this.windowTicks = Math.max(1, windowTicks);
        this.maxPending = Math.max(1, maxPending);
        this.burstPerWindow = Math.max(1, burstPerWindow);
    }

    /**
     * Queue one edit, or explain why it was not queued. A rejected offer changes nothing at all - not the
     * queue, not the burst counter, not the sequence numbers - so a caller can log the rejection and still
     * trust the pending list to describe the edits it will apply.
     *
     * @param subject the limb key, socket id, or empty for a whole-container edit such as auto-pack
     * @param tick    the server tick this offer arrived on, which must be monotonic for the deadline to mean
     *                anything; a tick that goes backwards only ever makes the queue flush earlier
     */
    public Verdict offer(IntentKind kind, String subject, long tick) {
        if (kind == null) return Verdict.REJECTED_BLANK;
        String key = normalise(subject);
        if (kind != IntentKind.AUTO_PACK && kind != IntentKind.LAYER && key.isEmpty()) {
            return Verdict.REJECTED_BLANK;
        }
        int windowIndex = window(tick);
        if (windowIndex != 0) {
            windowStart = tick;
            acceptedInWindow = 0;
        }
        Verdict merge = tryMerge(kind, key, tick);
        if (merge != null) return merge;
        if (pending.size() >= maxPending) return Verdict.REJECTED_FULL;
        if (acceptedInWindow >= burstPerWindow) return Verdict.REJECTED_THROTTLED;
        pending.add(new Entry(kind, key, nextSeq++, tick));
        acceptedInWindow++;
        return Verdict.ACCEPTED;
    }

    /**
     * The tail entry, if this offer collapses into it. A merge is reported as {@link Verdict#MERGED} rather
     * than silently succeeding because the caller counts accepted edits when it decides whether a snapshot is
     * owed, and a drag is one edit, not twenty.
     */
    private Verdict tryMerge(IntentKind kind, String key, long tick) {
        if (pending.isEmpty()) return null;
        Entry tail = pending.get(pending.size() - 1);
        if (!tail.subject().equals(key) || !kind.mergeableInto(tail.kind())) return null;
        pending.set(pending.size() - 1, new Entry(kind, key, nextSeq++, tail.arrivalTick()));
        return Verdict.MERGED;
    }

    /** True when a flush is due. A queue with nothing in it is never "due" - silence is not a snapshot. */
    public boolean isDue(long tick) {
        return !pending.isEmpty() && tick - oldestArrival() >= windowTicks;
    }

    /** How many ticks a caller must still wait, for log lines and for a client-side "save pending" hint. */
    public int ticksUntilDue(long tick) {
        if (pending.isEmpty()) return 0;
        return (int) Math.max(0L, windowTicks - (tick - oldestArrival()));
    }

    /**
     * Take the queued edits in arrival order and empty the queue. Returns an empty list, never {@code null},
     * when nothing is due yet - so the caller's "apply then push" path can be written without a second check.
     */
    public List<Entry> drain(long tick) {
        if (!isDue(tick) || pending.isEmpty()) return List.of();
        List<Entry> out = new ArrayList<>(pending);
        pending.clear();
        return Collections.unmodifiableList(out);
    }

    /** The edits waiting right now, in the order they will be applied. */
    public List<Entry> pending() {
        return Collections.unmodifiableList(new ArrayList<>(pending));
    }

    public int pendingCount() {
        return pending.size();
    }

    public boolean isEmpty() {
        return pending.isEmpty();
    }

    public int windowTicks() {
        return windowTicks;
    }

    /** Edits the caller is still allowed to offer this window, which is what a debug line should print. */
    public int budgetLeft() {
        return Math.max(0, burstPerWindow - acceptedInWindow);
    }

    /** Drop everything without applying it: the container was closed, the host died, the editor logged out. */
    public void clear() {
        pending.clear();
        acceptedInWindow = 0;
        windowStart = Long.MIN_VALUE;
    }

    /**
     * A one-line summary for {@code /corpunk debug} and for the rejection log: enough to tell "the player
     * edited too fast" from "the client sent a packet with no subject" without opening a debugger.
     */
    public static String describe(Verdict verdict, IntentKind kind, String subject, EditQueue queue) {
        String who = kind == null ? "?" : kind.name().toLowerCase(java.util.Locale.ROOT);
        String what = subject == null || subject.isBlank() ? "(whole container)" : subject.trim();
        return switch (verdict) {
            case ACCEPTED -> "queued " + who + " " + what + " (" + queue.pendingCount() + " pending, "
                    + queue.budgetLeft() + " left this window)";
            case MERGED -> "merged into pending " + who + " " + what + " (window still closes at tick "
                    + (queue.oldestArrival() + queue.windowTicks) + ")";
            case REJECTED_BLANK -> "dropped " + who + ": no subject";
            case REJECTED_FULL -> "dropped " + who + " " + what + ": " + queue.maxPending + " edits already queued";
            case REJECTED_THROTTLED -> "dropped " + who + " " + what + ": over " + queue.burstPerWindow
                    + " edits in one " + queue.windowTicks + "-tick window";
        };
    }

    private long oldestArrival() {
        long oldest = Long.MAX_VALUE;
        for (Entry entry : pending) oldest = Math.min(oldest, entry.arrivalTick());
        return oldest == Long.MAX_VALUE ? 0L : oldest;
    }

    /** 0 while still inside the current window, 1 once a new window has begun. */
    private int window(long tick) {
        if (windowStart == Long.MIN_VALUE) return 1;
        return tick - windowStart >= windowTicks ? 1 : 0;
    }

    private static String normalise(String subject) {
        if (subject == null) return "";
        String trimmed = subject.trim();
        return trimmed.length() > MAX_SUBJECT_LEN ? trimmed.substring(0, MAX_SUBJECT_LEN) : trimmed;
    }
}

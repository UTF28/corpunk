package dev.utf28.corpunk.core.corpse;

import dev.utf28.corpunk.core.decay.DecayModel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * The corpse bookkeeping that does not need a running server: uuid → {@link CorpseEntry}, plus a sweep that
 * prices a bounded slice of rows per call. Split from {@code CorpseLedger} (the {@code SavedData} shell) so
 * the interesting part - <b>does 200 corpses fit in a tick budget?</b> - is testable without Forge classes.
 *
 * <p>Rows iterate in {@link UUID}'s natural order (the unsigned 128-bit value) rather than insertion order.
 * A hash map's iteration order depends on which corpses were reaped in which order, so a partial sweep would
 * touch an unpredictable subset, the saved file would reshuffle on every load, and {@code /corpunk debug
 * decay} could not be diffed across runs. A defined order makes all three reproducible; the cost is a
 * {@code TreeMap} against a handful of thousand entries, which is noise next to the {@code pow} it gates.
 *
 * <p>{@link #sweepBatch} mutates nothing. It reports stage counts and stale candidates; the caller decides
 * whether a corpse is really gone (only the caller can see the entity) and whether a stage change needs a
 * sync. A sweep that also deleted would make the batch size affect the outcome, and then "one pass over 200
 * rows in slices of 16" could not be asserted equal to "one pass of 200".
 */
public final class DecayLedger {

    /** Turns a saved {@code paramsKey} into a curve; {@code null} for a key this build does not know. */
    public interface ParamsResolver {
        DecayModel.Params resolve(String paramsKey);
    }

    /**
     * One slice of one pass.
     *
     * @param stages       rows touched in this slice, counted per stage, always all four keys in declaration
     *                     order so a reader never has to guess whether a missing key meant zero or unpriced
     * @param unpriced     rows whose {@code paramsKey} resolved to nothing - reported, never defaulted
     * @param stale        rows past the grace period, as removal <em>candidates</em>
     * @param processed    rows actually visited in this slice
     * @param nextCursor   index to resume from; already wrapped, so {@code 0} means "next slice starts over"
     * @param passComplete true when this slice ran to the end of the book
     */
    public record Sweep(Map<DecayModel.Stage, Integer> stages, List<UUID> unpriced, List<UUID> stale,
                        int processed, int nextCursor, boolean passComplete) {

        public int total() {
            int sum = 0;
            for (int n : stages.values()) sum += n;
            return sum;
        }
    }

    private final Map<UUID, CorpseEntry> rows = new TreeMap<>();

    /** Insert or replace by uuid; the uuid on the row is the key, so a mismatch is a caller bug. */
    public CorpseEntry put(CorpseEntry entry) {
        if (entry == null) throw new IllegalArgumentException("cannot ledger a null corpse");
        return rows.put(entry.corpseId(), entry);
    }

    public CorpseEntry get(UUID corpseId) {
        return corpseId == null ? null : rows.get(corpseId);
    }

    public boolean contains(UUID corpseId) {
        return corpseId != null && rows.containsKey(corpseId);
    }

    public CorpseEntry remove(UUID corpseId) {
        return corpseId == null ? null : rows.remove(corpseId);
    }

    public int size() {
        return rows.size();
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }

    public void clear() {
        rows.clear();
    }

    /**
     * Drop every row a predicate names and report how many went. Kept as a predicate rather than a
     * "delete stale rows" flag because the caller is the only party that can answer "is this corpse really
     * gone" - it has the loaded entity list - and a book that deletes on its own guess is how loot vanishes.
     */
    public int removeIf(Predicate<CorpseEntry> test) {
        List<UUID> doomed = new ArrayList<>();
        for (CorpseEntry row : rows.values()) {
            if (test.test(row)) doomed.add(row.corpseId());
        }
        for (UUID id : doomed) rows.remove(id);
        return doomed.size();
    }

    /** Every row, in uuid order - the order a pass walks and the order a file is written in. */
    public List<CorpseEntry> rows() {
        return List.copyOf(rows.values());
    }

    /**
     * Price at most {@code limit} rows, resuming at {@code cursor}.
     *
     * <p>The budget is what keeps a big book cheap: a tick either has work to do or it does not, and the
     * whole book does not need repricing every 50 ms when each row is a {@code pow} and a stage compare.
     * The wrap-around makes the coverage eventual - every row is visited within {@code ceil(size / limit)}
     * passes - which is fine because a stage is only ever <em>read</em> from the elapsed time, so a row that
     * was repriced two seconds ago and a row repriced this tick yield the same answer the next time anyone
     * asks.
     *
     * @param cursor index into {@link #rows}; anything outside it clamps back into range
     * @param limit  rows this slice may visit; {@code <= 0} means "this tick does no decay work"
     * @param graceTicks how long after death a row is kept unconditionally; {@code < 0} disables reporting
     */
    public Sweep sweepBatch(long nowGameTime, int cursor, int limit, ParamsResolver resolver, long graceTicks) {
        Map<DecayModel.Stage, Integer> stages = new LinkedHashMap<>();
        for (DecayModel.Stage stage : DecayModel.Stage.values()) stages.put(stage, 0);
        List<UUID> unpriced = new ArrayList<>();
        List<UUID> stale = new ArrayList<>();
        List<UUID> ids = new ArrayList<>(rows.keySet());
        if (ids.isEmpty()) {
            return new Sweep(stages, unpriced, stale, 0, 0, true);
        }
        if (limit <= 0) {
            // Keep the cursor where it was. Returning 0 here would mean "a tick that declined to do work
            // rewinds the pass", and a scheduler under load would then only ever reprice the head of the book.
            return new Sweep(stages, unpriced, stale, 0, Math.max(0, Math.min(cursor, ids.size() - 1)), false);
        }
        int start = Math.max(0, Math.min(cursor, ids.size() - 1));
        int end = Math.min(ids.size(), start + limit);
        for (Iterator<UUID> it = ids.subList(start, end).iterator(); it.hasNext();) {
            UUID id = it.next();
            CorpseEntry row = rows.get(id);
            DecayModel.Params params = resolver == null ? null : resolver.resolve(row.paramsKey());
            if (params == null) {
                // An unknown curve is not an immortal corpse. DecayModel.vitalityAt(v, t, null) clamps and
                // returns the starting vitality, which would silently freeze every row whose datapack was
                // removed - so the row is counted, reported, and left alone for the pack to come back.
                unpriced.add(id);
                continue;
            }
            DecayModel.Stage stage = row.stageAt(nowGameTime, params);
            stages.merge(stage, 1, Integer::sum);
            if (row.outlivesGrace(nowGameTime, graceTicks)) stale.add(id);
        }
        boolean done = end >= ids.size();
        return new Sweep(stages, unpriced, stale, end - start, done ? 0 : end, done);
    }

    /** Convenience for tests and commands that want the whole book in one go, ignoring the budget. */
    public Sweep sweepAll(long nowGameTime, ParamsResolver resolver, long graceTicks) {
        return sweepBatch(nowGameTime, 0, rows.size(), resolver, graceTicks);
    }

    /** Absorb rows from another book, newest death wins; used when a ledger and an entity disagree. */
    public int absorb(Collection<CorpseEntry> other) {
        int added = 0;
        for (CorpseEntry row : other) {
            CorpseEntry existing = rows.get(row.corpseId());
            if (existing == null || row.harvestGameTime() >= existing.harvestGameTime()) {
                rows.put(row.corpseId(), row);
                if (existing == null) added++;
            }
        }
        return added;
    }

    public String describe(long nowGameTime, ParamsResolver resolver, int limit) {
        StringBuilder sb = new StringBuilder("DecayLedger rows=").append(rows.size());
        int shown = 0;
        for (CorpseEntry row : rows.values()) {
            if (shown++ >= limit) {
                sb.append(" ...+").append(rows.size() - limit);
                break;
            }
            sb.append('\n').append(row.describe(nowGameTime,
                    resolver == null ? null : resolver.resolve(row.paramsKey())));
        }
        return sb.toString();
    }
}

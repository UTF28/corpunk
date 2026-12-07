package dev.utf28.corpunk.corpse;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.corpse.CorpseEntry;
import dev.utf28.corpunk.core.corpse.DecayCurves;
import dev.utf28.corpunk.core.corpse.DecayLedger;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;

/**
 * The tick slice that keeps the corpse book warm: at most {@link #ROWS_PER_TICK} rows repriced per server
 * tick, with the cost of the last batch measured for {@code /corpunk debug decay}.
 *
 * <p>The batching is not a micro-optimisation, it is the difference between the design working and not. A
 * corpse must age while its chunk is unloaded, so the ledger reprices rows from elapsed time - and a world
 * with two hundred bodies, each an exponential, must not turn the tail of a tick into a scavenger hunt.
 * Because a row's stage is a pure function of the clock, visiting it three ticks late changes nothing a
 * reader could observe: whoever asks gets the same answer from {@link CorpseLedger#sweep}. So the pass is
 * eventual, and the only thing the budget really controls is the spike.
 *
 * <p><b>M1 leaves two jobs unfinished, both deliberate.</b> The stale rows this class reports are not yet
 * deleted - eviction needs to prove the corpse entity is really gone, which is C3b's business alongside the
 * entity itself. And no limb's stored vitality is rewritten from here: {@code LimbInstanceFactory.aged}
 * prices a limb at the moment someone cuts it, so the book never has to write to a thousand item stacks.
 * Until C3b lands, the ledger stays empty in a live world, which is the same "contract exists, second half
 * not wired" intermediate state {@code S2CLimbState} shipped in for C4.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DecayService {

    /**
     * Sixteen rows is the M1 budget: a full pass over the plan's 200-corpse world takes 13 ticks - a quarter
     * of a second - while the work in any one tick is sixteen exponentials plus a key-list copy, comfortably
     * inside the gate {@code /corpunk debug decay} checks ({@code < 4 ms}). Making it smaller only delays the
     * pass; making it larger buys nothing a clock-derived stage can tell the difference on.
     */
    public static final int ROWS_PER_TICK = 16;

    private static MinecraftServer cachedServer;
    private static CorpseLedger cachedLedger;
    private static int cursor;
    private static long millisLastBatch;
    private static int lastBatchCount;
    private static int lastStaleCount;
    private static int lastUnpricedCount;
    private static long passes;

    private DecayService() {
    }

    /**
     * End-of-tick, so anything a tick did to the world - a death, a harvest, a chunk load - is in the book
     * before the sweep reads it. Not gated on {@code haveTime()}: the slice is microseconds, and skipping
     * work whenever the tick got tight would make the report depend on unrelated load instead of the ledger.
     */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        CorpseLedger ledger = ledger(event.getServer());
        if (ledger == null || ledger.size() == 0) return;
        long started = System.nanoTime();
        DecayLedger.Sweep slice = ledger.sweep(event.getServer().overworld().getGameTime(),
                ROWS_PER_TICK, cursor);
        millisLastBatch = Math.max(0L, (System.nanoTime() - started) / 1_000_000L);
        cursor = slice.nextCursor();
        lastBatchCount = slice.processed();
        lastStaleCount = slice.stale().size();
        lastUnpricedCount = slice.unpriced().size();
        if (slice.passComplete()) passes++;
    }

    /**
     * The ledger, cached against the server that owns it. Singleplayer restarts reuse the JVM, so a cache
     * keyed on nothing at all would keep serving the previous world's book; {@link #forget} clears it when the
     * server stops.
     */
    private static CorpseLedger ledger(@Nullable MinecraftServer server) {
        if (server == null) return null;
        if (cachedServer == server && cachedLedger != null) return cachedLedger;
        cachedServer = server;
        cachedLedger = CorpseLedger.get(server);
        return cachedLedger;
    }

    /** Any thread can ask for the book through the server it already has; the cache is tick-thread state. */
    @Nullable
    public static CorpseLedger ledgerOf(MinecraftServer server) {
        return server == null ? null : CorpseLedger.get(server);
    }

    /** Rows recorded for corpses that have aged past the grace period and await proof they are really gone. */
    public static int staleCandidates(MinecraftServer server) {
        CorpseLedger ledger = ledgerOf(server);
        if (ledger == null) return 0;
        return ledger.sweep(server.overworld().getGameTime(), ledger.size(), 0).stale().size();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        forget();
    }

    /** Drop every counter and the cached book; a new world must not inherit the old one's cursor. */
    public static void forget() {
        cachedServer = null;
        cachedLedger = null;
        cursor = 0;
        millisLastBatch = 0L;
        lastBatchCount = 0;
        lastStaleCount = 0;
        lastUnpricedCount = 0;
        passes = 0L;
    }

    /** The plan's M1 gate: the tick cost of the last slice, in milliseconds. */
    public static long millisLastBatch() {
        return millisLastBatch;
    }

    public static long fullPasses() {
        return passes;
    }

    public static String report(MinecraftServer server, int rowsToShow) {
        CorpseLedger ledger = ledgerOf(server);
        if (ledger == null) return "no ledger: not on a server";
        long now = server.overworld().getGameTime();
        DecayLedger.Sweep pass = ledger.sweep(now, ledger.size(), 0);
        StringBuilder sb = new StringBuilder();
        sb.append("corpses=").append(ledger.size())
                .append(" game_time=").append(now)
                .append(" budget_rows_per_tick=").append(ROWS_PER_TICK)
                .append(" millis_last_tick_batch=").append(millisLastBatch)
                .append(" rows_last_tick_batch=").append(lastBatchCount)
                .append(" cursor=").append(cursor)
                .append(" full_passes=").append(passes);
        sb.append('\n').append("stale_candidates=").append(pass.stale().size())
                .append(" (was ").append(lastStaleCount).append(" at last tick slice)")
                .append(" unpriced=").append(pass.unpriced().size())
                .append(" (was ").append(lastUnpricedCount).append(')');
        sb.append('\n').append("stages:");
        pass.stages().forEach((stage, count) -> sb.append(' ').append(stage).append('=').append(count));
        sb.append('\n').append("gate: millis_last_tick_batch must stay < 4ms");
        int shown = 0;
        for (CorpseEntry entry : ledger.entries()) {
            if (shown++ >= rowsToShow) {
                sb.append('\n').append("... ").append(ledger.size() - rowsToShow).append(" more");
                break;
            }
            sb.append('\n').append(entry.describe(now, DecayCurves.resolve(entry.paramsKey())));
        }
        return sb.toString();
    }
}

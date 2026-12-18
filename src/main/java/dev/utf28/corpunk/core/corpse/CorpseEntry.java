package dev.utf28.corpunk.core.corpse;

import dev.utf28.corpunk.core.decay.DecayModel;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * One corpse the ledger knows about: <em>when</em> it fell and <em>what was on it</em>. Nothing else.
 *
 * <p>Vitality is deliberately absent. A stored number would have to be written on every tick to stay true,
 * which is the design ADR-0003 rejects (an unloaded chunk does not tick), and it would also be a second
 * source of truth that can disagree with {@code harvestGameTime}. One field, one formula: the reading is
 * {@link #vitalityAt}, computed from the elapsed span, so a corpse that sat in an unloaded chunk for three
 * days is as rotten as one that ticked for three days - {@link DecayModel} is additive over the span.
 *
 * <p>The stamp is a <b>game time</b> reading (ticks), not a wall-clock one, and that stays true here: two
 * servers with the same world seed and the same tick count agree about a corpse, a laptop whose clock
 * drifted does not, and a corpse that aged while the server was off would rot differently for every player
 * who restarts late. Limbs moved to real time (they age in a chest while nothing ticks); a corpse is a
 * thing in a world, so it keeps the clock ADR-0003 gave it. The curve itself is priced in real
 * milliseconds, and {@link #MILLIS_PER_TICK} is the one conversion between the two.
 *
 * @param corpseId        the corpse entity's uuid; the key the ledger and the entity share
 * @param harvestGameTime world game time at the moment of death, in ticks
 * @param limbIds         the limb instances that came off this corpse, in the order the body declared them
 * @param paramsKey       which {@link DecayModel.Params} prices this corpse; resolved by the caller, never
 *                        guessed here
 */
public record CorpseEntry(UUID corpseId, long harvestGameTime, List<String> limbIds, String paramsKey) {

    /**
     * A corpse is harvested at full vitality. Anything else - a half-rotten body pulled out of a bag - is a
     * {@code LimbInstance}, not a corpse entry, and carries its own vitality.
     */
    public static final double HARVEST_VITALITY = 1.0;

    /**
     * What a tick is worth on the real-time clock the curves are priced in. Twenty ticks a second is a
     * vanilla constant, not a balance number, so this is the one place the ledger's game time meets
     * {@link DecayModel}'s milliseconds.
     */
    public static final long MILLIS_PER_TICK = 50L;

    public CorpseEntry {
        if (corpseId == null) throw new IllegalArgumentException("a ledger row needs a corpse uuid");
        limbIds = limbIds == null ? List.of() : List.copyOf(limbIds);
        paramsKey = paramsKey == null ? "" : paramsKey;
    }

    /**
     * Never negative. If the world's game time moved backwards (a restored backup, a `/time set`), the
     * corpse keeps the stage it had instead of reviving - a body cannot un-rot, and a row that recomputed to
     * fresher meat would hand a player better loot than they earned just because someone reloaded a world.
     */
    public long elapsedTicks(long nowGameTime) {
        return Math.max(0L, nowGameTime - harvestGameTime);
    }

    /**
     * @param params the resolved curve; {@code null} means "this corpse has no price" and the caller must
     *               handle that as its own case - this method does not pick a default decay for it
     */
    public double vitalityAt(long nowGameTime, DecayModel.Params params) {
        if (params == null) return Double.NaN;
        return DecayModel.vitalityAt(HARVEST_VITALITY, elapsedTicks(nowGameTime) * MILLIS_PER_TICK, params);
    }

    /** {@code null} when the params could not be resolved, so a caller cannot print a confident stage. */
    public DecayModel.Stage stageAt(long nowGameTime, DecayModel.Params params) {
        double vitality = vitalityAt(nowGameTime, params);
        return Double.isNaN(vitality) ? null : DecayModel.stageOf(vitality);
    }

    /**
     * True when this row has outlived the grace period and may be garbage-collected. Grace is measured from
     * the death, not from "last seen", because the ledger has no way to tell a corpse the player walked
     * away from from one a plugin deleted; the caller checks entity existence before acting on this.
     */
    public boolean outlivesGrace(long nowGameTime, long graceTicks) {
        return graceTicks >= 0 && elapsedTicks(nowGameTime) > graceTicks;
    }

    /**
     * A stamp of zero or less means the body was written by something that did not know when the death
     * happened - a half-written entity file, or a {@code /summon} with no tag. Reading it as "died at the
     * epoch" would make every such corpse {@code DESICCATED} the instant it loaded, which hands a player
     * rotten meat they did not earn and, worse, makes the row a prune candidate. Treating it as "fell now"
     * is the direction that can only be corrected by waiting.
     */
    public static long stampOr(long storedGameTime, long nowGameTime) {
        return storedGameTime > 0L ? storedGameTime : nowGameTime;
    }

    /** The debug line: the row's own facts plus the one derived value, so a reader can re-derive it. */
    public String describe(long nowGameTime, DecayModel.Params params) {
        DecayModel.Stage stage = stageAt(nowGameTime, params);
        return String.format(Locale.ROOT, "corpse=%s at=%d elapsed=%d limbs=%d params=%s vit=%s stage=%s",
                corpseId, harvestGameTime, elapsedTicks(nowGameTime), limbIds.size(),
                paramsKey.isEmpty() ? "-" : paramsKey,
                stage == null ? "unpriced" : String.format(Locale.ROOT, "%.3f", vitalityAt(nowGameTime, params)),
                stage == null ? "unpriced" : stage.name());
    }
}

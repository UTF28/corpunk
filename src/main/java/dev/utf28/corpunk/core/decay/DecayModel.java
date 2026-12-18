package dev.utf28.corpunk.core.decay;

/**
 * Vitality loss over <b>real</b> time, expressed as an exponential decay so the curve is identical
 * whether it is computed in one step or in a hundred steps. That additivity is what lets a limb that
 * sat in a chest for three days be priced from a single delta instead of needing to tick.
 *
 * <p>The unit is milliseconds of wall clock, because a limb ages while the server is off and while its
 * chunk is unloaded - game time measures neither. A caller that is deliberately still on game time (the
 * corpse ledger, ADR-0003) converts at the boundary rather than carrying a second curve: see
 * {@code CorpseEntry.MILLIS_PER_TICK}.
 */
public final class DecayModel {

    /** Four bands the GUI, tooltips and loot tables can key off. */
    public enum Stage {
        FRESH,
        WILTING,
        SPOILED,
        DESICCATED
    }

    /**
     * @param halfLifeMillis vitality halves every this many milliseconds; {@code <= 0} means immortal
     * @param floorVitality  mummified meat stops here rather than reaching zero
     * @param graftPenalty   extra decay multiplier applied while the limb is installed
     */
    public record Params(double halfLifeMillis, double floorVitality, double graftPenalty) {

        /** Forty real minutes to halve - the same span the corpse curve has always meant. */
        public static Params zombieArm() {
            return new Params(40.0 * 60.0 * 1000.0, 0.05, 0.5);
        }

        public static Params immortal() {
            return new Params(0, 0.0, 0.0);
        }
    }

    private DecayModel() {
    }

    public static double vitalityAt(double startVitality, long elapsedMillis, Params p) {
        return vitalityAt(startVitality, elapsedMillis, p, false);
    }

    public static double vitalityAt(double startVitality, long elapsedMillis, Params p, boolean grafted) {
        if (p == null || p.halfLifeMillis() <= 0 || elapsedMillis <= 0) {
            return clamp(startVitality, p);
        }
        double rate = grafted ? Math.max(0.0, p.graftPenalty()) + 1.0 : 1.0;
        double halves = (elapsedMillis / p.halfLifeMillis()) * rate;
        double decayed = startVitality * Math.pow(0.5, halves);
        return clamp(decayed, p);
    }

    /** Milliseconds a limb still has before it enters the next stage; infinity if immortal. */
    public static double millisUntil(double from, double to, Params p, boolean grafted) {
        if (p == null || p.halfLifeMillis() <= 0 || to >= from) return Double.POSITIVE_INFINITY;
        double rate = grafted ? Math.max(0.0, p.graftPenalty()) + 1.0 : 1.0;
        double ratio = Math.log(to / Math.max(1e-9, from)) / Math.log(0.5);
        return ratio * p.halfLifeMillis() / rate;
    }

    public static Stage stageOf(double vitality) {
        if (vitality > 0.75) return Stage.FRESH;
        if (vitality > 0.45) return Stage.WILTING;
        if (vitality > 0.15) return Stage.SPOILED;
        return Stage.DESICCATED;
    }

    private static double clamp(double v, Params p) {
        if (!Double.isFinite(v)) v = 0.0;
        double floor = p == null ? 0.0 : Math.max(0.0, p.floorVitality());
        return Math.max(floor, Math.min(1.0, v));
    }
}

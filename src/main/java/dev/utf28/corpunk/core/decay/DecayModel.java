package dev.utf28.corpunk.core.decay;

/**
 * Vitality loss over game time, expressed as an exponential decay so the curve is identical
 * whether it is computed in one step or in a hundred ticks. That additivity is what lets an
 * unloaded corpse catch up from a single {@code elapsedTicks} delta instead of needing to tick.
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
     * @param halfLifeTicks  vitality halves every this many ticks; {@code <= 0} means immortal
     * @param floorVitality  mummified meat stops here rather than reaching zero
     * @param graftPenalty   extra decay multiplier applied while the limb is installed
     */
    public record Params(double halfLifeTicks, double floorVitality, double graftPenalty) {

        public static Params zombieArm() {
            return new Params(20 * 60 * 40, 0.05, 0.5);
        }

        public static Params immortal() {
            return new Params(0, 0.0, 0.0);
        }
    }

    private DecayModel() {
    }

    public static double vitalityAt(double startVitality, long elapsedTicks, Params p) {
        return vitalityAt(startVitality, elapsedTicks, p, false);
    }

    public static double vitalityAt(double startVitality, long elapsedTicks, Params p, boolean grafted) {
        if (p == null || p.halfLifeTicks() <= 0 || elapsedTicks <= 0) {
            return clamp(startVitality, p);
        }
        double rate = grafted ? Math.max(0.0, p.graftPenalty()) + 1.0 : 1.0;
        double halves = (elapsedTicks / p.halfLifeTicks()) * rate;
        double decayed = startVitality * Math.pow(0.5, halves);
        return clamp(decayed, p);
    }

    /** Ticks a limb still has before it enters the next stage; {@code Long.MAX_VALUE} if immortal. */
    public static double ticksUntil(double from, double to, Params p, boolean grafted) {
        if (p == null || p.halfLifeTicks() <= 0 || to >= from) return Double.POSITIVE_INFINITY;
        double rate = grafted ? Math.max(0.0, p.graftPenalty()) + 1.0 : 1.0;
        double ratio = Math.log(to / Math.max(1e-9, from)) / Math.log(0.5);
        return ratio * p.halfLifeTicks() / rate;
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

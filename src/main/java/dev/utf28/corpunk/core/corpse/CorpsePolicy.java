package dev.utf28.corpunk.core.corpse;

import java.util.Locale;
import java.util.Set;

/**
 * Whether a particular death should leave a body, and which curve prices it. Kept as a pure function of a few
 * booleans and a type id so the rule is testable without a level, a server, or a mob to kill.
 *
 * <p>This is the seam M2 replaces with datapack data. Everything here is a guess about vanilla content that a
 * pack author should be able to overrule: which mobs are "mechanical" enough not to rot, and which deaths are
 * better left without a body. Writing the guess as one function with a vocabulary ({@link Decision#reason()})
 * means the datapack swap changes the source of the booleans, not the callers.
 *
 * <p>The reason string is part of the contract, not decoration. {@code /corpunk debug corpse} prints it, and a
 * player who kills a wither and sees no body needs an answer that is not "the mod is broken".
 */
public final class CorpsePolicy {

    /** Constructs rather than carcasses: an iron golem left to rot would be a lie about what it was. */
    private static final Set<String> MECHANICAL = Set.of("minecraft:iron_golem", "minecraft:snow_golem");

    /**
     * Deaths that must not produce a body. Both are boss fights whose {@code AABB} spans dozens of blocks, and
     * an M1 corpse is a single-block placeholder - a dragon husk would occupy a courtyard and block the exit
     * of the End, which is not a bug anyone can distinguish from a broken renderer.
     */
    private static final Set<String> NO_CORPSE = Set.of("minecraft:ender_dragon", "minecraft:wither");

    /** Why a death was declined, in the words a debug line prints. */
    public static final String REASON_CORPSE = "already-a-corpse";
    public static final String REASON_SPECTATOR = "no-body-in-spectator";
    public static final String REASON_BOSS = "too-large-to-placeholder";

    /**
     * @param leavesCorpse false means no entity spawns and nothing is filed
     * @param paramsKey    the curve to file the row under; {@code null} when declined, so a caller cannot
     *                     accidentally record a row it did not mean to
     * @param reason       short stable token for the debug line - a human explanation, never parsed
     */
    public record Decision(boolean leavesCorpse, String paramsKey, String reason) {

        static final Decision FLESH = new Decision(true, DecayCurves.DEFAULT, "flesh");
        static final Decision PRESERVED = new Decision(true, DecayCurves.IMMORTAL, "mechanical-remains");

        /** A decision that spawns nothing; {@code paramsKey} stays null so a row cannot slip through. */
        public static Decision decline(String why) {
            return new Decision(false, null, why);
        }
    }

    private CorpsePolicy() {
    }

    /**
     * @param typeId    the dying entity's registry id, e.g. {@code minecraft:zombie}; null or blank is treated
     *                  as ordinary flesh rather than rejected
     * @param corpse    true when the dying entity is itself a corpse
     * @param spectator true for a player leaving the world in spectator mode, which has no body to spare
     */
    public static Decision decide(String typeId, boolean corpse, boolean spectator) {
        if (corpse) return Decision.decline(REASON_CORPSE);
        if (spectator) return Decision.decline(REASON_SPECTATOR);
        String id = normalize(typeId);
        if (NO_CORPSE.contains(id)) return Decision.decline(REASON_BOSS);
        if (MECHANICAL.contains(id)) return Decision.PRESERVED;
        return Decision.FLESH;
    }

    /** Ids are compared lowercased with the namespace intact; a pack that writes {@code MINECRAFT:Zombie} still matches. */
    static String normalize(String typeId) {
        return typeId == null ? "" : typeId.trim().toLowerCase(Locale.ROOT);
    }
}

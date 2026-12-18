package dev.utf28.corpunk.core.corpse;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which deaths leave a body is the one corpse rule a player can disagree with, so it is written as a pure
 * function with a reason token and tested here rather than observed in a world.
 *
 * <p>The reason strings are pinned because {@code /corpunk debug corpse} prints them: a player who kills an
 * iron golem and sees a grey-outlined body, then kills a wither and sees nothing, gets an explanation the log
 * can be searched for. A renamed token is a doc bug, not a free refactor.
 */
class CorpsePolicyTest {

    @Test
    void anOrdinaryDeathLeavesFleshOnTheDefaultCurve() {
        CorpsePolicy.Decision decision = CorpsePolicy.decide("minecraft:zombie", false, false);
        assertTrue(decision.leavesCorpse());
        assertEquals(DecayCurves.DEFAULT, decision.paramsKey());
        assertEquals("flesh", decision.reason());
    }

    /** A construct is not a carcass; the row must still sweep, it just must not rot. */
    @Test
    void aGolemIsFiledUnderTheCurveThatDoesNotMove() {
        CorpsePolicy.Decision golem = CorpsePolicy.decide("minecraft:iron_golem", false, false);
        assertTrue(golem.leavesCorpse());
        assertEquals(DecayCurves.IMMORTAL, golem.paramsKey());
        assertEquals("mechanical-remains", golem.reason());
        assertFalse(DecayCurves.resolve(golem.paramsKey()).halfLifeMillis() > 0.0,
                "the mechanical curve must have no half-life, or a golem rots");
    }

    @Test
    void aBossBodyIsDeclinedRatherThanDrawnAtCourtyardScale() {
        for (String boss : new String[]{"minecraft:ender_dragon", "minecraft:wither"}) {
            CorpsePolicy.Decision decision = CorpsePolicy.decide(boss, false, false);
            assertFalse(decision.leavesCorpse(), boss + " must not leave a single-block placeholder");
            assertEquals(CorpsePolicy.REASON_BOSS, decision.reason());
        }
    }

    /** The recursion guard: killing a corpse may not file a fresh row for a body that was already one. */
    @Test
    void aCorpseCannotDieIntoAnotherCorpse() {
        CorpsePolicy.Decision decision = CorpsePolicy.decide("corpunk:corpse", true, false);
        assertFalse(decision.leavesCorpse());
        assertEquals(CorpsePolicy.REASON_CORPSE, decision.reason());
    }

    /** The guard outranks every "yes": a boss-flagged corpse still produces nothing. */
    @Test
    void theCorpseFlagIsCheckedBeforeTheContentLists() {
        assertEquals(CorpsePolicy.REASON_CORPSE,
                CorpsePolicy.decide("minecraft:ender_dragon", true, false).reason());
        assertEquals(CorpsePolicy.REASON_SPECTATOR,
                CorpsePolicy.decide("minecraft:zombie", false, true).reason());
    }

    @Test
    void aSpectatorHasNoBodyToLeave() {
        CorpsePolicy.Decision decision = CorpsePolicy.decide("minecraft:player", false, true);
        assertFalse(decision.leavesCorpse());
        assertEquals(CorpsePolicy.REASON_SPECTATOR, decision.reason());
    }

    /**
     * A declined decision carries a null curve so a caller cannot file a row by reflex. The write side turns
     * an unknown key into the default; the read side must never invent one, and a record with no corpse
     * behind it is exactly the row {@code DecayLedgerTest} proves stays unpriced.
     */
    @Test
    void aDeclinedDecisionNamesNoCurve() {
        assertNull(CorpsePolicy.decide("minecraft:wither", false, false).paramsKey());
        assertNull(CorpsePolicy.decide("corpunk:corpse", true, false).paramsKey());
    }

    @Test
    void idsAreMatchedIgnoringCaseAndStrayWhitespace() {
        assertEquals(CorpsePolicy.decide("minecraft:iron_golem", false, false).paramsKey(),
                CorpsePolicy.decide("  MINECRAFT:Iron_Golem ", false, false).paramsKey());
        assertEquals(CorpsePolicy.decide("minecraft:wither", false, false).reason(),
                CorpsePolicy.decide("MINECRAFT:WITHER", false, false).reason());
    }

    /** An id the policy has never heard of is flesh, not an error: addons exist, and their mobs have bodies. */
    @Test
    void anUnknownOrMissingIdIsOrdinaryFlesh() {
        assertEquals("flesh", CorpsePolicy.decide("somemod:servant", false, false).reason());
        assertEquals("flesh", CorpsePolicy.decide(null, false, false).reason());
        assertEquals("flesh", CorpsePolicy.decide("", false, false).reason());
    }
}

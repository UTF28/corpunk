package dev.utf28.corpunk.core.corpse;

import dev.utf28.corpunk.core.decay.DecayModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A ledger row stores when a thing died, never how rotten it is. Everything here is about keeping that
 * promise: derived readings, a rollback that must not revive meat, and a grace period that is measured
 * from the death rather than from "whenever we last bothered to look".
 */
class CorpseEntryTest {

    private static final DecayModel.Params ZOMBIE = DecayModel.Params.zombieArm();
    private static final UUID ID = UUID.fromString("8f2a1c44-0000-4000-8000-000000000001");

    private static CorpseEntry row(long harvestGameTime, String paramsKey) {
        return new CorpseEntry(ID, harvestGameTime, List.of("corpunk:arm_left"), paramsKey);
    }

    /** The curve is priced in milliseconds; a ledger row is stamped in ticks, so a test needs the bridge. */
    private static long halfLifeTicks() {
        return (long) (ZOMBIE.halfLifeMillis() / CorpseEntry.MILLIS_PER_TICK);
    }

    @Test
    void aRowNeedsOnlyAUuidAndPricesNothingItself() {
        CorpseEntry fresh = row(1000L, "corpunk:zombie");
        assertEquals(0L, fresh.elapsedTicks(1000L));
        assertEquals(CorpseEntry.HARVEST_VITALITY, fresh.vitalityAt(1000L, ZOMBIE), 1.0e-12);
        assertEquals(DecayModel.Stage.FRESH, fresh.stageAt(1000L, ZOMBIE));
        assertThrows(IllegalArgumentException.class,
                () -> new CorpseEntry(null, 0L, List.of(), "k"),
                "a keyless row cannot be reconciled with the entity it describes");
    }

    @Test
    void oneHalfLifeAfterDeathMeansHalfVitality() {
        CorpseEntry fell = row(0L, "corpunk:zombie");
        long halfLife = halfLifeTicks();
        assertEquals(0.5, fell.vitalityAt(halfLife, ZOMBIE), 1.0e-9);
        assertEquals(DecayModel.Stage.WILTING, fell.stageAt(halfLife, ZOMBIE),
                "the half-life lands exactly on the FRESH/WILTING cut");
        assertEquals(0.25, fell.vitalityAt(2 * halfLife, ZOMBIE), 1.0e-9);
        assertEquals(DecayModel.Stage.SPOILED, fell.stageAt(2 * halfLife, ZOMBIE));
    }

    @Test
    void backwardsTimeLeavesTheCorpseWhereItWas() {
        CorpseEntry fell = row(20_000L, "corpunk:zombie");
        assertEquals(0L, fell.elapsedTicks(10_000L), "a restored backup must not produce negative age");
        assertEquals(CorpseEntry.HARVEST_VITALITY, fell.vitalityAt(10_000L, ZOMBIE), 1.0e-12,
                "and must not hand the player fresher meat than the death bought");
    }

    @Test
    void anUnresolvedCurveHasNoConfidentReading() {
        CorpseEntry fell = row(0L, "corpunk:from_a_removed_pack");
        assertTrue(Double.isNaN(fell.vitalityAt(1_000_000L, null)),
                "DecayModel would clamp and report full vitality; a ledger must not launder that as fresh");
        assertNull(fell.stageAt(1_000_000L, null));
        assertEquals(DecayModel.Stage.DESICCATED, fell.stageAt(1_000_000L, ZOMBIE));
    }

    @Test
    void immortalParamsKeepACorpseFreshForever() {
        CorpseEntry fell = row(0L, "corpunk:preserved");
        DecayModel.Params immortal = DecayModel.Params.immortal();
        assertEquals(1.0, fell.vitalityAt(Long.MAX_VALUE / 8, immortal), 1.0e-12);
        assertEquals(DecayModel.Stage.FRESH, fell.stageAt(Long.MAX_VALUE / 8, immortal));
    }

    @Test
    void graceIsMeasuredFromTheDeathAndNegativeDisablesIt() {
        CorpseEntry fell = row(0L, "corpunk:zombie");
        assertFalse(fell.outlivesGrace(1_000L, 1_000L), "exactly on the boundary is still inside grace");
        assertTrue(fell.outlivesGrace(1_001L, 1_000L));
        assertFalse(fell.outlivesGrace(Long.MAX_VALUE / 4, -1L),
                "a negative grace period means the caller wants no eviction candidate at all");
    }

    @Test
    void describePrintsItsOwnArithmetic() {
        CorpseEntry fell = new CorpseEntry(ID, 0L, List.of("corpunk:arm_left", "corpunk:hand_left"), "");
        String line = fell.describe(halfLifeTicks(), ZOMBIE);
        assertTrue(line.contains(ID.toString()), line);
        assertTrue(line.contains("elapsed=" + halfLifeTicks()), line);
        assertTrue(line.contains("limbs=2"), line);
        assertTrue(line.contains("params=-"), "an empty key is printed as a dash, not as nothing");
        assertTrue(line.contains("vit=0.500"), line);
        assertTrue(line.contains("stage=WILTING"), line);

        String unpriced = fell.describe(999L, null);
        assertTrue(unpriced.contains("unpriced"), unpriced);
        assertFalse(unpriced.contains("stage=FRESH"), unpriced);
    }
}

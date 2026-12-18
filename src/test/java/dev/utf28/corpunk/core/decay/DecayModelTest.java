package dev.utf28.corpunk.core.decay;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Decay is a function of elapsed time, not a per-step accumulator. That is what keeps a limb that sat in
 * a chest for three days correct: it is priced from a single delta, not from having ticked.
 */
class DecayModelTest {

    private static final DecayModel.Params ZOMBIE_ARM = DecayModel.Params.zombieArm();

    @Test
    void noElapsedTimeMeansNoChange() {
        assertEquals(1.0, DecayModel.vitalityAt(1.0, 0L, ZOMBIE_ARM), 1.0e-9);
        assertEquals(0.62, DecayModel.vitalityAt(0.62, -100L, ZOMBIE_ARM), 1.0e-9);
    }

    @Test
    void oneHalfLifeHalves() {
        double halfLife = ZOMBIE_ARM.halfLifeMillis();
        assertEquals(0.5, DecayModel.vitalityAt(1.0, (long) halfLife, ZOMBIE_ARM), 1.0e-9);
        assertEquals(0.25, DecayModel.vitalityAt(1.0, (long) (2 * halfLife), ZOMBIE_ARM), 1.0e-9);
        assertEquals(0.25, DecayModel.vitalityAt(0.5, (long) halfLife, ZOMBIE_ARM), 1.0e-9);
    }

    @Test
    void splittingTheWindowEqualsSpanningIt() {
        long a = 3_000L;
        long b = 7_500L;
        double direct = DecayModel.vitalityAt(1.0, a + b, ZOMBIE_ARM);
        double stepped = DecayModel.vitalityAt(DecayModel.vitalityAt(1.0, a, ZOMBIE_ARM), b, ZOMBIE_ARM);
        assertEquals(direct, stepped, 1.0e-12,
                "catch-up advance must equal tick-by-tick decay");
    }

    @Test
    void manySmallStepsMatchOneBigStep() {
        long total = 60_000L;
        double chunked = 1.0;
        for (long t = 0; t < total; t += 100L) {
            chunked = DecayModel.vitalityAt(chunked, 100L, ZOMBIE_ARM);
        }
        assertEquals(DecayModel.vitalityAt(1.0, total, ZOMBIE_ARM), chunked, 1.0e-9);
    }

    @Test
    void decaysToTheFloorAndNeverBelow() {
        double millennia = DecayModel.vitalityAt(1.0, Long.MAX_VALUE / 4, ZOMBIE_ARM);
        assertEquals(ZOMBIE_ARM.floorVitality(), millennia, 1.0e-9);
        assertTrue(millennia > 0.0, "mummified meat is still lootable");
    }

    @Test
    void immortalParamsNeverDecay() {
        DecayModel.Params immortal = DecayModel.Params.immortal();
        assertEquals(1.0, DecayModel.vitalityAt(1.0, 10_000_000L, immortal), 1.0e-9);
        assertEquals(0.4, DecayModel.vitalityAt(0.4, 10_000_000L, immortal), 1.0e-9);
        assertTrue(Double.isInfinite(DecayModel.millisUntil(1.0, 0.5, immortal, false)));
    }

    @Test
    void graftedLimbsDecayFaster() {
        long elapsed = 12_000L;
        double loose = DecayModel.vitalityAt(1.0, elapsed, ZOMBIE_ARM);
        double grafted = DecayModel.vitalityAt(1.0, elapsed, ZOMBIE_ARM, true);
        assertTrue(grafted < loose,
                "installation is a wound; an attached limb must spoil quicker than one in a bag");
        assertEquals(DecayModel.vitalityAt(1.0, (long) (elapsed * 1.5), ZOMBIE_ARM), grafted, 1.0e-12,
                "graftPenalty 0.5 means rate 1.5: 1.5x the elapsed time, not 1.5x the loss");
    }

    @Test
    void stageThresholdsMatchTheDocumentedCutPoints() {
        assertEquals(DecayModel.Stage.FRESH, DecayModel.stageOf(0.80));
        assertEquals(DecayModel.Stage.FRESH, DecayModel.stageOf(0.75001));
        assertEquals(DecayModel.Stage.WILTING, DecayModel.stageOf(0.75));
        assertEquals(DecayModel.Stage.WILTING, DecayModel.stageOf(0.4501));
        assertEquals(DecayModel.Stage.SPOILED, DecayModel.stageOf(0.45));
        assertEquals(DecayModel.Stage.SPOILED, DecayModel.stageOf(0.1501));
        assertEquals(DecayModel.Stage.DESICCATED, DecayModel.stageOf(0.15));
        assertEquals(DecayModel.Stage.DESICCATED, DecayModel.stageOf(0.0));
    }

    @Test
    void millisUntilLandsOnTheRequestedStageBoundary() {
        double target = 0.45;
        double millis = DecayModel.millisUntil(1.0, target, ZOMBIE_ARM, false);
        assertEquals(DecayModel.Stage.SPOILED, DecayModel.stageOf(target));
        // millisUntil answers in fractions while a caller counts whole milliseconds, so the contract is a
        // bracket rather than an equality: a millisecond before the crossing the limb has not decayed that
        // far, on or after it it has. Casting the fraction to long silently floors it, which is exactly
        // the off-by-one bug this pins down.
        assertTrue(DecayModel.vitalityAt(1.0, (long) Math.floor(millis) - 1, ZOMBIE_ARM) > target,
                "still above the stage line a millisecond earlier");
        assertTrue(DecayModel.vitalityAt(1.0, (long) Math.ceil(millis), ZOMBIE_ARM) <= target,
                "the boundary millisecond must have crossed the stage line");
    }

    @Test
    void millisUntilIsInfinityWhenThereIsNothingToDecay() {
        assertTrue(Double.isInfinite(DecayModel.millisUntil(0.5, 0.5, ZOMBIE_ARM, false)));
        assertTrue(Double.isInfinite(DecayModel.millisUntil(0.5, 0.9, ZOMBIE_ARM, false)));
    }

    @Test
    void graftingShortensTheRemainingClock() {
        double loose = DecayModel.millisUntil(1.0, 0.45, ZOMBIE_ARM, false);
        double grafted = DecayModel.millisUntil(1.0, 0.45, ZOMBIE_ARM, true);
        assertEquals(loose / 1.5, grafted, 1.0e-6);
    }

    @Test
    void outOfRangeInputIsClampedInsteadOfThrown() {
        assertTrue(DecayModel.vitalityAt(9.0, 1_000L, ZOMBIE_ARM) <= 1.0);
        assertTrue(DecayModel.vitalityAt(Double.NaN, 1_000L, ZOMBIE_ARM) >= 0.0);
        assertTrue(DecayModel.vitalityAt(1.0, 1_000L, null) == 1.0,
                "null params means no decay model configured, not a crash");
    }
}

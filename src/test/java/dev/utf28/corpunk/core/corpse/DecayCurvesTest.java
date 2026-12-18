package dev.utf28.corpunk.core.corpse;

import dev.utf28.corpunk.core.decay.DecayModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The ledger names a curve instead of storing one, so the name has to mean the same thing on every read.
 * These tests pin the vocabulary and - more importantly - the unknown-key answer, which is the difference
 * between "this pack is missing" and "these corpses are immortal".
 */
class DecayCurvesTest {

    @Test
    void everyKeyTheLedgerMightNameResolves() {
        assertEquals(List.of(DecayCurves.ZOMBIE, DecayCurves.IMMORTAL), DecayCurves.keys());
        for (String key : DecayCurves.keys()) {
            assertNotNull(DecayCurves.resolve(key), key + " is advertised but has no curve");
            assertTrue(DecayCurves.isKnown(key));
        }
        assertTrue(DecayCurves.isKnown(DecayCurves.DEFAULT));
    }

    @Test
    void anUnknownKeyIsNothingRatherThanSomethingSafe() {
        assertNull(DecayCurves.resolve("corpunk:from_a_removed_pack"));
        assertFalse(DecayCurves.isKnown("corpunk:from_a_removed_pack"));
        assertNull(DecayCurves.resolve(null));
        assertNull(DecayCurves.resolve(""));
        assertNull(DecayCurves.resolve(DecayCurves.ZOMBIE.toUpperCase(Locale.ROOT)),
                "keys are ids, so case is part of them");
    }

    @Test
    void theNamedCurvesBehaveAsTheirNamesClaim() {
        DecayModel.Params zombie = DecayCurves.resolve(DecayCurves.ZOMBIE);
        assertEquals(40.0 * 60.0 * 1000.0, zombie.halfLifeMillis(), 0.0, "forty real minutes to half");
        assertTrue(zombie.floorVitality() > 0.0, "fully rotted meat must stay lootable");
        DecayModel.Params preserved = DecayCurves.resolve(DecayCurves.IMMORTAL);
        assertEquals(1.0, DecayModel.vitalityAt(1.0, 10_000_000L, preserved), 1.0e-12);
    }

    @Test
    void aRowFiledUnderANamedCurveSurvivesADeathAndItsReading() {
        UUID corpse = new UUID(0L, 7L);
        CorpseEntry entry = new CorpseEntry(corpse, 1_000L, List.of("corpunk:arm_left"), DecayCurves.ZOMBIE);
        DecayLedger ledger = new DecayLedger();
        ledger.put(entry);
        long later = 1_000L + (long) (DecayCurves.resolve(DecayCurves.ZOMBIE).halfLifeMillis()
                / CorpseEntry.MILLIS_PER_TICK);
        assertEquals(0.5, ledger.get(corpse).vitalityAt(later, DecayCurves.resolve(entry.paramsKey())), 1.0e-9);
    }
}

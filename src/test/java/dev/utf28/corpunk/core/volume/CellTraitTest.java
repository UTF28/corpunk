package dev.utf28.corpunk.core.volume;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CellTraitTest {

    @Test
    void anEmptyRequirementIsAlwaysSatisfied() {
        assertTrue(CellTrait.has(CellTrait.NONE, CellTrait.NONE));
        assertTrue(CellTrait.has(CellTrait.DEFAULT, CellTrait.NONE));
    }

    @Test
    void everyRequiredBitMustBePresent() {
        assertTrue(CellTrait.has(CellTrait.EDITABLE | CellTrait.STORABLE, CellTrait.STORABLE));
        assertTrue(CellTrait.has(CellTrait.EDITABLE | CellTrait.STORABLE,
                CellTrait.EDITABLE | CellTrait.STORABLE));
        assertFalse(CellTrait.has(CellTrait.STORABLE, CellTrait.EDITABLE));
        assertFalse(CellTrait.has(CellTrait.EDITABLE | CellTrait.STORABLE,
                CellTrait.EDITABLE | CellTrait.CUTTABLE),
                "a cell with extra traits must still fail a requirement it does not carry");
    }

    @Test
    void aCellWithNoTraitsSatisfiesNothingButAnEmptyRequirement() {
        assertFalse(CellTrait.has(CellTrait.NONE, CellTrait.EDITABLE));
        assertFalse(CellTrait.has(CellTrait.NONE, CellTrait.STORABLE));
    }

    @Test
    void theDefaultMaskIsAHostThatAllowsBothEditingAndStorage() {
        assertEquals(CellTrait.EDITABLE | CellTrait.STORABLE, CellTrait.DEFAULT);
        assertTrue(CellTrait.has(CellTrait.DEFAULT, CellTrait.EDITABLE));
        assertTrue(CellTrait.has(CellTrait.DEFAULT, CellTrait.STORABLE));
    }

    @Test
    void reservedTraitsDoNotCollideWithTheShippedOnes() {
        int[] all = {CellTrait.EDITABLE, CellTrait.STORABLE, CellTrait.CUTTABLE,
                CellTrait.STERILE, CellTrait.POWERED};
        for (int i = 0; i < all.length; i++) {
            assertEquals(1, Integer.bitCount(all[i]), "trait " + i + " must be a single bit");
            for (int j = i + 1; j < all.length; j++) {
                assertEquals(0, all[i] & all[j], "traits " + i + " and " + j + " overlap");
            }
        }
    }
}

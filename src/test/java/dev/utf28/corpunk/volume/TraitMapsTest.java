package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.core.volume.CellTrait;
import dev.utf28.corpunk.core.volume.CellTraitMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The bag's trait map is the whole of what M1 says about cells: the upper half is hand-editable, the
 * whole volume is storable, and the split is a parameter rather than a constant so a later host can
 * pick a different one.
 */
class TraitMapsTest {

    @Test
    void theShippedBagEditsItsUpperHalfAndStoresEverywhere() {
        CellTraitMap map = TraitMaps.specimenBag();
        assertEquals(StackVolumeStore.BAG_WIDTH, map.width());
        assertEquals(StackVolumeStore.BAG_HEIGHT, map.height());
        assertEquals(StackVolumeStore.BAG_DEPTH, map.depth());
        assertEquals(48, map.countWith(CellTrait.EDITABLE));
        assertEquals(96, map.countWith(CellTrait.STORABLE));
        assertEquals(CellTrait.STORABLE, map.at(0, 2, 0));
        assertEquals(CellTrait.EDITABLE | CellTrait.STORABLE, map.at(0, 3, 0));
        assertEquals(CellTrait.EDITABLE | CellTrait.STORABLE, map.at(3, 5, 3));
    }

    @Test
    void theEditableShareIsAParameter() {
        assertEquals(0, TraitMaps.specimenBag(4, 6, 4, 0.0).countWith(CellTrait.EDITABLE));
        assertEquals(96, TraitMaps.specimenBag(4, 6, 4, 1.0).countWith(CellTrait.EDITABLE));
        assertEquals(32, TraitMaps.specimenBag(4, 6, 4, 0.25).countWith(CellTrait.EDITABLE));
        // An odd height rounds to the nearest layer rather than truncating the editing area away.
        assertEquals(2, TraitMaps.specimenBag(1, 3, 1, 0.5).countWith(CellTrait.EDITABLE));
    }

    @Test
    void aFractionOutsideTheRangeIsRefusedRatherThanRounded() {
        assertThrows(IllegalArgumentException.class, () -> TraitMaps.specimenBag(4, 6, 4, -0.1));
        assertThrows(IllegalArgumentException.class, () -> TraitMaps.specimenBag(4, 6, 4, 1.1));
        assertThrows(IllegalArgumentException.class, () -> TraitMaps.specimenBag(4, 6, 4, Double.NaN));
    }
}

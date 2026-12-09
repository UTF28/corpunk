package dev.utf28.corpunk.core.volume;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CellTraitMapTest {

    @Test
    void aUniformMapGivesEveryCellTheSameMask() {
        CellTraitMap map = CellTraitMap.of(2, 3, 4, CellTrait.STORABLE);
        assertEquals(24, map.capacity());
        for (int i = 0; i < map.capacity(); i++) {
            assertEquals(CellTrait.STORABLE, map.at(i));
        }
    }

    @Test
    void splitYDividesAtTheGivenLayer() {
        CellTraitMap map = CellTraitMap.splitY(2, 4, 1, 2,
                CellTrait.EDITABLE | CellTrait.STORABLE, CellTrait.STORABLE);
        assertEquals(CellTrait.STORABLE, map.at(0, 0, 0));
        assertEquals(CellTrait.STORABLE, map.at(1, 1, 0));
        assertEquals(CellTrait.EDITABLE | CellTrait.STORABLE, map.at(0, 2, 0));
        assertEquals(CellTrait.EDITABLE | CellTrait.STORABLE, map.at(1, 3, 0));
        assertEquals(4, map.countWith(CellTrait.EDITABLE));
        assertEquals(8, map.countWith(CellTrait.STORABLE));
    }

    @Test
    void splitYClampsRatherThanRejectingAnImpossibleLayer() {
        assertEquals(4, CellTraitMap.splitY(1, 4, 1, -3, CellTrait.EDITABLE, CellTrait.STORABLE)
                .countWith(CellTrait.EDITABLE), "a negative split edits everything");
        assertEquals(0, CellTraitMap.splitY(1, 4, 1, 99, CellTrait.EDITABLE, CellTrait.STORABLE)
                .countWith(CellTrait.EDITABLE), "a split past the top edits nothing");
        assertEquals(4, CellTraitMap.splitY(1, 4, 1, 0, CellTrait.EDITABLE, CellTrait.STORABLE)
                .countWith(CellTrait.EDITABLE), "a split at the bottom edits everything");
    }

    @Test
    void readingOutsideTheMapIsNoneRatherThanAnIndexError() {
        CellTraitMap map = CellTraitMap.of(2, 2, 2, CellTrait.STORABLE);
        assertEquals(CellTrait.NONE, map.at(-1, 0, 0));
        assertEquals(CellTrait.NONE, map.at(2, 0, 0));
        assertEquals(CellTrait.NONE, map.at(0, 2, 0));
        assertEquals(CellTrait.NONE, map.at(0, 0, 2));
        assertEquals(CellTrait.NONE, map.at(-1));
        assertEquals(CellTrait.NONE, map.at(map.capacity()));
    }

    @Test
    void wordsRoundTripThroughFromWords() {
        CellTraitMap map = CellTraitMap.splitY(2, 2, 2, 1, CellTrait.EDITABLE, CellTrait.STORABLE);
        assertEquals(map, CellTraitMap.fromWords(2, 2, 2, map.words()));
        assertEquals(map.hashCode(), CellTraitMap.fromWords(2, 2, 2, map.words()).hashCode());
        assertNotEquals(map, CellTraitMap.of(2, 2, 2, CellTrait.STORABLE));
    }

    @Test
    void wordsAreACopySoACallerCannotRewriteTheMap() {
        CellTraitMap map = CellTraitMap.of(2, 1, 1, CellTrait.STORABLE);
        int[] words = map.words();
        Arrays.fill(words, CellTrait.NONE);
        assertEquals(CellTrait.STORABLE, map.at(0, 0, 0));
    }

    @Test
    void fromWordsPadsAndTruncatesRatherThanRejecting() {
        CellTraitMap padded = CellTraitMap.fromWords(2, 2, 2, new int[]{CellTrait.NONE});
        assertEquals(CellTrait.NONE, padded.at(0));
        assertEquals(CellTrait.DEFAULT, padded.at(1), "an uncovered cell keeps what a fresh grid has");

        CellTraitMap truncated = CellTraitMap.fromWords(1, 1, 1,
                new int[]{CellTrait.STORABLE, CellTrait.NONE, CellTrait.NONE});
        assertEquals(CellTrait.STORABLE, truncated.at(0));

        assertEquals(CellTraitMap.of(2, 2, 2, CellTrait.DEFAULT), CellTraitMap.fromWords(2, 2, 2, null));
    }

    @Test
    void applyToWritesTheMapAndLeavesUncoveredCellsAlone() {
        VolumeGrid grid = new VolumeGrid(3, 1, 1);
        grid.fillTraits(CellTrait.NONE);

        CellTraitMap.of(2, 1, 1, CellTrait.EDITABLE).applyTo(grid);
        assertEquals(CellTrait.EDITABLE, grid.traitsAt(0, 0, 0));
        assertEquals(CellTrait.EDITABLE, grid.traitsAt(1, 0, 0));
        assertEquals(CellTrait.NONE, grid.traitsAt(2, 0, 0),
                "a map that says nothing about a cell must not be read as forbidding it");
    }

    @Test
    void applyToNeverBumpsTheRevisionOrDirtiesASave() {
        VolumeGrid grid = new VolumeGrid(4, 6, 4);
        int revision = grid.revision();
        CellTraitMap.splitY(4, 6, 4, 3, CellTrait.EDITABLE | CellTrait.STORABLE, CellTrait.STORABLE)
                .applyTo(grid);
        assertEquals(revision, grid.revision(), "a trait map describes the host, not an edit");
        assertArrayEquals(grid.traitWords(),
                CellTraitMap.splitY(4, 6, 4, 3, CellTrait.EDITABLE | CellTrait.STORABLE, CellTrait.STORABLE)
                        .words());
    }

    @Test
    void applyToSurvivesAGridOfAnotherSize() {
        VolumeGrid grid = new VolumeGrid(2, 2, 2);
        CellTraitMap.of(2, 2, 2, CellTrait.STORABLE).applyTo(grid);
        assertEquals(CellTrait.STORABLE, grid.traitsAt(1, 1, 1));

        // A rejected document loads into a 1x1x1 grid; the map must survive that rather than throw.
        VolumeGrid tiny = new VolumeGrid(1, 1, 1);
        CellTraitMap.splitY(4, 6, 4, 3, CellTrait.EDITABLE, CellTrait.STORABLE).applyTo(tiny);
        assertEquals(CellTrait.STORABLE, tiny.traitsAt(0, 0, 0));
    }

    @Test
    void aDegenerateMapIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> CellTraitMap.of(0, 1, 1, CellTrait.STORABLE));
        assertThrows(IllegalArgumentException.class, () -> CellTraitMap.of(1, -1, 1, CellTrait.STORABLE));
        assertThrows(IllegalArgumentException.class,
                () -> CellTraitMap.fromWords(1, 1, 0, new int[0]));
    }
}

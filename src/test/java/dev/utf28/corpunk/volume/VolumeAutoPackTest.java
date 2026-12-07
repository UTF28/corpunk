package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Placement;
import dev.utf28.corpunk.core.volume.Voxel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Auto-pack is the one edit that rewrites many cells at once, so the things pinned here are the ones a player
 * notices going wrong: did everything actually fit, did the earliest layer win, is the answer the same next
 * time, and does a bag with no room leave the loose pile intact.
 */
class VolumeAutoPackTest {

    private static final LimbShape BAR = LimbShape.of("corpunk:bar",
            Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0), new Voxel(2, 0, 0)), Voxel.ZERO, List.of());
    private static final LimbShape CAP = LimbShape.of("corpunk:cap", Set.of(Voxel.ZERO), Voxel.ZERO,
            List.of());
    private static final Map<String, LimbShape> SHAPES = Map.of("corpunk:bar", BAR, "corpunk:cap", CAP);

    private static LimbInstance limb(String shapeId, String salt) {
        UUID id = LimbInstance.deterministicId("autopack", List.of(shapeId, salt));
        return new LimbInstance(id, LimbId.parse(shapeId), shapeId,
                LimbAttributes.of(Map.of("corpunk:mass", 1.5)), 0.9, Origin.unknown(), 42L,
                Set.of("corpunk:limb"));
    }

    private static VolumeContainer bag(int w, int h, int d) {
        return VolumeContainer.fresh(w, h, d, SHAPES::get);
    }

    @Test
    void aLoosePileThatFitsEndsUpEntirelyPlaced() {
        VolumeContainer container = bag(4, 6, 4);
        container.addLoose(limb("corpunk:bar", "a"));
        container.addLoose(limb("corpunk:cap", "b"));
        assertEquals(2, container.loose().size());

        VolumeAutoPack.Result result = VolumeAutoPack.pack(container);

        assertTrue(result.complete(), "incomplete: " + result.incomplete());
        assertEquals(2, result.placed().size());
        assertEquals(0, container.loose().size(), "a packed limb must leave the loose pile, not stay in both");
        assertEquals(2, container.placed().size());
        assertEquals(BAR.cellCount() + CAP.cellCount(), result.cellsUsed());
    }

    /** The rule the 2D slice panel depends on: earliest cell first, not earliest rotation tried. */
    @Test
    void theFirstLooseLimbLandsOnTheLowestLayerAtTheOrigin() {
        VolumeContainer container = bag(4, 6, 4);
        LimbInstance bar = limb("corpunk:bar", "a");
        container.addLoose(bar);
        VolumeAutoPack.pack(container);

        Placement placed = container.placementOf(bar.id().toString());
        assertNotNull(placed, "the limb was packed but no placement was recorded");
        assertEquals(Voxel.ZERO, placed.origin());
    }

    /** A limb already in the way has to be routed around, or auto-pack would overwrite the player's work. */
    @Test
    void existingOccupancyIsRespectedAndNothingOverlaps() {
        VolumeContainer container = bag(4, 6, 4);
        LimbInstance pinned = limb("corpunk:bar", "pinned");
        container.place(pinned, Voxel.ZERO, dev.utf28.corpunk.core.volume.Orientation.IDENTITY);
        container.addLoose(limb("corpunk:bar", "loose"));
        container.addLoose(limb("corpunk:cap", "cap"));

        VolumeAutoPack.Result result = VolumeAutoPack.pack(container);

        assertTrue(result.complete(), "incomplete: " + result.incomplete());
        assertEquals(Voxel.ZERO, container.placementOf(pinned.id().toString()).origin(),
                "a manual placement must never be moved by a repack");
        assertEquals(3 + 3 + 1, container.grid().occupiedCells(),
                "occupancy must equal the sum of the limbs, which is the no-overlap statement");
    }

    /**
     * Ordering is the contract: largest shape first, and a tie broken by shape id then limb id. Any other
     * order makes two loads of the same bag pack differently, which reads as a corrupted save.
     */
    @Test
    void theSameBagPacksTheSameWayTwice() {
        VolumeContainer first = bag(4, 3, 2);
        VolumeContainer second = bag(4, 3, 2);
        for (String salt : List.of("a", "b", "c")) {
            first.addLoose(limb("corpunk:bar", salt));
            second.addLoose(limb("corpunk:bar", salt));
            first.addLoose(limb("corpunk:cap", salt));
            second.addLoose(limb("corpunk:cap", salt));
        }
        VolumeAutoPack.pack(first);
        VolumeAutoPack.pack(second);
        assertEquals(first.grid().placements(), second.grid().placements(),
                "packing is deterministic: same loose pile, same grid, same placements");
        assertEquals(first.grid().revision(), second.grid().revision());
    }

    /** No room is an answer, not a crash: the leftovers stay loose and the grid keeps what already fit. */
    /** No room is an answer, not a crash: the leftovers stay loose and the grid keeps what already fit. */
    @Test
    void anOversizedPileReportsTheShapesThatDidNotFit() {
        VolumeContainer container = bag(3, 2, 2);
        for (String salt : List.of("a", "b", "c", "d", "e")) {
            container.addLoose(limb("corpunk:bar", salt));
        }

        VolumeAutoPack.Result result = VolumeAutoPack.pack(container);

        assertFalse(result.complete());
        assertEquals(4, result.placed().size(),
                "twelve cells hold four 3-cell bars exactly, one per row");
        assertEquals(12, container.grid().occupiedCells(), "the bag is full to exactly its capacity");
        assertEquals(1, container.loose().size(), "the limb that would not fit has to stay loose, not vanish");
        assertEquals(List.of("corpunk:bar"), result.incomplete());
    }

    /** A shape the pack does not know is reported by id and costs nothing, because a datapack can withdraw one. */
    @Test
    void anUnknownShapeIsReportedRatherThanThrown() {
        VolumeContainer container = VolumeContainer.fresh(4, 6, 4, id -> null);
        container.addLoose(limb("corpunk:bar", "a"));
        VolumeAutoPack.Result result = VolumeAutoPack.pack(container);

        assertTrue(result.nothingHappened());
        assertEquals(List.of("corpunk:bar"), result.incomplete());
        assertEquals(0, result.cellsUsed());
        assertEquals(1, container.loose().size());
    }

    /** An empty loose pile must not bump the grid revision - a no-op edit that resyncs clients is a loop. */
    @Test
    void packingNothingChangesNothing() {
        VolumeContainer container = bag(4, 6, 4);
        int before = container.grid().revision();
        VolumeAutoPack.Result result = VolumeAutoPack.pack(container);

        assertEquals(List.of(), result.placed());
        assertEquals(List.of(), result.incomplete());
        assertTrue(result.complete());
        assertEquals(before, container.grid().revision(), "an empty repack owes nobody a snapshot");
        assertEquals(0, VolumeAutoPack.pack(null).placed().size());
    }
}

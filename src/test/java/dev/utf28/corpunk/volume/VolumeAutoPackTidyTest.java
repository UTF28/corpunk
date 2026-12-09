package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.core.volume.CellTrait;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Orientation;
import dev.utf28.corpunk.core.volume.Placement;
import dev.utf28.corpunk.core.volume.Voxel;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The "tidy" half of {@link VolumeAutoPack}: what re-deciding the whole layout is allowed to do, and what
 * the 2x2x2 proxy may not be trusted with.
 *
 * <p>The proxy is coarse on purpose - a bag downsamples to 2x3x2 - so the rules worth pinning are the
 * negative ones: the proxy never decides placement, a limb the proxy cannot plan still lands, and nothing
 * is ever dropped. The positive claim ("denser") is pinned by the one test that builds a layout a hand
 * edit could create and a re-layout can undo.
 */
class VolumeAutoPackTidyTest {

    private static final LimbShape CAP = LimbShape.of("corpunk:cap", Set.of(Voxel.ZERO), Voxel.ZERO, List.of());
    private static final LimbShape BLOCK = box("corpunk:block", 2, 2, 2);
    private static final LimbShape CUBE = box("corpunk:cube", 4, 4, 4);
    private static final Map<String, LimbShape> SHAPES = Map.of("corpunk:cap", CAP, "corpunk:block", BLOCK,
            "corpunk:cube", CUBE);

    private static LimbShape box(String id, int w, int h, int d) {
        Set<Voxel> cells = new HashSet<>();
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                for (int z = 0; z < d; z++) {
                    cells.add(new Voxel(x, y, z));
                }
            }
        }
        return LimbShape.of(id, cells, Voxel.ZERO, List.of());
    }

    private static LimbInstance limb(String shapeId, String salt) {
        return new LimbInstance(LimbInstance.deterministicId("tidy", List.of(shapeId, salt)),
                LimbId.parse(shapeId), shapeId,
                LimbAttributes.of(Map.of("corpunk:mass", 1.5)), 0.9, Origin.unknown(), 42L,
                Set.of("corpunk:limb"));
    }

    private static VolumeContainer bag(int w, int h, int d) {
        return VolumeContainer.fresh(w, h, d, SHAPES::get);
    }

    private static Voxel proxyOf(Voxel origin) {
        return new Voxel(origin.x() / 2, origin.y() / 2, origin.z() / 2);
    }

    /**
     * The reason tidy exists: a limb dropped in the middle of a bag can block a bigger limb that would fit
     * perfectly well if the first one were moved. {@code pack} cannot help - it leaves placed limbs alone -
     * and tidy can, because it starts again from an empty grid.
     */
    @Test
    void tidyReDecidesALayoutThatBlocksALimbPackCannotPlace() {
        VolumeContainer container = bag(4, 6, 4);
        LimbInstance blocker = limb("corpunk:block", "a");
        LimbInstance big = limb("corpunk:cube", "b");
        assertTrue(container.place(blocker, new Voxel(1, 1, 1), Orientation.IDENTITY));
        assertTrue(container.addLoose(big));

        VolumeAutoPack.Result packed = VolumeAutoPack.pack(container);
        assertFalse(packed.complete(), "the blocker sits exactly where the cube needs to go");
        assertEquals(List.of("corpunk:cube"), packed.incomplete());
        assertEquals(1, container.placed().size(), "pack must not move what the player placed");

        VolumeAutoPack.Result tidied = VolumeAutoPack.tidy(container);

        assertTrue(tidied.complete(), "incomplete: " + tidied.incomplete());
        assertEquals(2, container.placed().size());
        assertTrue(container.loose().isEmpty(), "no limb may be left behind in the pile");
        assertEquals(72, container.grid().occupiedCells(), "64 + 8, with no cell shared");
    }

    /**
     * A 2x2x2 bag downsamples to a single proxy cell, so the screening can never succeed once anything is
     * in the grid. The limb still has to land - that is what the real-scan fallback is for.
     */
    @Test
    void aLimbTheProxyCannotPlanStillLandsThroughTheRealScan() {
        VolumeContainer container = bag(2, 2, 2);
        LimbInstance first = limb("corpunk:cap", "a");
        LimbInstance second = limb("corpunk:cap", "b");
        assertTrue(container.place(first, Voxel.ZERO, Orientation.IDENTITY));
        assertTrue(container.addLoose(second));

        VolumeAutoPack.Result tidied = VolumeAutoPack.tidy(container);

        assertTrue(tidied.complete(), "the proxy grid has one cell and both limbs still have to fit");
        assertEquals(2, container.grid().occupiedCells());
        assertTrue(container.loose().isEmpty());
    }

    /** Screening is not decoration: two limbs must not end up sharing a coarse cell when one was free. */
    @Test
    void screeningKeepsLimbsOutOfEachOthersProxyCells() {
        VolumeContainer container = bag(4, 6, 4);
        assertTrue(container.addLoose(limb("corpunk:cap", "a")));
        assertTrue(container.addLoose(limb("corpunk:cap", "b")));

        assertTrue(VolumeAutoPack.tidy(container).complete());

        List<Placement> placed = new ArrayList<>(container.grid().placements().values());
        assertEquals(2, placed.size());
        Set<Voxel> coarse = new HashSet<>();
        for (Placement placement : placed) {
            assertTrue(coarse.add(proxyOf(placement.origin())),
                    "both limbs landed in proxy cell " + proxyOf(placement.origin())
                            + "; the first-fit scan would have put them side by side");
        }
    }

    /** Nothing is dropped: every limb is either placed or named in {@code incomplete}. */
    @Test
    void everyLimbIsEitherPlacedOrNamedAsIncomplete() {
        VolumeContainer container = bag(4, 6, 4);
        List<LimbInstance> all = new ArrayList<>();
        for (String salt : List.of("a", "b", "c", "d", "e", "f", "g", "h")) {
            LimbInstance limb = limb("corpunk:block", salt);
            all.add(limb);
            assertTrue(container.addLoose(limb));
        }

        VolumeAutoPack.Result tidied = VolumeAutoPack.tidy(container);

        assertEquals(8, tidied.placed().size() + tidied.incomplete().size());
        int cells = 0;
        for (String key : tidied.placed()) {
            cells += container.shapeOf(container.limbs().get(key)).cellCount();
        }
        assertEquals(cells, container.grid().occupiedCells(), "a placed limb must own exactly its own cells");
        assertEquals(all.size() - tidied.placed().size(), container.loose().size(),
                "whatever did not fit is still in the pile");
    }

    /** A repack may use the storage half; that is the whole reason it asks for STORABLE. */
    @Test
    void tidyMayUseTheStorageHalfAPlayerMayNotEditByHand() {
        VolumeContainer container = bag(4, 6, 4);
        TraitMaps.specimenBag().applyTo(container.grid());
        for (String salt : List.of("a", "b", "c", "d", "e", "f", "g", "h")) {
            assertTrue(container.addLoose(limb("corpunk:block", salt)));
        }

        assertTrue(VolumeAutoPack.tidy(container).complete());

        boolean usedStorageHalf = container.grid().placements().values().stream()
                .anyMatch(p -> p.origin().y() < 3);
        assertTrue(usedStorageHalf, "a tidy that stayed in the editable half would waste half the bag");
        assertEquals(CellTrait.STORABLE, container.grid().traitsAt(0, 0, 0));
    }

    /** "My limbs moved by themselves after a restart" is indistinguishable from a corrupted save. */
    @Test
    void tidyingTwiceLeavesTheSameLayout() {
        VolumeContainer container = bag(4, 6, 4);
        for (String salt : List.of("a", "b", "c", "d", "e")) {
            assertTrue(container.addLoose(limb("corpunk:block", salt)));
        }

        VolumeAutoPack.tidy(container);
        List<String> first = layout(container);
        VolumeAutoPack.tidy(container);

        assertEquals(first, layout(container));
    }

    /** A read-only container is never rewritten, so a refused document survives a tidy intact. */
    @Test
    void aRefusedDocumentIsLeftAlone() {
        CompoundTag root = new CompoundTag();
        root.putString(VolumeNbt.KEY, "someone wrote this by hand");
        VolumeContainer rejected = StackVolumeStore.readRoot(root, SHAPES::get, 4, 6, 4, 16);
        assertTrue(rejected.isReadOnly());

        VolumeAutoPack.Result tidied = VolumeAutoPack.tidy(rejected);

        assertTrue(tidied.nothingHappened());
        assertTrue(tidied.complete(), "an empty read-only container has nothing to complain about");
        assertEquals("someone wrote this by hand", root.getString(VolumeNbt.KEY));
    }

    @Test
    void tidyingNothingIsNotAnError() {
        assertTrue(VolumeAutoPack.tidy(null).nothingHappened());
        assertTrue(VolumeAutoPack.tidy(bag(4, 6, 4)).nothingHappened());
    }

    private static List<String> layout(VolumeContainer container) {
        List<String> out = new ArrayList<>();
        container.grid().placements().values().stream()
                .sorted((a, b) -> a.key().compareTo(b.key()))
                .forEach(p -> out.add(p.key() + "@" + p.origin() + "/" + p.orientation().index()));
        return out;
    }
}

package dev.utf28.corpunk.core.volume;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackerTest {

    private static LimbShape box(String id, int w, int h, int d) {
        List<Voxel> cells = new ArrayList<>();
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) {
                for (int z = 0; z < d; z++) cells.add(new Voxel(x, y, z));
            }
        }
        return LimbShape.of(id, Set.copyOf(cells), Voxel.ZERO, List.of());
    }

    /** An L-shaped arm: a 1x5 shaft with a 2-cell wrist, the shape a naive rectangular packer wastes on. */
    private static LimbShape arm(String id) {
        List<Voxel> cells = new ArrayList<>();
        for (int y = 0; y < 5; y++) cells.add(new Voxel(0, y, 0));
        cells.add(new Voxel(1, 0, 0));
        cells.add(new Voxel(1, 1, 0));
        return LimbShape.of(id, Set.copyOf(cells), Voxel.ZERO, List.of());
    }

    @Test
    void armsAreSevenCellsInATwoByFiveFootprint() {
        LimbShape a = arm("corpunk:probe");
        assertEquals(7, a.cellCount());
        assertEquals(2, a.width());
        assertEquals(5, a.height());
        assertEquals(1, a.depth());
        assertTrue(a.isContiguous());
    }

    @Test
    void packsTenIrregularArmsIntoASpecimenBag() {
        VolumeGrid grid = new VolumeGrid(8, 8, 4);
        List<LimbShape> shapes = new ArrayList<>();
        for (int i = 0; i < 10; i++) shapes.add(arm("corpunk:arm_" + i));
        Packer packer = new Packer(Packer.Budget.DEFAULT);
        Packer.PackResult result = packer.pack(grid, shapes);

        assertTrue(result.complete(), () -> "unplaced: " + result.incomplete());
        assertEquals(10, result.placedKeys().size());
        assertEquals(70, grid.occupiedCells());
        assertFalse(result.exhaustedBudget());
    }

    /**
     * The plan's A2 acceptance bar: 10 irregular arms into 6x6x6 inside 8ms. Warm-up first, because the
     * same work costs 40ms cold and 1ms once the JIT has compiled the scan - a wall-clock budget cannot
     * tell those apart, so a cold first pack must not be what CI measures. The budget itself stays time
     * based in production, which is why {@code /corpunk selftest} re-runs this through the real budget.
     */
    @Test
    void tenArmsIntoASixCubePackUnderEightMilliseconds() {
        List<LimbShape> shapes = new ArrayList<>();
        for (int i = 0; i < 10; i++) shapes.add(arm("corpunk:perf_" + i));
        Packer packer = new Packer(new Packer.Budget(4_000_000, 60_000_000_000L));
        for (int i = 0; i < 30; i++) packer.pack(new VolumeGrid(6, 6, 6), shapes);

        long[] samples = new long[7];
        for (int i = 0; i < samples.length; i++) {
            VolumeGrid grid = new VolumeGrid(6, 6, 6);
            long started = System.nanoTime();
            Packer.PackResult result = packer.pack(grid, shapes);
            samples[i] = (System.nanoTime() - started) / 1_000L;
            assertEquals(70, grid.occupiedCells(), "warm-up must not change the answer");
            assertTrue(result.complete());
        }
        Arrays.sort(samples);
        long micros = samples[samples.length / 2];
        assertTrue(micros < 8_000, "median pack took " + micros + "us, the bar is 8000us");
    }

    @Test
    void isDeterministicForTheSameInput() {
        List<LimbShape> shapes = List.of(box("corpunk:a", 2, 3, 2), arm("corpunk:b"),
                box("corpunk:c", 1, 4, 1), arm("corpunk:d"));
        VolumeGrid first = new VolumeGrid(4, 6, 4);
        VolumeGrid second = new VolumeGrid(4, 6, 4);
        new Packer(Packer.Budget.DEFAULT).pack(first, shapes);
        new Packer(Packer.Budget.DEFAULT).pack(second, shapes);

        assertEquals(first.occupiedCells(), second.occupiedCells());
        assertEquals(first.placementKeys(), second.placementKeys());
        for (String key : first.placementKeys()) {
            assertEquals(first.get(key).origin(), second.get(key).origin());
            assertEquals(first.get(key).orientation().index(), second.get(key).orientation().index());
        }
    }

    @Test
    void reportsWhatDidNotFit() {
        VolumeGrid grid = new VolumeGrid(2, 2, 2);
        Packer.PackResult result = new Packer(Packer.Budget.DEFAULT)
                .pack(grid, List.of(box("corpunk:full", 2, 2, 2), box("corpunk:spare", 1, 1, 1)));
        assertEquals(List.of("corpunk:full#0"), result.placedKeys());
        assertEquals(List.of("corpunk:spare"), result.incomplete());
        assertFalse(result.complete());
        assertEquals(8, grid.occupiedCells());
    }

    @Test
    void nodeBudgetStopsWithoutHanging() {
        VolumeGrid grid = new VolumeGrid(12, 12, 12);
        List<LimbShape> shapes = new ArrayList<>();
        for (int i = 0; i < 40; i++) shapes.add(arm("corpunk:many_" + i));
        Packer.PackResult result = new Packer(new Packer.Budget(1, Long.MAX_VALUE / 2)).pack(grid, shapes);

        assertTrue(result.exhaustedBudget());
        assertTrue(result.nodes() >= 1);
        assertEquals(39, result.incomplete().size(), "everything after the first shape is abandoned");
    }

    @Test
    void orientationFilterCanForceIdentityOnly() {
        VolumeGrid grid = new VolumeGrid(2, 6, 2);
        Packer.PackResult result = new Packer(Packer.Budget.DEFAULT).pack(grid,
                List.of(arm("corpunk:upright")), o -> o.isIdentity());
        assertTrue(result.complete());
        assertEquals(0, grid.get(result.placedKeys().get(0)).orientation().index());
        assertEquals(7, grid.occupiedCells());
    }

    @Test
    void keysNeverCollideBetweenIdenticalShapes() {
        // 5 in one edge: the arm is 5 cells long, and 4x4x4 genuinely cannot hold it in any rotation.
        VolumeGrid grid = new VolumeGrid(5, 5, 2);
        LimbShape same = arm("corpunk:same");
        Packer.PackResult result = new Packer(Packer.Budget.DEFAULT).pack(grid, List.of(same, same, same));
        assertEquals(3, new java.util.HashSet<>(result.placedKeys()).size());
        assertEquals(List.of("corpunk:same#0", "corpunk:same#1", "corpunk:same#2"), result.placedKeys());
    }
}

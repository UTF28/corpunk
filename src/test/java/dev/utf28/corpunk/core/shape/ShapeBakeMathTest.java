package dev.utf28.corpunk.core.shape;

import dev.utf28.corpunk.core.volume.Voxel;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The baker's geometry kernel. Its output becomes a committed {@code limb_shape} JSON, so the same
 * box must rasterise to the same cell set on every machine and in every input order.
 */
class ShapeBakeMathTest {

    private static final int VPB = 8;

    @Test
    void oneFullBlockIsEightCubedVoxels() {
        Set<Voxel> cells = ShapeBakeMath.voxelizeBox(new double[]{0, 0, 0}, new double[]{1, 1, 1}, VPB);
        assertEquals(512, cells.size());
        for (Voxel v : cells) {
            assertTrue(v.x() >= 0 && v.x() < 8, "x out of range: " + v);
            assertTrue(v.y() >= 0 && v.y() < 8, "y out of range: " + v);
            assertTrue(v.z() >= 0 && v.z() < 8, "z out of range: " + v);
        }
    }

    @Test
    void centreRuleKeepsThinLimbsFromInflating() {
        // A 0.1-block sliver is narrower than one voxel pitch (0.125) and must stay a single cell.
        Set<Voxel> thin = ShapeBakeMath.voxelizeBox(
                new double[]{0, 0, 0}, new double[]{0.1, 0.1, 0.1}, VPB);
        assertEquals(Set.of(new Voxel(0, 0, 0)), thin,
                "corner-based rasterisation would report 8 cells here and every limb would be too fat");
    }

    @Test
    void halfBlockIsFourCubedHalf() {
        assertEquals(64, ShapeBakeMath.voxelizeBox(
                new double[]{0, 0, 0}, new double[]{0.5, 0.5, 0.5}, VPB).size());
    }

    @Test
    void negativeCoordinatesRasteriseSymmetrically() {
        Set<Voxel> positive = ShapeBakeMath.voxelizeBox(new double[]{0, 0, 0}, new double[]{1, 1, 1}, VPB);
        Set<Voxel> shifted = ShapeBakeMath.voxelizeBox(new double[]{-1, -1, -1}, new double[]{0, 0, 0}, VPB);
        assertEquals(positive.size(), shifted.size());

        Set<Voxel> normalised = ShapeBakeMath.normalize(shifted);
        assertEquals(positive, normalised, "normalize must make both boxes the same polycube");
    }

    @Test
    void unionMergesOverlappingCubes() {
        List<double[][]> boxes = List.of(
                new double[][]{{0, 0, 0}, {1, 1, 1}},
                new double[][]{{0.5, 0, 0}, {1.5, 1, 1}});
        Set<Voxel> union = ShapeBakeMath.union(boxes, VPB);

        assertEquals(512 + 256, union.size(),
                "the second box adds only its protruding half; overlap must not double-count");
        assertTrue(union.contains(new Voxel(11, 0, 0)), "the protruding half must be part of the union");
    }

    @Test
    void largestComponentDropsDisconnectedNoise() {
        List<Voxel> cells = new ArrayList<>(ShapeBakeMath.voxelizeBox(
                new double[]{0, 0, 0}, new double[]{0.5, 0.5, 0.5}, VPB));
        Voxel stray = new Voxel(40, 40, 40);
        cells.add(stray);

        Set<Voxel> biggest = ShapeBakeMath.largestComponent(cells);
        assertEquals(64, biggest.size());
        assertTrue(!biggest.contains(stray));
    }

    @Test
    void componentChoiceIgnoresInputOrder() {
        List<Voxel> cells = new ArrayList<>(ShapeBakeMath.voxelizeBox(
                new double[]{0, 0, 0}, new double[]{0.25, 0.25, 0.25}, VPB));
        cells.addAll(ShapeBakeMath.voxelizeBox(new double[]{4, 0, 0}, new double[]{4.25, 0.25, 0.25}, VPB));
        List<Voxel> shuffled = new ArrayList<>(cells);
        Collections.reverse(shuffled);

        Set<Voxel> a = ShapeBakeMath.largestComponent(cells);
        Set<Voxel> b = ShapeBakeMath.largestComponent(shuffled);
        assertEquals(a, b, "a seeded HashSet would answer differently per iteration order and desync bakes");
        assertEquals(8, a.size(), "both blobs are 8 cells; the lower-ordered one must win consistently");
    }

    @Test
    void explicitSeedOverridesLargestSearch() {
        Set<Voxel> blob = ShapeBakeMath.voxelizeBox(new double[]{0, 0, 0}, new double[]{0.25, 0.25, 0.25}, VPB);
        List<Voxel> cells = new ArrayList<>(blob);
        cells.add(new Voxel(9, 9, 9));

        Set<Voxel> seeded = ShapeBakeMath.largestComponent(cells, new Voxel(9, 9, 9));
        assertEquals(Set.of(new Voxel(9, 9, 9)), seeded,
                "an explicit seed means the caller wants that fragment, not the biggest");
    }

    @Test
    void neighboursAreExactlySixFaceAdjacencies() {
        List<Voxel> n = ShapeBakeMath.neighbours6(new Voxel(2, 3, 4));
        assertEquals(6, n.size());
        assertTrue(n.contains(new Voxel(3, 3, 4)));
        assertTrue(n.contains(new Voxel(2, 3, 3)));
        assertTrue(n.stream().noneMatch(v -> v.manhattan(new Voxel(2, 3, 4)) != 1),
                "diagonals must not count: contiguity here is face-sharing only");
    }

    @Test
    void erodeRemovesSpikesAndCorners() {
        // 3x3 plate: corners touch 2 neighbours, edges 3, centre 4.
        Set<Voxel> plate = ShapeBakeMath.voxelizeBox(
                new double[]{0, 0, 0}, new double[]{0.375, 0.375, 0.125}, VPB);
        assertEquals(9, plate.size());

        Set<Voxel> slimmed = ShapeBakeMath.erode(plate, 3);
        assertEquals(5, slimmed.size(), "minNeighbours=3 shaves the four corners off");
        assertTrue(slimmed.contains(new Voxel(1, 1, 0)));

        assertTrue(ShapeBakeMath.erode(List.of(new Voxel(0, 0, 0)), 1).isEmpty(),
                "an isolated voxel is noise by definition");
    }

    @Test
    void emptyAndDegenerateInputsAreNotFatal() {
        assertTrue(ShapeBakeMath.voxelizeBox(new double[]{0, 0, 0}, new double[]{0, 0, 0}, VPB).isEmpty());
        assertTrue(ShapeBakeMath.normalize(List.of()).isEmpty());
        assertTrue(ShapeBakeMath.largestComponent(List.of()).isEmpty());
        assertTrue(ShapeBakeMath.union(List.of(), VPB).isEmpty());
    }

    @Test
    void voxelCountsConvertBackToBlockSizes() {
        assertEquals(0.125, ShapeBakeMath.blocks(1, VPB), 1.0e-12);
        assertEquals(1.0, ShapeBakeMath.blocks(8, VPB), 1.0e-12);
        assertEquals(0.375, ShapeBakeMath.blocks(3, VPB), 1.0e-12,
                "one voxel is 2 pixels, so a 3-voxel limb is 6 pixels wide");
    }

    @Test
    void finerPitchRefinesMonotonically() {
        double[][] box = {{0, 0, 0}, {0.31, 0.9, 0.31}};
        int coarse = ShapeBakeMath.voxelizeBox(box[0], box[1], 4).size();
        int standard = ShapeBakeMath.voxelizeBox(box[0], box[1], VPB).size();
        int fine = ShapeBakeMath.voxelizeBox(box[0], box[1], 16).size();
        assertTrue(coarse < standard && standard < fine,
                "more voxels per block must capture more detail, not less: " + coarse + "/" + standard + "/" + fine);
    }
}

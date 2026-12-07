package dev.utf28.corpunk.shape;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * One bone as observed. The ordering rule matters because bone contents arrive in whatever order
 * {@code ModelPart.visit} walked them, and a digest built on that order would move every frame.
 */
class BoneSampleTest {

    @Test
    void cubesAreSortedByIndexThenGeometry() {
        BoneSample b = BoneSample.of("arm", List.of(
                new BoneBox("arm", 2, 0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F),
                new BoneBox("arm", 0, 5.0F, 0.0F, 0.0F, 6.0F, 1.0F, 1.0F),
                new BoneBox("arm", 1, 0.0F, 2.0F, 0.0F, 1.0F, 3.0F, 1.0F)), true, false);
        assertEquals(List.of(0, 1, 2), b.boxes().stream().map(BoneBox::cubeIndex).toList());
    }

    @Test
    void boundsUnionIgnoresZeroExtentCubes() {
        BoneSample b = BoneSample.of("hat", List.of(
                new BoneBox("hat", 0, 0.0F, 0.0F, 0.0F, 1.0F, 0.0F, 1.0F),
                new BoneBox("hat", 1, 0.5F, 0.5F, 0.0F, 1.5F, 1.5F, 1.0F)), true, false);
        assertEquals(1, b.solidBoxes().size());
        BoneBox bounds = b.bounds();
        assertEquals(0.5F, bounds.minX(), "a flat cube must not stretch the bone it is glued to");
        assertEquals(1.5F, bounds.maxX());
        assertEquals(0.5F, bounds.minY());
    }

    @Test
    void boneWithOnlyFlatCubesHasNoBounds() {
        BoneSample b = BoneSample.of("mask", List.of(
                new BoneBox("mask", 0, 0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 0.0F)), true, false);
        assertTrue(b.solidBoxes().isEmpty());
        assertNull(b.bounds());
        assertEquals(1, b.cubeCount(), "the cube is still authored geometry, it just carries no volume");
    }

    @Test
    void hiddenIsEitherFlagNotBoth() {
        BoneSample shown = BoneSample.of("a", List.of(
                new BoneBox("a", 0, 0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F)), true, false);
        BoneSample invisible = new BoneSample("a", shown.boxes(), false, true);
        BoneSample skipped = new BoneSample("a", shown.boxes(), true, true);
        assertTrue(!shown.hidden());
        assertTrue(invisible.hidden());
        assertTrue(skipped.hidden(), "skipDraw means the renderer walks the bone but emits nothing");
        assertEquals(shown.volume(), invisible.volume(),
                "hiding is a draw decision, so it may not change the measured volume");
    }

    @Test
    void volumeAddsOverlappingCubesTheWayTheRendererDrawsThem() {
        BoneSample b = BoneSample.of("arm", List.of(
                new BoneBox("arm", 0, 0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F),
                new BoneBox("arm", 1, 0.5F, 0.0F, 0.0F, 1.5F, 1.0F, 1.0F)), true, false);
        assertEquals(2.0F, b.volume(),
                "a union would under-report what a textured limb covers; pairing uses voxels, not this");
    }

    @Test
    void mirrorKeepsPathAndFlagsAndFlipsOnlyX() {
        BoneSample b = BoneSample.of("armL", List.of(
                new BoneBox("armL", 0, 0.25F, 0.0F, -0.5F, 0.75F, 1.0F, -0.25F)), true, false);
        BoneSample m = b.mirroredX();
        assertEquals("armL", m.path());
        assertEquals(b.visible(), m.visible());
        BoneBox x = m.boxes().get(0);
        assertEquals(-0.75F, x.minX());
        assertEquals(-0.25F, x.maxX());
        assertEquals(-0.5F, x.minZ(), "the sagittal flip must not touch Z, or eyes pair with ears");
        assertEquals(b.volume(), m.volume());
    }

    @Test
    void toStringReportsCountAndExtents() {
        BoneSample b = BoneSample.of("arm", List.of(
                new BoneBox("arm", 0, 0.0F, 0.0F, 0.0F, 0.5F, 1.0F, 0.25F)), true, false);
        assertEquals("arm (1 cubes, 0.500 x 1.000 x 0.250 blocks)", b.toString());
        BoneSample hidden = new BoneSample("arm", b.boxes(), false, false);
        assertTrue(hidden.toString().contains("hidden"), hidden.toString());
    }
}

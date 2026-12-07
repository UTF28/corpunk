package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.volume.Voxel;
import dev.utf28.corpunk.shape.Observation.Backend;
import dev.utf28.corpunk.shape.Observation.PoseSource;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bake is the only place this layer invents a fact: it picks an anchor and throws geometry away.
 * Both have to be explainable from the numbers, because a limb that is anchored one cell wrong is
 * unusable in a grid and a limb missing a floating cube looks fine until it is placed.
 */
class ShapeBakerTest {

    private static final int VPB = 4;

    private static BoneBox box(String path, float x0, float y0, float z0, float x1, float y1, float z1) {
        return new BoneBox(path, 0, x0, y0, z0, x1, y1, z1);
    }

    private static Observation of(BoneSample... bones) {
        return new Observation("test:fake", "dev.example.FakeModel", Backend.HIERARCHICAL,
                PoseSource.INITIAL_POSE, List.of(bones));
    }

    @Test
    void bakedShapeCarriesThePitchItWasRasterisedAt() {
        List<BoneBox> oneBlock = List.of(box("b", 0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F));
        ShapeBaker.Baked coarse = ShapeBaker.bakeFromBoxes("coarse", oneBlock, 4);
        ShapeBaker.Baked fine = ShapeBaker.bakeFromBoxes("fine", oneBlock, 16);
        assertEquals(4, coarse.shape().voxelsPerBlock(),
                "a shape that reports the wrong pitch places at the wrong size in the world");
        assertEquals(16, fine.shape().voxelsPerBlock());
        assertEquals(64, coarse.shape().cellCount());
        assertEquals(4096, fine.shape().cellCount());
    }

    @Test
    void anchorLandsWhereTheBoneMeetsItsNeighbour() {
        BoneSample arm = BoneSample.of("arm", List.of(
                box("arm", 0.5F, 0.25F, 0.25F, 1.0F, 0.75F, 0.75F)), true, false);
        BoneSample torso = BoneSample.of("torso", List.of(
                box("torso", 0.25F, 0.25F, 0.25F, 0.625F, 0.625F, 0.625F)), true, false);
        ShapeBaker.Baked baked = ShapeBaker.bakeFromBone("arm", of(torso, arm), "arm", VPB);
        assertEquals("contact", baked.anchorSource());
        // The shared region is x 0.5..0.625, y/z 0.25..0.625; normalised against the arm's own
        // lowest cell (2,1,1) that puts the joint at the arm's inner-lower corner.
        assertEquals(new Voxel(0, 0, 0), baked.shape().anchor());
    }

    @Test
    void boneThatTouchesNothingAnchorsAtItsCentroidAndSaysSo() {
        // Declaring the fallback is the point: a placeholder anchor and a correct one must be
        // distinguishable without re-deriving the geometry.
        BoneSample floating = BoneSample.of("charm", List.of(
                box("charm", 0.25F, 0.25F, 0.25F, 1.0F, 1.0F, 1.0F)), true, false);
        ShapeBaker.Baked baked = ShapeBaker.bakeFromBone("charm", of(floating), "charm", VPB);
        assertEquals("centroid", baked.anchorSource());
        assertEquals(new Voxel(1, 1, 1), baked.shape().anchor());
        assertEquals(27, baked.shape().cellCount());
    }

    @Test
    void anchorAlwaysEndsUpInsideTheMeat() {
        BoneSample arm = BoneSample.of("arm", List.of(
                box("arm", 0.5F, 0.25F, 0.25F, 1.0F, 0.75F, 0.75F)), true, false);
        BoneSample torso = BoneSample.of("torso", List.of(
                box("torso", 0.25F, 0.25F, 0.25F, 0.625F, 0.625F, 0.625F)), true, false);
        for (ShapeBaker.Baked b : List.of(
                ShapeBaker.bakeFromBone("arm", of(torso, arm), "arm", VPB),
                ShapeBaker.bakeFromBone("arm", of(arm), "arm", VPB))) {
            assertTrue(b.shape().cells().contains(b.shape().anchor()),
                    "an anchor outside the cells cannot socket into anything: " + b.describe(VPB));
        }
    }

    @Test
    void detachedCubesAreDroppedAndCounted() {
        List<BoneBox> twoIslands = List.of(
                box("b", 0.0F, 0.0F, 0.0F, 0.25F, 0.25F, 0.25F),
                box("b", 2.0F, 2.0F, 2.0F, 2.25F, 2.25F, 2.25F));
        ShapeBaker.Baked baked = ShapeBaker.bakeFromBoxes("b", twoIslands, VPB);
        assertEquals(2, baked.cellsBeforeFilter());
        assertEquals(1, baked.cellsAfterFilter());
        assertEquals(1, baked.cellsDropped());
        assertEquals(1, baked.shape().width());
        assertEquals(1, baked.shape().cellCount());
    }

    @Test
    void bakingTheSameGeometryTwiceGivesTheSameDigest() {
        List<BoneBox> a = List.of(box("b", 0.0F, 0.0F, 0.0F, 0.75F, 1.25F, 0.5F));
        List<BoneBox> b = List.of(box("b", 0.0F, 0.0F, 0.0F, 0.75F, 1.25F, 0.5F));
        assertEquals(ShapeBaker.bakeFromBoxes("first", a, VPB).shape().digest(),
                ShapeBaker.bakeFromBoxes("second", b, VPB).shape().digest(),
                "digest ignores id, so two installs of the same model must agree");
    }

    @Test
    void neighboursGuideTheAnchorButNeverAddVolume() {
        BoneBox armBox = box("arm", 0.5F, 0.25F, 0.25F, 1.0F, 0.75F, 0.75F);
        BoneSample arm = BoneSample.of("arm", List.of(armBox), true, false);
        BoneSample torso = BoneSample.of("torso", List.of(
                box("torso", -1.0F, -1.0F, -1.0F, 0.6F, 2.0F, 1.0F)), true, false);
        ShapeBaker.Baked withNeighbours = ShapeBaker.bakeFromBone("arm", of(torso, arm), "arm", VPB);
        ShapeBaker.Baked alone = ShapeBaker.bakeFromBoxes("arm", List.of(armBox), VPB);
        assertEquals(alone.shape().cellCount(), withNeighbours.shape().cellCount(),
                "baking a limb must not swallow the torso");
        assertEquals(alone.shape().width(), withNeighbours.shape().width());
        assertEquals(alone.shape().depth(), withNeighbours.shape().depth());
    }

    @Test
    void unknownBoneIsAnErrorNotAnEmptyShape() {
        Observation o = of(BoneSample.of("arm", List.of(
                box("arm", 0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F)), true, false));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> ShapeBaker.bakeFromBone("arm", o, "no_such_bone", VPB));
        assertTrue(e.getMessage().contains("no_such_bone"), e.getMessage());
    }

    @Test
    void geometryThinnerThanOneVoxelIsRefusedWithThePitchThatFailed() {
        List<BoneBox> sliver = List.of(box("b", 0.0F, 0.0F, 0.0F, 0.03F, 0.03F, 0.03F));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> ShapeBaker.bakeFromBoxes("b", sliver, 1));
        assertTrue(e.getMessage().contains("vpb=1"),
                "the fix is to raise the pitch, so the message must name it: " + e.getMessage());
    }

    @Test
    void emptyBoxListIsRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> ShapeBaker.bakeFromBoxes("b", List.of(), VPB));
        BoneSample flatOnly = BoneSample.of("hat", List.of(
                box("hat", 0.0F, 0.0F, 0.0F, 1.0F, 0.0F, 1.0F)), true, false);
        assertThrows(IllegalArgumentException.class,
                () -> ShapeBaker.bakeFromBone("hat", of(flatOnly), "hat", VPB));
    }

    @Test
    void collisionFallbackIsSquareAndAdmitsItHasNoJoint() {
        ShapeBaker.Baked baked = ShapeBaker.bakeFromCollision("cow", new AABB(0, 0, 0, 0.75, 0.75, 0.75), VPB);
        assertEquals("centroid", baked.anchorSource());
        assertEquals(27, baked.shape().cellCount());
        assertEquals(3, baked.shape().width());
        assertEquals(3, baked.shape().height());
        assertEquals(0, baked.cellsDropped());
        assertTrue(baked.describe(VPB).contains("anchor_source=centroid"), baked.describe(VPB));
    }

    @Test
    void collisionWithoutVolumeIsRefused() {
        // A 1-tick-tall hitbox would otherwise bake into a shape with a single plane of cells and no
        // way to socket anything into it.
        assertThrows(IllegalArgumentException.class,
                () -> ShapeBaker.bakeFromCollision("flat", new AABB(0, 0, 0, 1.0, 0.0, 1.0), VPB));
    }

    @Test
    void reportLineCarriesTheNumbersACompareNeeds() {
        ShapeBaker.Baked baked = ShapeBaker.bakeFromBoxes("arm_l",
                List.of(box("arm_l", 0.0F, 0.0F, 0.0F, 0.75F, 2.0F, 0.5F)), VPB);
        String line = baked.describe(VPB);
        assertNotNull(line);
        for (String key : List.of("id=arm_l", "cells=", "size=", "anchor=", "anchor_source=centroid",
                "dropped=", "digest=")) {
            assertTrue(line.contains(key), "missing " + key + " in: " + line);
        }
        assertTrue(line.matches(".*digest=[0-9a-f]{16}"), line);
    }
}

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
class BoneBakerTest {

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
        BoneBaker.Baked coarse = BoneBaker.bakeFromBoxes("coarse", oneBlock, 4);
        BoneBaker.Baked fine = BoneBaker.bakeFromBoxes("fine", oneBlock, 16);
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
        BoneBaker.Baked baked = BoneBaker.bakeFromBone("arm", of(torso, arm), "arm", VPB);
        assertEquals("contact", baked.anchorSource());
        // The shared region is x 0.5..0.625, model-y 0.25..0.625, z 0.25..0.625. Reflected into the
        // world's Y-up and normalised against the arm's own lowest cell, that puts the joint at the
        // arm's inner-upper corner - the top of the shape is where the body is.
        assertEquals(new Voxel(0, 1, 0), baked.shape().anchor());
    }

    /**
     * The convention the whole layer rests on: a model writes a shoulder above a wrist with smaller
     * numbers, a shape must read it back the other way. An arm whose joint ends up at cell 0 is
     * unusable in a grid - it hangs its hand into the socket - and nothing else in the pipeline
     * notices, because the shape is still contiguous and the digest is still stable.
     */
    @Test
    void theShoulderStaysAtTheTopEvenThoughTheModelWritesItDownwards() {
        // One block of arm, authored from model y 0 (shoulder, against the torso) down to y 1 (wrist).
        BoneSample arm = BoneSample.of("arm", List.of(
                box("arm", 0.5F, 0.0F, 0.25F, 0.75F, 1.0F, 0.5F)), true, false);
        BoneSample torso = BoneSample.of("torso", List.of(
                box("torso", 0.25F, -0.125F, 0.25F, 0.625F, 0.125F, 0.5F)), true, false);
        BoneBaker.Baked baked = BoneBaker.bakeFromBone("arm", of(torso, arm), "arm", VPB);
        assertEquals("contact", baked.anchorSource());
        assertEquals(4, baked.shape().height(), "an arm is a block tall whatever frame it is counted in");
        assertEquals(baked.shape().height() - 1, baked.shape().anchor().y(),
                "the joint must be the highest cell, not the lowest: " + baked.describe(VPB));
        assertTrue(baked.shape().cells().stream().noneMatch(v -> v.y() > baked.shape().anchor().y()),
                "nothing may sit above a shoulder");
    }

    /**
     * A hand-written box list is model space too: {@code /corpunk bake} and an anatomy overlay reach
     * this same method, so the entry that takes bare boxes cannot be the one that keeps the model's
     * handedness.
     */
    @Test
    void bareBoxesAreReflectedLikeObservedOnes() {
        BoneBaker.Baked fromBoxes = BoneBaker.bakeFromBoxes("arm", List.of(
                box("arm", 0.5F, 0.0F, 0.25F, 0.75F, 1.0F, 0.5F)), VPB);
        BoneBaker.Baked fromBone = BoneBaker.bakeFromBone("arm",
                of(BoneSample.of("arm", List.of(
                        box("arm", 0.5F, 0.0F, 0.25F, 0.75F, 1.0F, 0.5F)), true, false)), "arm", VPB);
        assertEquals(fromBone.shape().anchor(), fromBoxes.shape().anchor());
        assertEquals(fromBone.shape().digest(), fromBoxes.shape().digest(),
                "the same geometry reaching the same bake through two doors must give one shape");
    }

    @Test
    void boneThatTouchesNothingAnchorsAtItsCentroidAndSaysSo() {
        // Declaring the fallback is the point: a placeholder anchor and a correct one must be
        // distinguishable without re-deriving the geometry.
        BoneSample floating = BoneSample.of("charm", List.of(
                box("charm", 0.25F, 0.25F, 0.25F, 1.0F, 1.0F, 1.0F)), true, false);
        BoneBaker.Baked baked = BoneBaker.bakeFromBone("charm", of(floating), "charm", VPB);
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
        for (BoneBaker.Baked b : List.of(
                BoneBaker.bakeFromBone("arm", of(torso, arm), "arm", VPB),
                BoneBaker.bakeFromBone("arm", of(arm), "arm", VPB))) {
            assertTrue(b.shape().cells().contains(b.shape().anchor()),
                    "an anchor outside the cells cannot socket into anything: " + b.describe(VPB));
        }
    }

    @Test
    void detachedCubesAreDroppedAndCounted() {
        List<BoneBox> twoIslands = List.of(
                box("b", 0.0F, 0.0F, 0.0F, 0.25F, 0.25F, 0.25F),
                box("b", 2.0F, 2.0F, 2.0F, 2.25F, 2.25F, 2.25F));
        BoneBaker.Baked baked = BoneBaker.bakeFromBoxes("b", twoIslands, VPB);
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
        assertEquals(BoneBaker.bakeFromBoxes("first", a, VPB).shape().digest(),
                BoneBaker.bakeFromBoxes("second", b, VPB).shape().digest(),
                "digest ignores id, so two installs of the same model must agree");
    }

    @Test
    void neighboursGuideTheAnchorButNeverAddVolume() {
        BoneBox armBox = box("arm", 0.5F, 0.25F, 0.25F, 1.0F, 0.75F, 0.75F);
        BoneSample arm = BoneSample.of("arm", List.of(armBox), true, false);
        BoneSample torso = BoneSample.of("torso", List.of(
                box("torso", -1.0F, -1.0F, -1.0F, 0.6F, 2.0F, 1.0F)), true, false);
        BoneBaker.Baked withNeighbours = BoneBaker.bakeFromBone("arm", of(torso, arm), "arm", VPB);
        BoneBaker.Baked alone = BoneBaker.bakeFromBoxes("arm", List.of(armBox), VPB);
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
                () -> BoneBaker.bakeFromBone("arm", o, "no_such_bone", VPB));
        assertTrue(e.getMessage().contains("no_such_bone"), e.getMessage());
    }

    @Test
    void geometryThinnerThanOneVoxelIsRefusedWithThePitchThatFailed() {
        List<BoneBox> sliver = List.of(box("b", 0.0F, 0.0F, 0.0F, 0.03F, 0.03F, 0.03F));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> BoneBaker.bakeFromBoxes("b", sliver, 1));
        assertTrue(e.getMessage().contains("vpb=1"),
                "the fix is to raise the pitch, so the message must name it: " + e.getMessage());
    }

    @Test
    void emptyBoxListIsRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> BoneBaker.bakeFromBoxes("b", List.of(), VPB));
        BoneSample flatOnly = BoneSample.of("hat", List.of(
                box("hat", 0.0F, 0.0F, 0.0F, 1.0F, 0.0F, 1.0F)), true, false);
        assertThrows(IllegalArgumentException.class,
                () -> BoneBaker.bakeFromBone("hat", of(flatOnly), "hat", VPB));
    }

    @Test
    void collisionFallbackIsSquareAndAdmitsItHasNoJoint() {
        BoneBaker.Baked baked = BoneBaker.bakeFromCollision("cow", new AABB(0, 0, 0, 0.75, 0.75, 0.75), VPB);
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
                () -> BoneBaker.bakeFromCollision("flat", new AABB(0, 0, 0, 1.0, 0.0, 1.0), VPB));
    }

    @Test
    void reportLineCarriesTheNumbersACompareNeeds() {
        BoneBaker.Baked baked = BoneBaker.bakeFromBoxes("arm_l",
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

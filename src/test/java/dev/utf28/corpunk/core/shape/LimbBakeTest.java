package dev.utf28.corpunk.core.shape;

import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Voxel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Boxes in, a committed shape out. These are the decisions the client baker is not allowed to make on
 * its own, because a shape that only looks right while a renderer is running cannot be reviewed.
 */
class LimbBakeTest {

    private static final int VPB = 8;
    private static final String ID = "corpunk:test/arm";

    /**
     * An unposed bake must reproduce the old axis-aligned rasterisation cell for cell. If it did not,
     * every shape committed before the model path existed would silently change size.
     */
    @Test
    void unposedBakeMatchesTheAxisAlignedKernel() {
        double[] min = {0.25, 1.0, 0.5};
        double[] max = {1.25, 1.5, 1.0};
        LimbShape baked = LimbBake.bake(ID, List.of(BakeBox.of(min, max)), null, VPB);
        assertEquals(ShapeBakeMath.normalize(ShapeBakeMath.voxelizeBox(min, max, VPB)), baked.cells(),
                "a bake with no pose must not invent or lose cells");
    }

    @Test
    void cuboidFillsItsOwnBox() {
        LimbShape box = LimbBake.bake(ID, List.of(BakeBox.of(new double[]{0, 0, 0},
                new double[]{1, 1, 1})), null, VPB);
        assertEquals(1.0, LimbBake.occupancy(box), 1e-9);
        assertEquals(8, box.width());
        assertEquals(8, box.height());
        assertEquals(8, box.depth());
    }

    /**
     * The acceptance case for a non-cuboid limb: a thick bar turned out of axis alignment keeps its
     * length, gains an uneven silhouette, and must stay one piece.
     */
    @Test
    void aTurnedBarIsNotACuboidAndStaysInOnePiece() {
        BakeBox straight = BakeBox.of(new double[]{0, 0, 0}, new double[]{0.375, 0.375, 1.0});
        LimbShape axis = LimbBake.bake(ID, List.of(straight), null, VPB);
        LimbShape turned = LimbBake.bake(ID,
                List.of(straight.withPose(RigidTransform.rotation(0, Math.PI / 6, 0))), null, VPB);

        assertTrue(axis.isContiguous(), "a straight bar is contiguous or the kernel is wrong");
        assertTrue(turned.isContiguous(), "a 30-degree bar must not fall into pieces");
        assertEquals(1.0, LimbBake.occupancy(axis), 1e-9);
        assertTrue(LimbBake.occupancy(turned) < 1.0,
                "a slanted limb that fills its own bounding box is an inflated limb, not a slanted one");
        assertNotEquals(axis.digest(), turned.digest(), "the pose has to reach the committed geometry");
    }

    /**
     * Two boxes that never touch are two objects. The bigger one is kept because it is the meat; a
     * floating cell would make the shape non-contiguous and the file unreadable.
     */
    @Test
    void strayCellsOutsideTheMainMassAreDropped() {
        LimbShape baked = LimbBake.bake(ID, List.of(
                BakeBox.of(new double[]{0, 0, 0}, new double[]{0.5, 0.5, 0.5}),
                BakeBox.of(new double[]{4, 4, 4}, new double[]{4.2, 4.2, 4.2})), null, VPB);
        assertEquals(ShapeBakeMath.voxelizeBox(new double[]{0, 0, 0}, new double[]{0.5, 0.5, 0.5}, VPB)
                .size(), baked.cellCount());
        assertTrue(baked.width() <= 4 && baked.depth() <= 4,
                "the stray box widened the limb: " + baked.width() + "x" + baked.height() + "x" + baked.depth());
    }

    /** Two boxes that share a face are one limb, which is how a model with an elbow bakes whole. */
    @Test
    void touchingBoxesMergeIntoOneShape() {
        LimbShape baked = LimbBake.bake(ID, List.of(
                BakeBox.of(new double[]{0, 0, 0}, new double[]{0.5, 0.5, 0.5}),
                BakeBox.of(new double[]{0.5, 0, 0}, new double[]{1.0, 0.5, 0.5})), null, VPB);
        assertEquals(8, baked.width(), "the merge should span both halves");
        assertTrue(baked.isContiguous());
    }

    /**
     * The anchor is where a mating limb attaches, so it follows the joint rather than the lowest cell.
     * A wrong anchor reads as "the arm is growing out of the wrist".
     */
    @Test
    void anchorFollowsTheJoint() {
        BakeBox arm = BakeBox.of(new double[]{0, 0, 0}, new double[]{0.5, 1.0, 0.5});
        LimbShape shoulder = LimbBake.bake(ID, List.of(arm), new double[]{0.4, 0.95, 0.4}, VPB);
        LimbShape none = LimbBake.bake(ID, List.of(arm), null, VPB);
        assertEquals(new Voxel(3, 7, 3), shoulder.anchor(), "nearest cell to the joint, in normalised space");
        assertEquals(new Voxel(0, 0, 0), none.anchor(), "with no joint the lowest cell is the only answer");
    }

    /** A pivot outside the meat still has to pick a real cell, never null. */
    @Test
    void pivotOutsideTheMeatClampsToACell() {
        LimbShape baked = LimbBake.bake(ID, List.of(BakeBox.of(new double[]{0, 0, 0},
                new double[]{0.25, 0.25, 0.25})), new double[]{20, 20, 20}, VPB);
        assertTrue(baked.cells().contains(baked.anchor()), "anchor must be one of the shape's own cells");
    }

    @Test
    void hitBoxAndSpecPathsAgree() {
        List<Double> centre = List.of(0.3, 0.6, 0.1);
        List<Double> radius = List.of(0.12, 0.4, 0.12);
        LimbShape direct = LimbBake.bakeFromHitBox(ID, centre, radius, VPB);
        LimbShape fromSpec = LimbBake.bakeFromLimbSpec(spec(centre, radius), ID);
        assertEquals(direct.digest(), fromSpec.digest(),
                "the collision rung would otherwise commit a different shape than the command reports");
        assertEquals(LimbBake.bake(ID, List.of(BakeBox.ofCentreRadius(new double[]{0.3, 0.6, 0.1},
                new double[]{0.12, 0.4, 0.12})), new double[]{0.3, 0.6, 0.1}, VPB).digest(),
                direct.digest());
        assertTrue(LimbBake.occupancy(direct) <= 1.0);
        assertEquals(VPB, direct.voxelsPerBlock());
    }

    /** Nothing to rasterise is a bug in the caller, not an empty file. */
    @Test
    void emptyInputIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> LimbBake.bake(ID, List.of(), null, VPB));
        assertThrows(IllegalArgumentException.class, () -> LimbBake.bake(ID, null, null, VPB));
    }

    /**
     * Two bakers on two machines must agree byte for byte, since the digest is stored in saved limb NBT.
     */
    @Test
    void bakeIsDeterministic() {
        List<BakeBox> boxes = List.of(
                BakeBox.of(new double[]{0, 0, 0}, new double[]{0.5, 0.5, 0.5})
                        .withPose(RigidTransform.rotation(0.2, 0.4, 0)),
                BakeBox.of(new double[]{0.5, 0.45, 0}, new double[]{1.0, 0.5, 0.5}));
        List<BakeBox> boxesReversed = List.of(boxes.get(1), boxes.get(0));
        assertEquals(LimbBake.bake(ID, boxes, new double[]{0.1, 0.5, 0.25}, VPB).digest(),
                LimbBake.bake(ID, boxes, new double[]{0.1, 0.5, 0.25}, VPB).digest());
        assertEquals(LimbBake.bake(ID, boxes, new double[]{0.1, 0.5, 0.25}, VPB).cells(),
                LimbBake.bake(ID, boxesReversed, new double[]{0.1, 0.5, 0.25}, VPB).cells(),
                "box order must not decide the shape");
        assertFalse(LimbBake.bake(ID, boxes, new double[]{0.1, 0.5, 0.25}, VPB).cells().isEmpty());
    }

    private static AnatomySpec.LimbSpec spec(List<Double> centre, List<Double> radius) {
        return new AnatomySpec.LimbSpec(LimbId.parse("corpunk:left_arm"), BodySocket.ARM_L, "",
                List.of("collision"), VPB, List.of(), null, centre, radius, Map.of(), Set.of(),
                AnatomySpec.RollSpec.fixed());
    }
}

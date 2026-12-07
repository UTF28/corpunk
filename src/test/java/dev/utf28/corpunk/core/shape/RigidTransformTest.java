package dev.utf28.corpunk.core.shape;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The transform every posed bake is measured through. A wrong sign here does not crash anything - it
 * silently bakes a hand into a forearm, which is why the rotation order and the inverse are pinned.
 */
class RigidTransformTest {

    private static final double EPS = 1e-9;

    @Test
    void identityLeavesAPointAlone() {
        assertArrayEquals(new double[]{1.5, -2.25, 0.75},
                RigidTransform.IDENTITY.apply(1.5, -2.25, 0.75), EPS);
        assertArrayEquals(new double[]{1.5, -2.25, 0.75},
                RigidTransform.IDENTITY.applyInverse(1.5, -2.25, 0.75), EPS);
    }

    @Test
    void quarterTurnAboutZSendsXUp() {
        RigidTransform turn = RigidTransform.rotation(0, 0, Math.PI / 2);
        assertArrayEquals(new double[]{0, 1, 0}, turn.apply(1, 0, 0), EPS);
        assertArrayEquals(new double[]{1, 0, 0}, turn.applyInverse(0, 1, 0), EPS);
    }

    /**
     * Intrinsic X-Y-Z means the Z turn happens first. The two orders disagree on this input, so the
     * assertion is a real check rather than a tautology: Z-then-Y lands on +Y, Y-then-Z lands on -Z.
     */
    @Test
    void rotationOrderIsZThenYThenX() {
        RigidTransform pose = RigidTransform.rotation(Math.PI / 2, Math.PI / 2, 0);
        assertArrayEquals(new double[]{0, 1, 0}, pose.apply(1, 0, 0), 1e-9);
    }

    /** The frame change {@code ShapeBaker} uses to read a Y-down model as a Y-up limb. */
    @Test
    void axisFlipIsItsOwnInverse() {
        RigidTransform flip = RigidTransform.scale(1, -1, 1);
        assertArrayEquals(flip.apply(0.5, 0.25, -1.0), flip.applyInverse(0.5, 0.25, -1.0), EPS);
    }

    /**
     * {@code then} matches a pose stack: the parent transform is applied to what the child produced,
     * including the child's offset. This is the only place the accumulation rule is written down.
     */
    @Test
    void thenAppliesThisFirstAndTheParentToItsOffset() {
        RigidTransform child = RigidTransform.translation(1, 0, 0);
        RigidTransform parent = RigidTransform.rotation(0, 0, Math.PI / 2);
        assertArrayEquals(new double[]{0, 1, 0}, child.then(parent).apply(0, 0, 0), EPS);
        double[] moved = child.apply(0, 0, 0);
        assertArrayEquals(parent.apply(moved[0], moved[1], moved[2]),
                child.then(parent).apply(0, 0, 0), EPS);
    }

    /** jOML stores column-major, so row 3 holds the translation and the 4th column is dropped. */
    @Test
    void columnMajorReadsTranslationFromTheFourthColumn() {
        float[] m16 = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 2, 3, 4, 1};
        RigidTransform read = RigidTransform.fromColumnMajor(m16);
        assertArrayEquals(new double[]{2, 3, 4}, read.translation(), EPS);
        assertArrayEquals(RigidTransform.IDENTITY.matrix(), read.matrix(), EPS);
    }

    /** A caller reuses its scratch arrays; a transform that aliased them would change under a bake. */
    @Test
    void inputsAreCopied() {
        double[] matrix = {2, 0, 0, 0, 2, 0, 0, 0, 2};
        double[] shift = {1, 1, 1};
        RigidTransform held = RigidTransform.of(matrix, shift);
        matrix[0] = 99;
        shift[0] = 99;
        assertArrayEquals(new double[]{2, 0, 0, 0, 2, 0, 0, 0, 2}, held.matrix(), EPS);
        assertArrayEquals(new double[]{1, 1, 1}, held.translation(), EPS);
        assertNotSame(matrix, held.matrix());
    }

    @Test
    void malformedTransformsAreRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> RigidTransform.of(new double[]{1, 2, 3}, new double[]{0, 0, 0}));
        assertThrows(IllegalArgumentException.class,
                () -> RigidTransform.of(new double[9], null));
        assertThrows(IllegalArgumentException.class, () -> RigidTransform.of(new double[9],
                new double[]{Double.NaN, 0, 0}));
        assertThrows(IllegalArgumentException.class, () -> RigidTransform.fromColumnMajor(new float[9]));
    }

    /**
     * The two bake paths change from model Y-down to world Y-up in opposite orders: the client baker
     * conjugates the pose ({@code FLIP * model * FLIP}) and reflects each raw corner, {@code shape/BoneBaker}
     * poses first and reflects the box afterwards. They are the same map for exactly one reason -
     * {@code FLIP} is its own inverse - and both committed shapes have to agree cell for cell or the
     * same arm bakes differently depending on which command produced it.
     */
    @Test
    void reflectingTheResultAndChangingTheBasisAreTheSameMap() {
        RigidTransform flip = RigidTransform.scale(1, -1, 1);
        RigidTransform model = RigidTransform.rotation(0.4, -0.9, 0.2)
                .then(RigidTransform.translation(0.3125, -0.5, 0.0625));
        for (double[] corner : new double[][]{{0, 0, 0}, {0.5, -0.25, 1}, {-0.125, 0.75, -0.5}}) {
            double[] conjugated = apply(flip.then(model).then(flip), apply(flip, corner));
            double[] reflected = apply(flip, apply(model, corner));
            assertArrayEquals(reflected, conjugated, EPS,
                    "a bone posed by the renderer and a bone posed by the probe would disagree");
        }
    }

    private static double[] apply(RigidTransform transform, double[] point) {
        return transform.apply(point[0], point[1], point[2]);
    }

    /** Bakes are committed to disk, so the printed form must stay ASCII and fixed. */
    @Test
    void toStringIsAsciiAndCarriesBothParts() {
        String text = RigidTransform.translation(0.5, 0, 0).toString();
        assertTrue(text.startsWith("RigidTransform["), text);
        assertTrue(text.contains("t=[0.5,0.0,0.0]"), text);
        assertTrue(text.chars().allMatch(c -> c < 128), "a dump line must not depend on the console: " + text);
    }
}

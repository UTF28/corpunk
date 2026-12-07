package dev.utf28.corpunk.shape;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The box every later decision is measured off. Two properties matter more than the arithmetic:
 * a box must survive being handed to us with its corners in any order (a rotated bone produces
 * eight corners, not two), and the digest must move only when the shape moves — a bone that is
 * merely renamed or re-indexed is the same bone.
 */
class BoneBoxTest {

    /** 8 corners of the axis box [min,max], deliberately shuffled so the reader has to take extremes. */
    private static float[] cornersOf(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        return new float[]{
                maxX, maxY, maxZ,
                minX, minY, minZ,
                maxX, minY, minZ,
                minX, maxY, minZ,
                maxX, maxY, minZ,
                minX, minY, maxZ,
                maxX, minY, maxZ,
                minX, maxY, maxZ};
    }

    @Test
    void reversedAxisPairIsCanonicalised() {
        BoneBox b = new BoneBox("arm", 0, 0.75F, 0.5F, -0.25F, 0.25F, -0.5F, 0.0F);
        assertEquals(0.25F, b.minX());
        assertEquals(0.75F, b.maxX());
        assertEquals(-0.5F, b.minY());
        assertEquals(0.5F, b.maxY());
        assertEquals(-0.25F, b.minZ());
        assertEquals(0.0F, b.maxZ());
    }

    @Test
    void cubeCornersAreReadAsExtremesNotAsFirstAndLast() {
        BoneBox b = BoneBox.ofCubeCorners("torso", 3, cornersOf(0.25F, 0.0F, -1.0F, 0.75F, 0.5F, -0.5F));
        assertEquals(0.25F, b.minX());
        assertEquals(0.75F, b.maxX());
        assertEquals(-1.0F, b.minZ());
        assertEquals(-0.5F, b.maxZ());
        assertEquals("torso", b.path());
        assertEquals(3, b.cubeIndex());
    }

    @Test
    void wrongCornerCountIsRejectedRatherThanGuessed() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> BoneBox.ofCubeCorners("arm", 0, new float[21]));
        assertTrue(e.getMessage().contains("21"), "the message must say what arrived: " + e.getMessage());
    }

    @Test
    void mirroringFlipsXAndSurvivesRoundTrip() {
        BoneBox arm = new BoneBox("armL", 0, 0.25F, 0.0F, -0.125F, 0.5F, 0.75F, 0.125F);
        BoneBox mirrored = arm.mirroredX();
        assertEquals(-0.5F, mirrored.minX(), "mirror of x=0.25..0.5 across x=0");
        assertEquals(-0.25F, mirrored.maxX());
        assertEquals(arm.minY(), mirrored.minY(), "only the sagittal axis may move");
        assertEquals(arm.geometryKey(), mirrored.mirroredX().geometryKey(),
                "mirroring twice must be the identity, or pairing depends on how many times it ran");
    }

    @Test
    void zeroThicknessCubeIsNotVolume() {
        // Vanilla ships flat cubes (the cape, armour plates). Counting them as geometry would inflate
        // every limb by one voxel on the axis that was meant to be empty.
        BoneBox flat = new BoneBox("cape", 0, 0.0F, 0.0F, 0.0F, 0.5F, 1.0F, 0.0F);
        assertTrue(flat.isEmpty());
        assertEquals(0.0F, flat.volume());
    }

    @Test
    void touchingBoxesOverlapOnlyWhenToleranceAllowsIt() {
        BoneBox a = new BoneBox("torso", 0, 0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F);
        BoneBox b = new BoneBox("arm", 0, 1.0F, 0.0F, 0.0F, 2.0F, 1.0F, 1.0F);
        assertNull(a.intersectionWith(b, 0.0F),
                "a shared face has no volume; a joint found here would be a rounding artefact");
        assertNotNull(a.intersectionWith(b, Observation.CONTACT_EPS),
                "model cubes that visually touch are a joint, and eps is what says so");
        assertTrue(a.overlapWith(b, Observation.CONTACT_EPS) > 0.0F);
        assertEquals(0.0F, a.overlapWith(b, 0.0F));
    }

    @Test
    void gapsWiderThanTheToleranceAreNotContact() {
        BoneBox a = new BoneBox("head", 0, 0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F);
        BoneBox far = new BoneBox("tail", 0, 1.1F, 0.0F, 0.0F, 2.0F, 1.0F, 1.0F);
        assertEquals(0.0F, a.overlapWith(far, Observation.CONTACT_EPS),
                "0.1 blocks is five times the tolerance; calling that a joint would merge a whole model");
    }

    @Test
    void geometryKeyIgnoresNameAndIndex() {
        BoneBox authored = new BoneBox("left_arm", 7, 0.25F, 0.0F, 0.0F, 0.5F, 1.0F, 0.25F);
        BoneBox renamed = new BoneBox("armL", 0, 0.25F, 0.0F, 0.0F, 0.5F, 1.0F, 0.25F);
        assertEquals(authored.geometryKey(), renamed.geometryKey(),
                "a third-party rename must not look like shape drift");
    }

    @Test
    void geometryKeyQuantisesBelowAnyBakePitch() {
        // The key grid is 1/256 block, so a nudge smaller than half a quantum cannot move it: digests
        // must not churn because a pose matrix accumulated one float of error.
        BoneBox a = new BoneBox("b", 0, 0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F);
        BoneBox nudged = new BoneBox("b", 0, 0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F + 1.0F / 1024.0F);
        assertEquals(a.geometryKey(), nudged.geometryKey());

        BoneBox moved = a.movedBy(0.0F, 0.0F, 0.0625F);
        assertTrue(!a.geometryKey().equals(moved.geometryKey()),
                "a quarter-block shift is real drift and must change the key");
    }

    @Test
    void geometryKeyCarriesNoDecimalSeparator() {
        // Rounding to integers is what keeps the key identical under a locale that renders digits or
        // the decimal point differently; a float format would split a shape's identity in two.
        BoneBox negative = new BoneBox("b", 0, -0.3333F, -0.6667F, 0.1234F, 0.9999F, 0.5F, 0.25F);
        String key = negative.geometryKey();
        assertTrue(key.matches("-?\\d+,-?\\d+,-?\\d+,-?\\d+,-?\\d+,-?\\d+"), "unexpected key form: " + key);
    }

    /**
     * The one line that turns model geometry into world geometry, which is what
     * {@code BoneBaker} hands the volume system. Only the vertical axis may move, and the extremes swap
     * rather than stay put: a box authored from model y 2 down to y 4 is a box occupying the world's top
     * two cells, not its bottom two.
     */
    @Test
    void flippingYTurnsModelDownIntoWorldUp() {
        BoneBox b = new BoneBox("b", 0, -1.0F, 2.0F, -3.0F, 1.0F, 4.0F, -2.0F);
        BoneBox up = b.flippedY();
        assertEquals(-4.0F, up.minY(), "the old max becomes the new min");
        assertEquals(-2.0F, up.maxY());
        assertEquals(b.minX(), up.minX(), "a vertical convention must not lean the bone sideways");
        assertEquals(b.minZ(), up.minZ());
        assertEquals(b.height(), up.height(), "a reflection cannot change how tall a bone is");
        assertEquals(b.geometryKey(), b.flippedY().flippedY().geometryKey(),
                "flipping twice must return the model's own reading");
    }

    @Test
    void blockPairIsMinThenMax() {
        BoneBox b = new BoneBox("b", 0, -1.0F, 2.0F, -3.0F, 1.0F, 4.0F, -2.0F);
        double[][] pair = b.asBlockPair();
        assertEquals(-1.0, pair[0][0]);
        assertEquals(2.0, pair[0][1]);
        assertEquals(-3.0, pair[0][2]);
        assertEquals(1.0, pair[1][0]);
        assertEquals(4.0, pair[1][1]);
        assertEquals(-2.0, pair[1][2]);
    }

    @Test
    void toStringIsLocaleIndependent() {        BoneBox b = new BoneBox("arm", 1, 0.25F, 0.0F, 0.0F, 0.5F, 1.0F, 0.25F);
        assertTrue(b.toString().startsWith("arm#1["), b.toString());
        assertTrue(b.toString().matches(".*\\[-?\\d+\\.\\d+.*"),
                "the dump feeds /corpunk probe, so it must never depend on the machine locale: " + b);
    }
}

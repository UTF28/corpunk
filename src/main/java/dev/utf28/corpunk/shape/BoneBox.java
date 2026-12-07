package dev.utf28.corpunk.shape;

import java.util.Locale;

/**
 * One rendered cube lifted into <em>model-root space</em>: blocks rather than the 1/16-block units
 * the cube fields store, and already carried through the bone's accumulated pose.
 *
 * <p>Axis convention, measured from {@code PlayerModel}'s own cube definitions rather than from a
 * tutorial: {@code +Y} points <em>down</em> the body (head spans y 0..0.5 blocks, legs start at
 * y 1.75), and the pivot of {@code left_arm} sits at {@code x = +5/16}. Nothing in this file
 * depends on the X/Z handedness, so a wrong guess there cannot corrupt the geometry — it only has
 * to be resolved once, by the labelling side, and it is printed by {@code /corpunk probe} so the
 * answer can be read off a real model.
 *
 * <p>Deliberately free of Minecraft types: the transform happens in {@link ModelProbe}, which keeps
 * all of the analysis below testable without a running game.
 */
public record BoneBox(String path, int cubeIndex,
                      float minX, float minY, float minZ,
                      float maxX, float maxY, float maxZ) {

    /** Entity model cubes are authored in 1/16-block units; {@code ModelPart.translateAndRotate} divides by the same. */
    public static final float MODEL_UNITS_PER_BLOCK = 16.0F;

    /** Digest grid: 1/256 block. Far finer than any {@code voxelsPerBlock} we bake at, so a digest never moves with pitch. */
    private static final int QUANTUMS_PER_BLOCK = 256;

    public BoneBox {
        if (minX > maxX) { float t = minX; minX = maxX; maxX = t; }
        if (minY > maxY) { float t = minY; minY = maxY; maxY = t; }
        if (minZ > maxZ) { float t = minZ; minZ = maxZ; maxZ = t; }
    }

    /** The cube's raw min/max (model units) through a baked pose matrix, as eight transformed corners. */
    public static BoneBox ofCubeCorners(String path, int cubeIndex, float[] corners) {
        if (corners.length != 24) throw new IllegalArgumentException("8 corners x 3 axes expected, got " + corners.length);
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (int i = 0; i < 24; i += 3) {
            minX = Math.min(minX, corners[i]);
            minY = Math.min(minY, corners[i + 1]);
            minZ = Math.min(minZ, corners[i + 2]);
            maxX = Math.max(maxX, corners[i]);
            maxY = Math.max(maxY, corners[i + 1]);
            maxZ = Math.max(maxZ, corners[i + 2]);
        }
        return new BoneBox(path, cubeIndex, minX, minY, minZ, maxX, maxY, maxZ);
    }

    public float width() {
        return maxX - minX;
    }

    public float height() {
        return maxY - minY;
    }

    public float depth() {
        return maxZ - minZ;
    }

    /** Box volume in blocks cubed. Zero for a flat cube, which is why {@link #isEmpty()} exists. */
    public float volume() {
        return width() * height() * depth();
    }

    public boolean isEmpty() {
        return width() <= 0.0F || height() <= 0.0F || depth() <= 0.0F;
    }

    public float midX() {
        return (minX + maxX) / 2.0F;
    }

    public float midY() {
        return (minY + maxY) / 2.0F;
    }

    public float midZ() {
        return (minZ + maxZ) / 2.0F;
    }

    /** Reflection across the model's sagittal plane {@code x = 0}, which is where limb pairing happens. */
    public BoneBox mirroredX() {
        return new BoneBox(path, cubeIndex, -maxX, minY, minZ, -minX, maxY, maxZ);
    }

    /**
     * Model space to world space on the vertical axis: {@code +Y} down the body becomes {@code +Y} up.
     *
     * <p>Reflecting a box is still a box, so the compact constructor's min/max sort is the whole job.
     * A bone's own corners must be reflected <em>after</em> its pose has been applied (which
     * {@code ModelProbe} has already done by the time a box exists here), never instead of it - see
     * {@code RigidTransformTest} for why the two orders agree only in that one.
     */
    public BoneBox flippedY() {
        return new BoneBox(path, cubeIndex, minX, -maxY, minZ, maxX, -minY, maxZ);
    }

    public BoneBox movedBy(float dx, float dy, float dz) {
        return new BoneBox(path, cubeIndex, minX + dx, minY + dy, minZ + dz, maxX + dx, maxY + dy, maxZ + dz);
    }

    /** Box A intersected with box B, each grown by {@code eps}; {@code null} when they miss. */
    public BoneBox intersectionWith(BoneBox other, float eps) {
        float x0 = Math.max(minX - eps, other.minX - eps);
        float y0 = Math.max(minY - eps, other.minY - eps);
        float z0 = Math.max(minZ - eps, other.minZ - eps);
        float x1 = Math.min(maxX + eps, other.maxX + eps);
        float y1 = Math.min(maxY + eps, other.maxY + eps);
        float z1 = Math.min(maxZ + eps, other.maxZ + eps);
        if (x0 >= x1 || y0 >= y1 || z0 >= z1) return null;
        return new BoneBox(path, cubeIndex, x0, y0, z0, x1, y1, z1);
    }

    /** Shared volume with another box; {@code eps} lets two cubes that merely touch count as overlapping. */
    public float overlapWith(BoneBox other, float eps) {
        BoneBox shared = intersectionWith(other, eps);
        return shared == null ? 0.0F : shared.volume();
    }

    /** {@code [min, max]} in blocks, the shape {@code core.shape.ShapeBakeMath} consumes. */
    public double[][] asBlockPair() {
        return new double[][]{
                {minX, minY, minZ},
                {maxX, maxY, maxZ}};
    }

    /** Quantised, locale-free geometry key. Names are excluded on purpose: this is the staleness signal. */
    public String geometryKey() {
        StringBuilder sb = new StringBuilder(48);
        appendQuantum(sb, minX);
        sb.append(',');
        appendQuantum(sb, minY);
        sb.append(',');
        appendQuantum(sb, minZ);
        sb.append(',');
        appendQuantum(sb, maxX);
        sb.append(',');
        appendQuantum(sb, maxY);
        sb.append(',');
        appendQuantum(sb, maxZ);
        return sb.toString();
    }

    private static void appendQuantum(StringBuilder sb, float blocks) {
        sb.append(Math.round(blocks * QUANTUMS_PER_BLOCK));
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "%s#%d[%.4f,%.4f,%.4f -> %.4f,%.4f,%.4f]",
                path, cubeIndex, minX, minY, minZ, maxX, maxY, maxZ);
    }
}

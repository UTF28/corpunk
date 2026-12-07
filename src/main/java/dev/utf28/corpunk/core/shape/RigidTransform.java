package dev.utf28.corpunk.core.shape;

/**
 * A 3x3 linear map plus a translation, in blocks, with no Minecraft types. Model cubes are posed by
 * their parts, so the baker needs to voxelise a <i>rotated</i> box; testing the inverse instead of
 * transforming the geometry keeps the centre-in-box rule of {@link ShapeBakeMath} intact.
 *
 * <p>Immutable, and stored row-major, so a {@link BakeBox} stays a value that two clients bake
 * identically. Scale is representable here (any 3x3 works) even though vanilla poses do not use it.
 */
public final class RigidTransform {

    public static final RigidTransform IDENTITY =
            new RigidTransform(new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1}, new double[]{0, 0, 0});

    private final double[] m;
    private final double[] t;

    private RigidTransform(double[] m, double[] t) {
        this.m = m;
        this.t = t;
    }

    public static RigidTransform identity() {
        return IDENTITY;
    }

    public static RigidTransform translation(double x, double y, double z) {
        return new RigidTransform(IDENTITY.m.clone(), new double[]{x, y, z});
    }

    /** Axis scaling; {@code (1, -1, 1)} is the change of basis from model space to "positive Y is up". */
    public static RigidTransform scale(double sx, double sy, double sz) {
        return new RigidTransform(new double[]{sx, 0, 0, 0, sy, 0, 0, 0, sz}, new double[]{0, 0, 0});
    }

    /**
     * Intrinsic X-Y-Z: a point is turned about Z first, then Y, then X. Only the order matters here,
     * because a bake records the angles it used, so a reader can reproduce the same matrix.
     */
    public static RigidTransform rotation(double xRot, double yRot, double zRot) {
        return new RigidTransform(mul3(aboutX(xRot), mul3(aboutY(yRot), aboutZ(zRot))),
                new double[]{0, 0, 0});
    }

    private static double[] aboutX(double a) {
        double c = Math.cos(a);
        double s = Math.sin(a);
        return new double[]{1, 0, 0, 0, c, -s, 0, s, c};
    }

    private static double[] aboutY(double a) {
        double c = Math.cos(a);
        double s = Math.sin(a);
        return new double[]{c, 0, s, 0, 1, 0, -s, 0, c};
    }

    private static double[] aboutZ(double a) {
        double c = Math.cos(a);
        double s = Math.sin(a);
        return new double[]{c, -s, 0, s, c, 0, 0, 0, 1};
    }

    private static double[] mul3(double[] a, double[] b) {
        double[] out = new double[9];
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                out[row * 3 + col] = a[row * 3] * b[col] + a[row * 3 + 1] * b[3 + col]
                        + a[row * 3 + 2] * b[6 + col];
            }
        }
        return out;
    }

    /** {@code m9} row-major, {@code t3} in blocks; both are copied so the caller can reuse its arrays. */
    public static RigidTransform of(double[] m9, double[] t3) {
        if (m9 == null || m9.length != 9) throw new IllegalArgumentException("needs a 3x3 matrix");
        if (t3 == null || t3.length != 3) throw new IllegalArgumentException("needs a translation");
        for (double v : m9) {
            if (!Double.isFinite(v)) throw new IllegalArgumentException("matrix has a non-finite entry");
        }
        for (double v : t3) {
            if (!Double.isFinite(v)) throw new IllegalArgumentException("translation has a non-finite entry");
        }
        return new RigidTransform(m9.clone(), t3.clone());
    }

    /**
     * Reads a 4x4 matrix the way {@code Matrix4f.store} writes one: 16 floats, column-major. The bottom
     * row is ignored, which is what a render transform needs - it carries no projection.
     */
    public static RigidTransform fromColumnMajor(float[] m16) {
        if (m16 == null || m16.length != 16) throw new IllegalArgumentException("needs 16 floats");
        double[] matrix = new double[9];
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                matrix[row * 3 + col] = m16[col * 4 + row];
            }
        }
        return of(matrix, new double[]{m16[12], m16[13], m16[14]});
    }

    /** {@code this} applied first, {@code after} second. Matches how a pose stack accumulates parents. */
    public RigidTransform then(RigidTransform after) {
        return of(mul3(after.m, m), applyInto(t, after.m, after.t));
    }

    public double[] apply(double x, double y, double z) {
        return applyInto(new double[]{x, y, z}, m, t);
    }

    /** Undoes this transform: transpose for the linear part, since the inverse of a rotation is its transpose. */
    public double[] applyInverse(double x, double y, double z) {
        double[] d = {x - t[0], y - t[1], z - t[2]};
        double[] out = new double[3];
        for (int row = 0; row < 3; row++) {
            out[row] = d[0] * m[row] + d[1] * m[3 + row] + d[2] * m[6 + row];
        }
        return out;
    }

    public double[] translation() {
        return t.clone();
    }

    public double[] matrix() {
        return m.clone();
    }

    private static double[] applyInto(double[] p, double[] matrix, double[] offset) {
        double[] out = new double[3];
        for (int row = 0; row < 3; row++) {
            out[row] = matrix[row * 3] * p[0] + matrix[row * 3 + 1] * p[1] + matrix[row * 3 + 2] * p[2]
                    + offset[row];
        }
        return out;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("RigidTransform[");
        for (int row = 0; row < 3; row++) {
            if (row > 0) sb.append(',');
            sb.append('[').append(m[row * 3]).append(',').append(m[row * 3 + 1]).append(',')
                    .append(m[row * 3 + 2]).append(']');
        }
        sb.append(",t=[").append(t[0]).append(',').append(t[1]).append(',').append(t[2]).append("]]");
        return sb.toString();
    }
}

package dev.utf28.corpunk.core.volume;

import java.util.ArrayList;
import java.util.List;

/**
 * The 24 proper rotations of the cube.
 *
 * <p>{@link #index()} is part of the wire format: saved limb slots store {@code O:0..23} and
 * shape JSON may list {@code forbidden_orientations} by index. The table is therefore built by
 * breadth-first closure over the three quarter turns starting at the identity, which pins
 * {@code 0 == IDENTITY} and keeps the ordering reproducible across JVMs and versions. Any
 * change to this enumeration is a data-format change and needs an ADR.
 */
public final class Orientation {

    /** Signed unit axes, used for the fast (image-of-X, image-of-Z) lookup. */
    static final Voxel[] AXIS_SIGNS = {
            new Voxel(1, 0, 0), new Voxel(-1, 0, 0),
            new Voxel(0, 1, 0), new Voxel(0, -1, 0),
            new Voxel(0, 0, 1), new Voxel(0, 0, -1),
    };

    private static final Voxel X = AXIS_SIGNS[0];
    private static final Voxel Y = AXIS_SIGNS[2];
    private static final Voxel Z = AXIS_SIGNS[4];

    private static final Orientation[] ALL = build();
    private static final int[][] INDEX_LOOKUP = new int[6][6];

    static {
        for (int[] row : INDEX_LOOKUP) {
            java.util.Arrays.fill(row, -1);
        }
        for (Orientation o : ALL) {
            INDEX_LOOKUP[axisId(o.ax)][axisId(o.az)] = o.index;
        }
    }

    public static final Orientation IDENTITY = ALL[0];

    /**
     * All 24 rotations, in index order. Exposed so datagen and tests can iterate the space
     * without depending on {@link #count()} and {@link #byIndex(int)} staying in sync.
     */
    public static List<Orientation> all() {
        return List.of(ALL);
    }

    /**
     * Right-handed quarter turns, resolved through the table so their indices are stable:
     * {@code ROT_X} maps Y to Z, {@code ROT_Y} maps Z to X, {@code ROT_Z} maps X to Y.
     */
    public static final Orientation ROT_X = byAxes(X, Z, Y.negateSafe());
    public static final Orientation ROT_Y = byAxes(Z.negateSafe(), Y, X);
    public static final Orientation ROT_Z = byAxes(Y, X.negateSafe(), Z);

    private final Voxel ax;
    private final Voxel ay;
    private final Voxel az;
    private final int index;

    private Orientation(Voxel ax, Voxel ay, Voxel az, int index) {
        this.ax = ax;
        this.ay = ay;
        this.az = az;
        this.index = index;
    }

    public static Orientation byIndex(int i) {
        if (i < 0 || i >= ALL.length) {
            throw new IllegalArgumentException("orientation index out of range: " + i);
        }
        return ALL[i];
    }

    public static int count() {
        return ALL.length;
    }

    public int index() {
        return index;
    }

    public boolean isIdentity() {
        return index == IDENTITY.index;
    }

    public Voxel apply(Voxel v) {
        return new Voxel(
                v.x() * ax.x() + v.y() * ay.x() + v.z() * az.x(),
                v.x() * ax.y() + v.y() * ay.y() + v.z() * az.y(),
                v.x() * ax.z() + v.y() * ay.z() + v.z() * az.z());
    }

    /** Rotations have no translation, so normals transform exactly like direction vectors. */
    public Voxel applyNormal(Voxel n) {
        return apply(n);
    }

    /** {@code this} applied after {@code other}: {@code result(v) == this.apply(other.apply(v))}. */
    public Orientation compose(Orientation other) {
        return byAxes(apply(other.ax), apply(other.ay), apply(other.az));
    }

    public Orientation inverted() {
        // Inverse of a rotation is its transpose; the columns of R^T are the rows of R.
        return byAxes(new Voxel(ax.x(), ay.x(), az.x()),
                new Voxel(ax.y(), ay.y(), az.y()),
                new Voxel(ax.z(), ay.z(), az.z()));
    }

    /** {@code q} quarter turns around a world axis, applied after this orientation. */
    public Orientation rotate(RotationAxis axis, int q) {
        Orientation step = switch (axis) {
            case X -> ROT_X;
            case Y -> ROT_Y;
            case Z -> ROT_Z;
        };
        Orientation spin = IDENTITY;
        for (int i = Math.floorMod(q, 4); i > 0; i--) {
            spin = step.compose(spin);
        }
        return spin.compose(this);
    }

    /** Size of the axis-aligned box enclosing a rotated box of the given size. */
    public Voxel applySize(Voxel size) {
        int x = Math.abs(ax.x()) * size.x() + Math.abs(ay.x()) * size.y() + Math.abs(az.x()) * size.z();
        int y = Math.abs(ax.y()) * size.x() + Math.abs(ay.y()) * size.y() + Math.abs(az.y()) * size.z();
        int z = Math.abs(ax.z()) * size.x() + Math.abs(ay.z()) * size.y() + Math.abs(az.z()) * size.z();
        return new Voxel(x, y, z);
    }

    /**
     * The first rotation carrying {@code from} onto {@code to}, tie-broken by table order.
     * Not unique (three rotations share the same image of one axis), so never treat the
     * choice as canonical.
     */
    public static Orientation aligning(Voxel from, Voxel to) {
        for (Orientation o : ALL) {
            if (o.apply(from).equals(to)) return o;
        }
        throw new IllegalArgumentException("no rotation maps " + from + " onto " + to);
    }

    static Orientation byAxes(Voxel a, Voxel b, Voxel c) {
        if (a.cross(b).dot(c) != 1) {
            throw new IllegalArgumentException("not a proper rotation: " + a + " " + b + " " + c);
        }
        int i = INDEX_LOOKUP[axisId(a)][axisId(c)];
        if (i < 0) throw new IllegalStateException("rotation table has no entry for X->" + a + ", Z->" + c);
        return ALL[i];
    }

    private static int axisId(Voxel v) {
        for (int i = 0; i < AXIS_SIGNS.length; i++) {
            if (AXIS_SIGNS[i].equals(v)) return i;
        }
        throw new IllegalArgumentException("not a signed unit axis: " + v);
    }

    private static Orientation[] build() {
        Orientation identity = new Orientation(X, Y, Z, 0);
        Orientation rotX = new Orientation(X, Z, Y.negateSafe(), 0);
        Orientation rotY = new Orientation(Z.negateSafe(), Y, X, 0);
        Orientation rotZ = new Orientation(Y, X.negateSafe(), Z, 0);
        Orientation[] steps = {rotX, rotY, rotZ};

        List<Orientation> out = new ArrayList<>(24);
        out.add(identity);
        for (int head = 0; head < out.size(); head++) {
            Orientation o = out.get(head);
            for (Orientation step : steps) {
                Orientation next = new Orientation(o.apply(step.ax), o.apply(step.ay), o.apply(step.az), 0);
                boolean known = false;
                for (Orientation existing : out) {
                    if (existing.ax.equals(next.ax) && existing.ay.equals(next.ay) && existing.az.equals(next.az)) {
                        known = true;
                        break;
                    }
                }
                if (!known) out.add(new Orientation(next.ax, next.ay, next.az, out.size()));
            }
        }
        if (out.size() != 24) throw new IllegalStateException("expected 24 rotations, got " + out.size());
        return out.toArray(new Orientation[0]);
    }

    @Override
    public String toString() {
        return "R" + index;
    }
}

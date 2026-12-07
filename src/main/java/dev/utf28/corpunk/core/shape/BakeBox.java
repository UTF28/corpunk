package dev.utf28.corpunk.core.shape;

import java.util.Locale;

/**
 * One rendered cube, expressed in blocks with the pose its part carries. This is the handoff between
 * the client baker, which reads a live model, and {@link LimbBake}, which turns boxes into cells.
 *
 * <p>Keeping the pose instead of pre-transforming the corners is the point: an axis-aligned bounding
 * box of a slanted arm is a <i>fatter</i> arm, and at 1/8 pitch that inflation is most of the limb.
 *
 * <p>Array components are copied in and are not part of {@code equals}; boxes are only ever held in a
 * list on the way to a bake, never used as a map key.
 */
public record BakeBox(double[] min, double[] max, RigidTransform pose) {

    public BakeBox {
        min = requireVector(min, "min");
        max = requireVector(max, "max");
        pose = pose == null ? RigidTransform.identity() : pose;
        for (int i = 0; i < 3; i++) {
            if (min[i] > max[i]) {
                throw new IllegalArgumentException("box corner " + axisName(i) + " runs backwards: "
                        + min[i] + " > " + max[i]);
            }
        }
    }

    public static BakeBox of(double[] min, double[] max) {
        return new BakeBox(min, max, RigidTransform.identity());
    }

    /** Centred half-extents, the spelling an anatomy hit box uses. */
    public static BakeBox ofCentreRadius(double[] centre, double[] radius) {
        double[] c = requireVector(centre, "centre");
        double[] r = requireVector(radius, "radius");
        double[] min = new double[3];
        double[] max = new double[3];
        for (int i = 0; i < 3; i++) {
            double half = Math.abs(r[i]);
            min[i] = c[i] - half;
            max[i] = c[i] + half;
        }
        return new BakeBox(min, max, RigidTransform.identity());
    }

    public BakeBox withPose(RigidTransform next) {
        return new BakeBox(min, max, next);
    }

    /** Box centre, which is where a joint or hit point belongs when the box is the only hint. */
    public double[] centre() {
        return new double[]{(min[0] + max[0]) / 2.0, (min[1] + max[1]) / 2.0, (min[2] + max[2]) / 2.0};
    }

    public double sizeAlong(int axis) {
        return max[axis] - min[axis];
    }

    public boolean isAxisAligned() {
        return pose == RigidTransform.IDENTITY;
    }

    private static double[] requireVector(double[] v, String what) {
        if (v == null || v.length != 3) throw new IllegalArgumentException(what + " needs 3 components");
        double[] out = v.clone();
        for (double d : out) {
            if (!Double.isFinite(d)) throw new IllegalArgumentException(what + " has a non-finite component");
        }
        return out;
    }

    private static String axisName(int axis) {
        return switch (axis) {
            case 0 -> "X";
            case 1 -> "Y";
            default -> "Z";
        };
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "BakeBox[(%.3f,%.3f,%.3f)-(%.3f,%.3f,%.3f)]",
                min[0], min[1], min[2], max[0], max[1], max[2]);
    }
}

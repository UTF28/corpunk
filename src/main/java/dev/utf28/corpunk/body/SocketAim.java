package dev.utf28.corpunk.body;

import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.limb.BodySocket;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Which socket a crosshair is on. The anatomy's {@code hit_box} is an ellipsoid in the frame the renderer
 * draws it in - the host's feet, turned by {@code 180 - bodyRot} about Y - so the ray is turned the other
 * way to land in that same frame and the box the player sees is the box the test hits.
 *
 * <p>Game-free: a ray, a yaw and a spec.
 */
public final class SocketAim {

    private SocketAim() {
    }

    /**
     * @param rx,ry,rz ray start relative to the host's feet, in world axes
     * @param dx,dy,dz view direction in world axes
     * @param bodyRot  host body yaw in degrees, the number the renderer turns the model by
     * @return the socket whose hit ellipsoid the ray enters first, or {@code null} when it enters none
     */
    @Nullable
    public static BodySocket pick(@Nullable AnatomySpec spec, double rx, double ry, double rz,
                                  double dx, double dy, double dz, float bodyRot) {
        if (spec == null) return null;
        double angle = Math.toRadians(180.0D - bodyRot);
        double sin = Math.sin(angle);
        double cos = Math.cos(angle);
        double ox = rx * cos - rz * sin;
        double oz = rx * sin + rz * cos;
        double vx = dx * cos - dz * sin;
        double vz = dx * sin + dz * cos;
        BodySocket best = null;
        double nearest = Double.MAX_VALUE;
        for (AnatomySpec.LimbSpec part : spec.parts()) {
            if (part.socket() == null) continue;
            double t = enter(part.hitCenter(), part.hitRadius(), ox, ry, oz, vx, dy, vz);
            if (t < nearest) {
                nearest = t;
                best = part.socket();
            }
        }
        return best;
    }

    /** Distance along the ray at which it reaches the ellipsoid, or {@link Double#MAX_VALUE} when it misses. */
    private static double enter(List<Double> center, List<Double> radius,
                                double ox, double oy, double oz, double dx, double dy, double dz) {
        if (center.size() < 3 || radius.size() < 3) return Double.MAX_VALUE;
        double ax = radius.get(0);
        double ay = radius.get(1);
        double az = radius.get(2);
        if (ax <= 0.0D || ay <= 0.0D || az <= 0.0D) return Double.MAX_VALUE;
        // Scale each axis by its radius, which turns the ellipsoid into a unit sphere, then solve the quadratic.
        double px = (ox - center.get(0)) / ax;
        double py = (oy - center.get(1)) / ay;
        double pz = (oz - center.get(2)) / az;
        double qx = dx / ax;
        double qy = dy / ay;
        double qz = dz / az;
        double a = qx * qx + qy * qy + qz * qz;
        if (a <= 0.0D) return Double.MAX_VALUE;
        double b = px * qx + py * qy + pz * qz;
        double c = px * px + py * py + pz * pz - 1.0D;
        double disc = b * b - a * c;
        if (disc < 0.0D) return Double.MAX_VALUE;
        double root = Math.sqrt(disc);
        double far = (-b + root) / a;
        if (far < 0.0D) return Double.MAX_VALUE;
        // A ray that starts inside the ellipsoid is already on it, so it enters at zero.
        return Math.max((-b - root) / a, 0.0D);
    }
}

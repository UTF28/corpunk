package dev.utf28.corpunk.core.volume;

/**
 * A single voxel in a limb's local grid. All three components are non-negative after
 * {@link LimbShape} normalisation, but the record itself does not enforce that because
 * offsets and normals share the type.
 */
public record Voxel(int x, int y, int z) implements Comparable<Voxel> {

    public static final Voxel ZERO = new Voxel(0, 0, 0);

    public Voxel add(Voxel o) {
        return new Voxel(x + o.x, y + o.y, z + o.z);
    }

    public Voxel sub(Voxel o) {
        return new Voxel(x - o.x, y - o.y, z - o.z);
    }

    /** Manhattan distance, used as the tie-breaker in the packer. */
    public int manhattan(Voxel o) {
        return Math.abs(x - o.x) + Math.abs(y - o.y) + Math.abs(z - o.z);
    }

    public int dot(Voxel o) {
        return x * o.x + y * o.y + z * o.z;
    }

    public Voxel cross(Voxel o) {
        return new Voxel(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x);
    }

    public Voxel negateSafe() {
        return new Voxel(-x, -y, -z);
    }

    @Override
    public int compareTo(Voxel o) {
        if (z != o.z) return Integer.compare(z, o.z);
        if (y != o.y) return Integer.compare(y, o.y);
        return Integer.compare(x, o.x);
    }
}

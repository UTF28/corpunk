package dev.utf28.corpunk.core.volume;

import java.util.List;

/** A limb currently occupying part of a {@link VolumeGrid}. */
public record Placement(String key, LimbShape shape, Voxel origin, Orientation orientation) {

    public Placement {
        if (key == null || shape == null || origin == null || orientation == null) {
            throw new IllegalArgumentException("placement fields must not be null");
        }
    }

    public Placement oriented() {
        return new Placement(key, shape.oriented(orientation), origin, Orientation.IDENTITY);
    }

    /** Absolute grid cells this placement occupies. */
    public List<Voxel> occupied() {
        LimbShape s = shape.oriented(orientation);
        return s.cells().stream().map(v -> v.add(origin)).toList();
    }

    public int sizeX() {
        return shape.oriented(orientation).width();
    }

    public int sizeY() {
        return shape.oriented(orientation).height();
    }

    public int sizeZ() {
        return shape.oriented(orientation).depth();
    }
}

package dev.utf28.corpunk.core.volume;

import java.util.Set;

/**
 * One LEGO-style socket on a limb: which bus it carries, which way it points, and how much
 * bandwidth it has. {@code local} and {@code normal} are in the shape's normalised grid space.
 *
 * @param gauge    connector standard, e.g. {@code corpunk:standard-8}; two cells mate only with equal gauges
 * @param channels parallel lines on this bus, e.g. how many vessels or nerves fit
 */
public record ConnectorCell(String id, Voxel local, Voxel normal, BusKind bus,
                            PinKind pin, String gauge, int channels, Set<String> tags) {

    public ConnectorCell {
        if (id == null || id.isEmpty()) throw new IllegalArgumentException("connector id required");
        if (bus == null || pin == null) throw new IllegalArgumentException("bus and pin required");
        if (gauge == null || gauge.isEmpty()) gauge = "corpunk:standard-8";
        if (channels < 0) throw new IllegalArgumentException("negative channels on " + id);
        tags = tags == null ? Set.of() : Set.copyOf(tags);
    }

    /** The cell just outside this connector, i.e. where the mating part must sit. */
    public Voxel mouth() {
        return local.add(normal);
    }
}

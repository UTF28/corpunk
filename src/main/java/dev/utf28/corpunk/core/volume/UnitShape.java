package dev.utf28.corpunk.core.volume;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * One functional part of a limb: an arm is an upper arm, a forearm and a hand, and a later surgery
 * table edits one of them without touching the rest.
 *
 * <p>Cells are authored in the limb's local grid, before {@link LimbShape} normalisation moves them,
 * so a unit written next to its limb needs no coordinate bookkeeping of its own. A unit may not
 * reach outside its limb and no two units may share a cell; both rules are enforced by
 * {@code LimbShape.of}, because only the limb knows the whole cell set.
 *
 * <p>A limb that declares no units is not unpartitioned garbage: {@link LimbShape#units()} coming
 * back empty means the whole limb is one implicit unit, which is what every M1 shape is.
 */
public record UnitShape(String id, Set<Voxel> cells, List<ConnectorCell> connectors) {

    public UnitShape {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("unit id required");
        if (cells == null || cells.isEmpty()) throw new IllegalArgumentException("unit " + id + " has no cells");
        Set<Voxel> ordered = new LinkedHashSet<>();
        for (Voxel v : new TreeSet<>(cells)) ordered.add(v);
        cells = Collections.unmodifiableSet(ordered);
        if (connectors == null) connectors = List.of();
        for (ConnectorCell c : connectors) {
            if (!cells.contains(c.local())) {
                throw new IllegalArgumentException("unit " + id + " has connector " + c.id()
                        + " on a cell it does not own: " + c.local());
            }
        }
        connectors = List.copyOf(connectors);
    }

    public UnitShape(String id, Set<Voxel> cells) {
        this(id, cells, List.of());
    }
}

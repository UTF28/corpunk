package dev.utf28.corpunk.core.volume;

import java.util.Set;

/**
 * Result of asking a grid whether a shape fits. {@code conflicts} names the occupying keys so the
 * client can flash exactly the cells that fought back, and so the server log explains itself.
 */
public record PlacementCheck(PlacementStatus status, Set<Voxel> cells, Set<String> conflicts, int freeCells) {

    public static PlacementCheck ok(Set<Voxel> cells, int freeCells) {
        return new PlacementCheck(PlacementStatus.OK, cells, Set.of(), freeCells);
    }

    public static PlacementCheck fail(PlacementStatus status, Set<Voxel> cells, Set<String> conflicts, int freeCells) {
        return new PlacementCheck(status, cells, conflicts, freeCells);
    }

    public boolean allowed() {
        return status == PlacementStatus.OK;
    }
}

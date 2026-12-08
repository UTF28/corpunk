package dev.utf28.corpunk.core.volume;

/** Why a placement was refused. The client renders these as cell states, never as free text. */
public enum PlacementStatus {
    OK,
    OUT_OF_BOUNDS,
    OVERLAP,
    UNKNOWN_SHAPE,
    ORIENTATION_FORBIDDEN,
    /** Grid belongs to an inventory that is currently closed elsewhere. */
    GRID_LOCKED,
    /** The pack has no room left for anything of this size. */
    NO_CAPACITY,
    /** Client sent an edit against a stale grid; drop it and resync. */
    STALE_REVISION,
    /** Player has no permission to touch this container. */
    NOT_PERMITTED,
    /** Connector gauges or pins disagree; a warning in M1, a hard rule in M2. */
    CONNECTOR_MISMATCH,
    /** A target cell lacks a trait the edit requires, e.g. a manual place outside the editable half. */
    CELL_FORBIDDEN,
    /** The shape was authored at a different voxel pitch than this grid's, so no cell means the same thing. */
    PITCH_MISMATCH
}

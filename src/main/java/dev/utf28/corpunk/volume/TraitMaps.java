package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.core.volume.CellTrait;
import dev.utf28.corpunk.core.volume.CellTraitMap;

/**
 * The trait maps the hosts hand out.
 *
 * <p>Traits are derived from what the host is, so they are computed here from the host's dimensions
 * rather than read from a save. That is what keeps a bag's editable half identical across loads and
 * lets the split change without a migration.
 */
public final class TraitMaps {

    /** The fraction of a bag's layers a player may edit by hand; the rest is storage only. */
    public static final double DEFAULT_EDIT_FRACTION = 0.5;

    private TraitMaps() {
    }

    /** The specimen bag as shipped: 4x6x4, the upper half editable, the whole volume storable. */
    public static CellTraitMap specimenBag() {
        return specimenBag(StackVolumeStore.BAG_WIDTH, StackVolumeStore.BAG_HEIGHT,
                StackVolumeStore.BAG_DEPTH, DEFAULT_EDIT_FRACTION);
    }

    /**
     * @param editFraction how much of the height is hand-editable, in {@code [0,1]}; NaN is rejected
     *                     rather than silently rounded to an empty editing area
     */
    public static CellTraitMap specimenBag(int width, int height, int depth, double editFraction) {
        if (!(editFraction >= 0.0 && editFraction <= 1.0)) {
            throw new IllegalArgumentException("edit fraction must be within [0,1]: " + editFraction);
        }
        int editableLayers = (int) Math.round(height * editFraction);
        return CellTraitMap.splitY(width, height, depth, height - editableLayers,
                CellTrait.EDITABLE | CellTrait.STORABLE, CellTrait.STORABLE);
    }
}

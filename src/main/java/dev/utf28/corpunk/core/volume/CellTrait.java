package dev.utf28.corpunk.core.volume;

/**
 * What a single grid cell is allowed to do, as a bit mask.
 *
 * <p>A grid used to be uniform: every cell could hold a limb and every cell could be edited. That is
 * enough for one bag, but not for the hosts this design grows into - a specimen bag edits only part
 * of its volume, a limb crate stores but never edits, a surgery table cuts. Rather than splitting the
 * grid in two (which would make a limb moved from the storage half to the editing half change
 * identity), the split is a property of the cell.
 *
 * <p>Masks are plain {@code int}s rather than an enum set so a trait map stays a flat {@code int[]}
 * that serialises exactly like the occupancy bitset does.
 */
public final class CellTrait {

    /** A manual place, move or rotate may target this cell. */
    public static final int EDITABLE = 1;

    /** Auto-pack and store-back may put a limb here. */
    public static final int STORABLE = 1 << 1;

    /** Reserved for the cutting tools; no M1 path reads it. */
    public static final int CUTTABLE = 1 << 2;

    /** Reserved for a surgery table; no M1 path reads it. */
    public static final int STERILE = 1 << 3;

    /** Reserved for the power bus; no M1 path reads it. */
    public static final int POWERED = 1 << 4;

    /** A cell that accepts nothing. */
    public static final int NONE = 0;

    /**
     * What every grid has always had. Existing grids, saves and tests keep behaving identically
     * because nothing asks for a trait until a host supplies a trait map.
     */
    public static final int DEFAULT = EDITABLE | STORABLE;

    /** Whether {@code mask} carries every bit in {@code required}; {@code required == 0} is always true. */
    public static boolean has(int mask, int required) {
        return required == 0 || (mask & required) == required;
    }

    private CellTrait() {
    }
}

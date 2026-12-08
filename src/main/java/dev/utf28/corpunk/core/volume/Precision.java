package dev.utf28.corpunk.core.volume;

/**
 * How fine an edit is allowed to be, coarsest first.
 *
 * <p>The declaration order is the ladder: a tool working at one precision may never produce a cut
 * finer than it. The tools are M2, but the modification record already carries the precision an
 * edit was made at, so a wound from a blunt instrument cannot later be passed off as surgery.
 *
 * <p>Persisted by {@code name()} and never by ordinal, so adding a rung is not a save migration.
 */
public enum Precision {
    /** A whole block: a blunt hit moves or removes an entire limb. */
    BLOCK,
    /** A whole limb: a blade separates one limb from its host. */
    LIMB,
    /** One cube, 1/8 of a block: a scalpel, and never below 2x2x2. */
    CUBE,
    /** One eighth of a cube: a precision scalpel under a magnifier. */
    PIXEL
}

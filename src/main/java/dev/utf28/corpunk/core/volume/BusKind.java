package dev.utf28.corpunk.core.volume;

/**
 * The four internal "buses" a LEGO-style connector can carry. {@code STRUCTURE} is the only
 * one that matters for M1 placement; the others are data-complete now so that the circulation
 * systems can arrive without a format change.
 */
public enum BusKind {
    /** Load bearing; required for a limb to stay attached. */
    STRUCTURE,
    /** Nerve conduction; gates limb responsiveness and, later, mental side effects. */
    NERVE,
    /** Blood vessel; carries {@code vessel_caliber} and feeds the necrosis graph. */
    VESSEL,
    /** Mana conduit; preservation and recharge. */
    ENERGY
}

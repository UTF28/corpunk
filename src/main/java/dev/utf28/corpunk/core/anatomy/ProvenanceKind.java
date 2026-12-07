package dev.utf28.corpunk.core.anatomy;

/** Why a particular anatomy spec was chosen; printed by {@code /corpunk anatomy dump}. */
public enum ProvenanceKind {
    /** The entity type id appeared in {@code target.entity_types}. */
    EXPLICIT,
    /** Matched through an entity type tag. */
    TAG,
    /** Inherited from another spec's {@code fallback}. */
    INHERITED,
    /** Nothing matched; geometry was derived from the collision box alone. */
    PROCEDURAL
}

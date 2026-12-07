package dev.utf28.corpunk.core.attr;

import java.util.UUID;

/**
 * The contribution of exactly one limb to one host attribute. Plans are kept separate from the
 * modifiers actually applied because the host carries a single aggregated modifier per attribute
 * (see {@link GraftMath}); a plan is the audit trail behind that aggregate.
 */
public record ModifierPlan(String forgeKey, double value, int operation, UUID limbId, String sourceKey) {
}

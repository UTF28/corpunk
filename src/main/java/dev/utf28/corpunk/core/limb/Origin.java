package dev.utf28.corpunk.core.limb;

import java.util.UUID;

/**
 * Provenance of a limb: which corpse it came from. Kept as strings plus a uuid so the value type
 * survives both the entity being gone and the mod that added the mob being uninstalled.
 */
public record Origin(String entityType, UUID sourceUuid, String dimension, long harvestedGameTime) {

    public static Origin unknown() {
        return new Origin("unknown", null, "unknown", 0L);
    }

    public boolean isPlayer() {
        return "minecraft:player".equals(entityType);
    }
}

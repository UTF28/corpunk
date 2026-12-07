package dev.utf28.corpunk.core.shape;

import java.util.Locale;

/**
 * Where a baked shape came from, written into the {@code derived_from} block of a dump.
 *
 * <p>This is not decoration. A committed bake is a file that outlives the model it was read from, so a
 * later editor needs to know whether the cells came from a real model or from a collision guess - the
 * first is worth re-baking after a model change, the second is worth replacing with an authored shape.
 */
public record BakeProvenance(String entityType, String part, String pose, String tool) {

    public static final String TOOL_MODEL = "vanilla_model";
    public static final String TOOL_COLLISION = "collision_box";
    /** The part's own definition pose, with no animation applied, which is the only reproducible choice. */
    public static final String POSE_DEFINITION = "definition";

    public static BakeProvenance model(String entityType, String part, String pose) {
        return new BakeProvenance(entityType, part, pose == null || pose.isBlank() ? POSE_DEFINITION : pose,
                TOOL_MODEL);
    }

    public static BakeProvenance collision(String entityType, String socket) {
        return new BakeProvenance(entityType, socket, POSE_DEFINITION, TOOL_COLLISION);
    }

    /**
     * Shape id for a bake, namespaced under {@code corpunk:baked} so a generated volume can never
     * silently stand in for a hand-authored one that a pack already refers to.
     */
    public String shapeId() {
        String entity = slug(entityType, "unknown");
        String limb = slug(part, "part");
        return "corpunk:baked/" + entity + "/" + limb;
    }

    private static String slug(String raw, String fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        StringBuilder sb = new StringBuilder(raw.length());
        for (char c : raw.trim().toLowerCase(Locale.ROOT).toCharArray()) {
            if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '.' || c == '_' || c == '-') sb.append(c);
            else if (c == ':' || c == '/') sb.append(c == ':' ? '_' : '/');
        }
        String out = sb.toString().replaceAll("_+", "_");
        return out.isBlank() ? fallback : out;
    }
}

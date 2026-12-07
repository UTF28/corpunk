package dev.utf28.corpunk.core.attr;

/**
 * How one datapack attribute of a limb maps onto a Forge attribute of the host.
 *
 * @param key       datapack key, e.g. {@code corpunk:mass}
 * @param forgeKey  host attribute id, e.g. {@code corpunk:limb_mass}; {@code null} means "flavour only"
 * @param scale     multiplied by the limb's stored value and by its vitality
 * @param operation 0 = add value, 1 = multiply total, 2 = multiply base (matches Forge's AttributeModifier.Operation)
 */
public record AttributeDef(String key, String forgeKey, double scale, int operation, double min, double max) {

    public static AttributeDef flavour(String key) {
        return new AttributeDef(key, null, 1.0, 0, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
    }

    public static AttributeDef toForge(String key, String forgeKey, double scale, int operation) {
        return new AttributeDef(key, forgeKey, scale, operation, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
    }

    public AttributeDef clamped(double min, double max) {
        return new AttributeDef(key, forgeKey, scale, operation, min, max);
    }

    public boolean contributes() {
        return forgeKey != null && Double.isFinite(scale) && scale != 0.0;
    }

    public double contribute(double limbValue, double vitality) {
        double raw = limbValue * scale * Math.max(0.0, vitality);
        return Math.max(min, Math.min(max, raw));
    }
}

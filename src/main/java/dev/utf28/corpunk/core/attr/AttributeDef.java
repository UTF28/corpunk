package dev.utf28.corpunk.core.attr;

/**
 * How one datapack attribute of a limb maps onto a Forge attribute of the host.
 *
 * <p>{@code operation} is the number {@code AttributeModifier.Operation.toValue()} prints on 1.20.1, kept
 * as an int so this package stays free of Minecraft: 0 adds to the running total, 1 multiplies the base,
 * 2 multiplies the total. The order matters - 1 and 2 are the two that a player can feel, and a slice
 * written with the wrong one is off by a factor of the whole attribute.
 *
 * @param key      datapack key, e.g. {@code corpunk:mass}
 * @param forgeKey host attribute id, e.g. {@code corpunk:limb_mass}; {@code null} means "flavour only"
 * @param scale    multiplied by the limb's stored value and by its vitality
 * @param operation one of {@link #ADD_VALUE}, {@link #MULTIPLY_BASE}, {@link #MULTIPLY_TOTAL}
 */
public record AttributeDef(String key, String forgeKey, double scale, int operation, double min, double max) {

    public static final int ADD_VALUE = 0;
    public static final int MULTIPLY_BASE = 1;
    public static final int MULTIPLY_TOTAL = 2;

    public static AttributeDef flavour(String key) {
        return new AttributeDef(key, null, 1.0, ADD_VALUE, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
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

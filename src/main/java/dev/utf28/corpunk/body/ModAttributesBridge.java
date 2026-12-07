package dev.utf28.corpunk.body;

import dev.utf28.corpunk.core.attr.AttributeBridge;
import dev.utf28.corpunk.core.attr.AttributeDef;
import dev.utf28.corpunk.registry.ModAttributes;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The one table that says what a limb's numbers do to a body. It is code rather than data on purpose:
 * a datapack that could change {@code mass -> limb_mass} into a multiplier would change what every other
 * pack's numbers mean, which is the kind of coupling a save cannot survive.
 *
 * <p>Each row is a slice of the same aggregate. The scales are 1.0 wherever the units already match, so a
 * limb whose {@code corpunk:mass} is 3.4 adds 3.4 kg at full vitality - and, because
 * {@link AttributeDef#contribute(double, double)} multiplies by vitality, the same limb at 50% vitality
 * adds 1.7. That single rule is what makes rotting limbs and severed nerves show up as numbers without a
 * decay system ever touching an attribute directly.
 *
 * <p>Two datapack keys have no host attribute in M1 and are declared as flavour rows:
 * {@code corpunk:vessel_caliber} waits for the circulatory system, {@code corpunk:grip} is the only source
 * of {@code corpunk:grip_strength} and no shipped anatomy emits it yet, so grip reads 0 until a pack
 * declares it. Flavour rows still reach tooltips, which is the reason they are listed at all.
 */
public final class ModAttributesBridge implements AttributeBridge {

    public static final ModAttributesBridge INSTANCE = new ModAttributesBridge();

    /** The datapack keys this bridge knows, sorted - used by datagen so every one has a lang row. */
    public static final List<String> KEYS = List.of("corpunk:grip", "corpunk:mana_conduit",
            "corpunk:mass", "corpunk:nerve_density", "corpunk:vessel_caliber");

    private static final Map<String, AttributeDef> DEFS = defs();

    private ModAttributesBridge() {
    }

    private static Map<String, AttributeDef> defs() {
        Map<String, AttributeDef> out = new LinkedHashMap<>();
        out.put("corpunk:mass", AttributeDef.toForge("corpunk:mass",
                ModAttributes.id(ModAttributes.LIMB_MASS), 1.0, AttributeDef.ADD_VALUE)
                .clamped(0.0, 4096.0));
        out.put("corpunk:grip", AttributeDef.toForge("corpunk:grip",
                ModAttributes.id(ModAttributes.GRIP_STRENGTH), 1.0, AttributeDef.ADD_VALUE)
                .clamped(-1024.0, 1024.0));
        out.put("corpunk:nerve_density", AttributeDef.toForge("corpunk:nerve_density",
                ModAttributes.id(ModAttributes.NERVE_CONDUCTIVITY), 1.0, AttributeDef.ADD_VALUE)
                .clamped(0.0, 1024.0));
        out.put("corpunk:mana_conduit", AttributeDef.toForge("corpunk:mana_conduit",
                ModAttributes.id(ModAttributes.MANA_CONDUIT), 1.0, AttributeDef.ADD_VALUE)
                .clamped(0.0, 1024.0));
        out.put("corpunk:vessel_caliber", AttributeDef.flavour("corpunk:vessel_caliber"));
        return Map.copyOf(out);
    }

    @Override
    public Map<String, AttributeDef> definitions() {
        return DEFS;
    }

    /**
     * An attribute a pack invented has no meaning here, and guessing one would apply the wrong unit. The
     * caller skips it; the value is still visible on the limb itself.
     */
    @Override
    public AttributeDef def(String key) {
        return key == null ? null : DEFS.get(key);
    }

    @Override
    public List<String> forgeKeys() {
        Set<String> keys = new TreeSet<>();
        for (AttributeDef def : DEFS.values()) {
            if (def.contributes()) keys.add(def.forgeKey());
        }
        return List.copyOf(keys);
    }
}

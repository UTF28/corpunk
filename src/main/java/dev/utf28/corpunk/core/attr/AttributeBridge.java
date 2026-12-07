package dev.utf28.corpunk.core.attr;

import java.util.Map;

/**
 * Lookup from datapack attribute keys to host attribute definitions. The bridge lives in
 * {@code core} so the packing and grafting math can run in tests without Minecraft on the
 * classpath; the Minecraft-backed implementation is {@code body/ModAttributesBridge}.
 */
public interface AttributeBridge {

    /** Definitions by datapack key, including flavour attributes with no host counterpart. */
    Map<String, AttributeDef> definitions();

    default AttributeDef def(String key) {
        return definitions().get(key);
    }

    /** Distinct host attribute ids this bridge can produce, sorted for stable iteration. */
    java.util.List<String> forgeKeys();
}

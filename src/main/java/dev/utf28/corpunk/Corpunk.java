package dev.utf28.corpunk;

import net.minecraftforge.fml.common.Mod;

/**
 * Mod entry point. Frozen after the M0-2 contract PR: the constructor body stays at
 * six lines or fewer and every new handler registers itself from its own package.
 */
@Mod(CP.MODID)
public final class Corpunk {

    public Corpunk() {
        CP.log().info("corpunk bootstrap (Minecraft 1.20.1 / Forge 47.x)");
    }
}

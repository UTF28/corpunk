package dev.utf28.corpunk;

import dev.utf28.corpunk.registry.ModAttributes;
import dev.utf28.corpunk.registry.ModItems;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Mod entry point. Frozen after the M0-2 contract PR: the constructor body stays at
 * six lines or fewer and every new handler registers itself from its own package.
 */
@Mod(CP.MODID)
public final class Corpunk {

    public Corpunk() {
        CP.log().info("corpunk bootstrap (Minecraft 1.20.1 / Forge 47.x)");
        // Deprecated-for-removal upstream, but 47.x is the loader this mod is pinned to; the bus only
        // ever arrives through here, so the one call site keeps the deprecation visible in one place.
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModItems.register(modBus);
        ModAttributes.register(modBus);
    }
}

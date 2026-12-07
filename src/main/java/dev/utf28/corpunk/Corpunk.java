package dev.utf28.corpunk;

import dev.utf28.corpunk.command.CorpunkProbeCommand;
import dev.utf28.corpunk.registry.ModAttributes;
import dev.utf28.corpunk.registry.ModCreativeTabs;
import dev.utf28.corpunk.registry.ModItems;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Mod entry point. Frozen after the M0-2 contract PR: the constructor body stays at
 * six lines or fewer and every new handler registers itself from its own package.
 *
 * <p><b>The no-arg signature is the verified one.</b> {@code FMLModContainer#constructMod} on 47.4.29
 * accepts a one-argument constructor taking the mod-loading context and otherwise falls back to a no-arg
 * ctor; the no-arg form is what the shipped jars have actually constructed with in game, so it stays, and
 * the bus is fetched once here rather than injected. The tutorial signature {@code (IEventBus modEventBus)}
 * is the one that does not resolve on this Forge version.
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
        ModCreativeTabs.register(modBus);
        CorpunkProbeCommand.register(MinecraftForge.EVENT_BUS);
    }
}

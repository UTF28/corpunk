package dev.utf28.corpunk;

import dev.utf28.corpunk.command.CorpunkProbeCommand;
import dev.utf28.corpunk.registry.ModRegistries;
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
 *
 * <p><b>Adding a registry does not belong here.</b> The six-line freeze outlives the freeze only if the
 * fan-out has somewhere else to go, so every {@code registry/ModXxx} is listed once in
 * {@link ModRegistries} and this constructor keeps its shape. Client wiring stays out entirely: a
 * {@code @Mod.EventBusSubscriber(value = Dist.CLIENT)} class registers itself, which a manual
 * {@code register} call could not promise.
 */
@Mod(CP.MODID)
public final class Corpunk {

    public Corpunk() {
        CP.log().info("corpunk bootstrap (Minecraft 1.20.1 / Forge 47.x)");
        // Deprecated-for-removal upstream, but 47.x is the loader this mod is pinned to; the bus only
        // ever arrives through here, so the one call site keeps the deprecation visible in one place.
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModRegistries.register(modBus);
        CorpunkProbeCommand.register(MinecraftForge.EVENT_BUS);
    }
}

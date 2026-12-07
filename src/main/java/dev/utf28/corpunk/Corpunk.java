package dev.utf28.corpunk;

import dev.utf28.corpunk.command.CorpunkCommands;
import dev.utf28.corpunk.command.CorpunkProbeCommand;
import dev.utf28.corpunk.data.shape.CorpunkShapeLoader;
import dev.utf28.corpunk.registry.CorpunkCreativeTabs;
import dev.utf28.corpunk.registry.CorpunkItems;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Mod entry point. Frozen after the M0-2 contract PR: the constructor body stays at
 * six lines or fewer and every new handler registers itself from its own package.
 *
 * <p>FML 47.4.29 injects {@code FMLJavaModLoadingContext}, <em>not</em> {@code IEventBus}:
 * {@code FMLModContainer#constructMod} does an exact {@code getDeclaredConstructor(context.getClass())}
 * and only falls back to a no-arg ctor, so the tutorial signature {@code (IEventBus modEventBus)}
 * would fail to construct the mod on this Forge version.
 */
@Mod(CP.MODID)
public final class Corpunk {

    public Corpunk(FMLJavaModLoadingContext context) {
        CP.log().info("corpunk bootstrap (Minecraft 1.20.1 / Forge 47.x)");
        CorpunkItems.register(context.getModEventBus());
        CorpunkCreativeTabs.register(context.getModEventBus());
        CorpunkShapeLoader.register(MinecraftForge.EVENT_BUS);
        CorpunkCommands.register(MinecraftForge.EVENT_BUS);
        CorpunkProbeCommand.register(MinecraftForge.EVENT_BUS);
    }
}

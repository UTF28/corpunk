package dev.utf28.corpunk.net;

import dev.utf28.corpunk.CP;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Registers the channel during common setup, from its own package.
 *
 * <p>The entry point is frozen at six lines and every handler registers itself from where it lives, which is
 * why this exists as a separate annotation-discovered class instead of a line in {@code Corpunk}. An
 * {@code @Mod.EventBusSubscriber(bus = Bus.MOD)} class is loader-dist-filtered and cannot be forgotten by the
 * person adding the next package.
 *
 * <p>Setup rather than the constructor because {@code NetworkRegistry} needs the network loader to be past its
 * own initialization; a channel built too early is a channel that never appears in the handshake.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class CorpunkChannelSetup {

    private CorpunkChannelSetup() {
    }

    @SubscribeEvent
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        CorpunkChannel.init();
    }
}

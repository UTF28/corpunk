package dev.utf28.corpunk.client;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.client.gui.VolumeScreen;
import dev.utf28.corpunk.registry.ModMenus;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * The client half of the menu registration.
 *
 * <p>{@code MenuScreens} is a client-only map: registering a screen constructor from common code would load
 * {@code net.minecraft.client} on a dedicated server and crash the JVM at startup, which is why this lives in a
 * {@code Dist.CLIENT} subscriber rather than next to {@code ModMenus}.
 *
 * <p>{@code enqueueWork} is not decoration. {@code MenuScreens.register} writes into a plain static map that the
 * render thread reads, and {@code FMLClientSetupEvent} runs on the loading thread - deferring the write to the
 * work queue is the supported way to keep that hand-off ordered.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientMenus {

    private ClientMenus() {
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> MenuScreens.register(ModMenus.SPECIMEN_BAG.get(), VolumeScreen::new));
    }
}

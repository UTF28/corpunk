package dev.utf28.corpunk.client;

import dev.utf28.corpunk.CP;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Empties the mirror when a connection begins.
 *
 * <p>The mirror used to be able to keep its contents forever: every packet was gated on a revision the server
 * only ever grew, so a re-login could not look stale. The volume half is now gated on the order the server
 * handed snapshots out in, and that order belongs to one server process - so a mirror carried across a world
 * exit would refuse every packet of the next world. Clearing here is what keeps the two sides in step.
 *
 * <p>Login rather than logout: a packet of the dying connection that lands after the mirror was wiped would
 * put the old watermark straight back, and the next world would then drop everything. Nothing can arrive from
 * a connection that has already been replaced, so the watermark cleared here cannot be repopulated by the
 * session it was cleared for.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ClientSession {

    private ClientSession() {
    }

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        ClientBodyMirror.reset();
    }
}

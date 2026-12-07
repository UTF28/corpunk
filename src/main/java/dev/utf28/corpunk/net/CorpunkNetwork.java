package dev.utf28.corpunk.net;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.body.S2CLimbState;
import dev.utf28.corpunk.net.CorpunkChannel;
import dev.utf28.corpunk.net.LimbStatePackets;
import dev.utf28.corpunk.net.S2CDataSync;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The moments a player's client is known to be empty-handed, and so needs a body document pushed to it.
 *
 * <p><b>Join, respawn, and a death-clone only.</b> {@code PlayerEvent.Clone} also fires when a player walks out
 * of the End, and pushing there is harmless but wasteful; the same {@code isWasDeath()} distinction that
 * {@code PlayerCorpseBridge} keys on keeps the two cases apart, because "you died" and "you changed dimension"
 * are different facts about the same event.
 *
 * <p><b>Why push at all when the capability exists.</b> Forge does not sync capabilities, and a client's player
 * object therefore has no body to read. The mirror in {@code client/} is what the surgery panel and the limb
 * preview will render from, and it only exists because something wrote to it here.
 *
 * <p>Trackers are covered by {@link LimbStatePackets#push}, which {@code /corpunk debug net sync} calls: an
 * entity that walks into range after its owner's document changed needs the same answer without waiting for a
 * relog.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CorpunkNetwork {

    private CorpunkNetwork() {
    }

    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        pushAll(event.getEntity());
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        pushAll(event.getEntity());
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (!event.isWasDeath()) return;
        pushAll(event.getEntity());
    }

    /** A fresh client needs the keys as much as the state: an attribute it cannot name is a silent zero. */
    private static void pushAll(net.minecraft.world.entity.Entity player) {
        if (player == null || player.level().isClientSide) return;
        if (!(player instanceof ServerPlayer serverPlayer)) return;
        if (!CorpunkChannel.isReady()) return;
        int revision = LimbStatePackets.answerSelf(serverPlayer);
        CorpunkChannel.sendToPlayer(S2CDataSync.ofServer(), serverPlayer);
        CP.log().debug("corpunk pushed a body document (revision {}) and its key lists to {}",
                revision, serverPlayer.getGameProfile().getName());
    }
}

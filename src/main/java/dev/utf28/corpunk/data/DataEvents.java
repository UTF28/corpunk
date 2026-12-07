package dev.utf28.corpunk.data;

import dev.utf28.corpunk.CP;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * Puts the corpunk JSON loaders on the server's reload list and reports what they rejected.
 *
 * <p>Server-side only, deliberately. {@code AddReloadListenerEvent} fires on the game bus during world
 * load and again on {@code /reload}; the client's {@code ResourceManager} is not touched, because the
 * shape and anatomy tables a client needs arrive through {@code S2CDataSync} (C4) from the authority that
 * just loaded them. Syncing files instead would let a client draw a limb the server cannot place.
 *
 * <p>Reporting happens on login, not at reload time, because a dedicated server reloads before anyone is
 * connected - and the person who needs to see {@code [CORPUNK-A0009]} is the one who just joined with a
 * half-written pack in {@code run/data/}.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DataEvents {

    /** Enough to prove which file is wrong without burying the join message. */
    private static final int CHAT_LIMIT = 8;

    private DataEvents() {
    }

    @SubscribeEvent
    public static void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new ShapeLoader());
        event.addListener(new AnatomyLoader());
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!CorpunkDataRegistry.hasIssues() || !player.hasPermissions(2)) return;
        List<ValidationIssue> errors = CorpunkDataRegistry.errors();
        if (errors.isEmpty()) return;
        player.sendSystemMessage(Component.literal("[corpunk] " + errors.size()
                + " data file(s) rejected this reload; the world still loads, the pack does not"));
        for (int i = 0; i < Math.min(CHAT_LIMIT, errors.size()); i++) {
            player.sendSystemMessage(Component.literal(errors.get(i).formatted()));
        }
        if (errors.size() > CHAT_LIMIT) {
            player.sendSystemMessage(Component.literal("[corpunk] ... " + (errors.size() - CHAT_LIMIT)
                    + " more, see /corpunk debug data"));
        }
    }
}

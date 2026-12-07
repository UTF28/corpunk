package dev.utf28.corpunk.corpse;

import dev.utf28.corpunk.CP;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * A player's own body, left where they died.
 *
 * <p>{@link PlayerEvent.Clone} is the only hook that fires exactly once per respawn <em>and</em> still has
 * the dead instance in hand: {@code getOriginal()} is the body that fell, {@code getEntity()} is the one
 * about to be sent to the world. Reading the position off the original is what puts the corpse at the grave
 * rather than at the bed.
 *
 * <p><b>{@code isWasDeath()} is the whole trick</b>, and the reason this is a separate class from
 * {@code CorpseEvents}. The clone event also fires when a player returns from the End through the exit
 * portal, because returning rebuilds the player the same way respawning does. A bridge that ignored the flag
 * leaves a body in the End every time someone beats the dragon and logs out properly - and in 1.20.1 the
 * accessor is spelled {@code isWasDeath()}; there is no {@code wasDeath()} and no {@code isOriginal()}.
 *
 * <p>No inventory moves into the corpse here. Whether a death keeps a player's items is the game's own
 * {@code keepInventory} decision, and a mod that quietly takes the difference turns a death into a loot loss
 * nobody agreed to. Limb harvesting from a body is a later row; this one only establishes that the body
 * exists and is filed.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PlayerCorpseBridge {

    private PlayerCorpseBridge() {
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (!event.isWasDeath()) return;
        Player fallen = event.getOriginal();
        Level level = fallen.level();
        if (!(level instanceof ServerLevel server)) return;
        CorpseEntity corpse = CorpseEvents.decideAndSpawn(server, fallen, fallen.getUUID());
        if (corpse != null) {
            CP.log().info("corpunk left a body for {} at {} in {}", fallen.getGameProfile().getName(),
                    corpse.blockPosition(), level.dimension().location());
        }
    }
}

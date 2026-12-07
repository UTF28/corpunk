package dev.utf28.corpunk.corpse;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.corpse.CorpsePolicy;
import dev.utf28.corpunk.registry.ModEntities;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The two rules that turn a death into a body: someone died, and something is now lying where they did.
 *
 * <p>Kept as handlers rather than calls from the damage code because corpunk must not have to win the fight
 * over who may die - a mod that only makes corpses for deaths it itself caused would miss every kill by a
 * player, by lava, or by another mod's bullet. {@link LivingDeathEvent} fires once, after the killing blow is
 * resolved and before drops, which is the only moment the victim's own {@code getBoundingBox()} and limb
 * state are still readable.
 *
 * <p>The {@link EntityJoinLevelEvent} half is the self-healing contract: a corpse that loads from disk
 * re-files its own row, so a ledger that was deleted, corrupted, or skipped because the server stopped
 * mid-death repairs itself without an operator noticing. It runs for a fresh spawn too, which is why
 * {@link #onLivingDeath} does not file the row itself - one writer per fact.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CorpseEvents {

    private CorpseEvents() {
    }

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();
        Level level = victim.level();
        if (level.isClientSide || !(level instanceof ServerLevel server)) return;
        // A player's body arrives through PlayerCorpseBridge instead: by the time a death is observable on
        // LivingDeathEvent the clone has already moved the inventory, and the corpse must be stamped before.
        if (victim instanceof Player) return;
        decideAndSpawn(server, victim, null);
    }

    /**
     * Shared by mob deaths and the player bridge so the policy, the log line and the spawn live in one place.
     *
     * <p>The recursion guard is a <b>type id</b>, not an {@code instanceof}: {@link CorpseEntity} extends
     * {@code Entity}, so it is not a {@code LivingEntity} and a cast from the event's entity would be a
     * provably-false test that javac rejects outright. That is the same fact from the other side - a body is
     * not alive, which is why it has no AI to tick - and the id check is what actually protects the case that
     * matters: an operator {@code /kill}ing a corpse must not file a fresh row for it.
     */
    static CorpseEntity decideAndSpawn(ServerLevel server, LivingEntity victim, java.util.UUID owner) {
        String typeId = CorpseEntity.typeId(victim);
        CorpsePolicy.Decision decision = CorpsePolicy.decide(typeId,
                ModEntities.CORPSE_ID.equals(typeId),
                victim instanceof Player player && player.isSpectator());
        if (!decision.leavesCorpse()) {
            CP.log().debug("corpunk left no body for {}: {}", typeId, decision.reason());
            return null;
        }
        CorpseEntity corpse = CorpseEntity.spawn(server, victim, decision.paramsKey(), owner);
        if (corpse != null) {
            CP.log().debug("corpunk filed a {} body for {} at {}", decision.reason(),
                    corpse.sourceTypeId(), corpse.blockPosition());
        }
        return corpse;
    }

    @SubscribeEvent
    public static void onJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide) return;
        if (event.getEntity() instanceof CorpseEntity corpse) corpse.rejoinLedger();
    }
}

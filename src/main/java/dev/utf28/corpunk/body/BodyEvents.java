package dev.utf28.corpunk.body;

import dev.utf28.corpunk.CP;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The lifecycle hooks that decide when a body's numbers are pushed onto its host.
 *
 * <p>All three exist because transient modifiers do not survive anything: they are absent from the saved NBT
 * by design, so any moment the entity is rebuilt - world load, dimension change, respawn, a client that just
 * started tracking it - is a moment the host reads as ungrafted unless something recomputes. Forgetting the
 * respawn hook is the classic version of this bug: the limbs are still there, the tooltip still shows them,
 * and the attribute is back to zero.
 *
 * <p>{@link PlayerEvent.Clone} copies the <em>body</em> and then recomputes the attributes rather than copying
 * modifiers. The two players do not share an {@code AttributeMap}, and the new one is built by vanilla before
 * this runs, so a copied modifier list would be both unreliable and unrecoverable - whereas recomputing from
 * limbs is the same function the server already trusts everywhere else.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BodyEvents {

    private BodyEvents() {
    }

    /**
     * A body entering a level, which covers load, spawn and dimension change. Server side only: the client's
     * mirror arrives with the entity's own attribute sync, and recomputing there would write modifiers a
     * server never authorised.
     */
    @SubscribeEvent
    public static void onJoinLevel(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof LivingEntity living)) return;
        GraftService.recompute(living);
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        Player original = event.getOriginal();
        Player revived = event.getEntity();
        if (revived.level().isClientSide()) return;
        ILimbBody source = BodyCaps.of(original);
        LimbBody target = BodyCaps.mutable(revived);
        if (source == null || target == null) return;
        if (event.isWasDeath()) {
            target.copyFrom(source);
        }
        // A dimension change needs no copy: same entity object, same body, but the map may have been rebuilt
        // underneath it, and recompute is idempotent, so both cases end at the same call.
        GraftService.recompute(revived, target);
    }

    /**
     * The instant a body's contents stop mattering. M1 leaves the limbs mounted so the corpse system in C3 can
     * harvest them; this only guarantees the host never keeps a modifier from a body that has just died.
     */
    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead.level().isClientSide()) return;
        GraftService.clear(dead);
    }
}

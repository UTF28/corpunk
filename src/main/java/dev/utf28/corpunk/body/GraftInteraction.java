package dev.utf28.corpunk.body;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.anatomy.AnatomyIndex;
import dev.utf28.corpunk.anatomy.EntityAnatomyProbe;
import dev.utf28.corpunk.anatomy.LimbInstanceFactory;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.item.LimbItem;
import dev.utf28.corpunk.net.LimbStatePackets;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * The survival half of grafting: a player holding a limb right-clicks a living thing and the limb goes on.
 *
 * <p>One transfer, in one order. The part the host loses - its own, or the limb that was there - is built
 * first, the mount is committed, and only then does the held item leave the hand and the old part go to the
 * operator. Doing it the other way round is how a refused mount loses both.
 *
 * <p>The socket is the one the player is looking at; aiming at nothing falls back to the socket the anatomy
 * declares for that limb. Whichever socket it is, {@link SocketFit} still has the last word on whether the
 * limb fits the space - a socket is a space, not an identity.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class GraftInteraction {

    private GraftInteraction() {
    }

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        Player player = event.getEntity();
        if (event.getLevel().isClientSide() || !(event.getTarget() instanceof LivingEntity target)) return;
        LimbInstance held = LimbItem.ofStack(event.getItemStack());
        if (held == null) return;
        // A limb in the hand is an intent to graft, so the interaction is ours even when the graft is refused:
        // a villager opening its trade window is not an answer to "why did this not fit".
        event.setCanceled(true);

        LimbBody body = BodyCaps.mutable(target);
        if (body == null || body.isReadOnly()) {
            say(player, "this build could not read " + target.getName().getString() + "'s limb body", false);
            return;
        }
        AnatomyIndex.Result anatomy = EntityAnatomyProbe.detect(target);
        AnatomySpec spec = anatomy.spec();
        BodySocket socket = aimed(player, target, spec);
        if (socket == null && spec != null) socket = spec.socketFor(held.limbId());
        if (socket == null || !body.sockets().contains(socket)) {
            say(player, "aim at a part of " + target.getName().getString() + " that can take "
                    + held.limbId().asString() + "; its sockets are " + names(body), false);
            return;
        }
        AnatomySpec.LimbSpec part = spec == null ? null : spec.bySocket(socket);
        if (!SocketFit.fits(part, held)) {
            say(player, held.limbId().asString() + " is " + SocketFit.describe(SocketFit.shapeOf(held))
                    + ", which does not fit socket " + socket.id() + " ("
                    + SocketFit.describe(SocketFit.spaceOf(part)) + ")", false);
            return;
        }

        List<ItemStack> handed = new ArrayList<>();
        if (body.isNative(socket) && part != null) {
            handed.add(LimbItem.stackFor(LimbInstanceFactory.from(part,
                    LimbInstanceFactory.originOf(target), target.level().getGameTime())));
        }
        MountResult result = body.install(held, socket);
        if (!result.mounted()) {
            say(player, body.anatomyId() + " refused to mount " + socket.id(), false);
            return;
        }
        if (result.displaced() != null) handed.add(LimbItem.stackFor(result.displaced()));
        // The hand is emptied first so the freed slot can take what came off.
        if (!player.getAbilities().instabuild) player.getItemInHand(event.getHand()).shrink(1);
        for (ItemStack stack : handed) {
            if (!player.getInventory().add(stack)) target.spawnAtLocation(stack);
        }
        GraftService.recompute(target, body);
        LimbStatePackets.push(target);
        say(player, "grafted " + held.limbId().asString() + " onto " + socket.id() + " of "
                + target.getName().getString()
                + (handed.isEmpty() ? "" : "; " + handed.size() + " part(s) came off and went to you"), true);
    }

    @Nullable
    private static BodySocket aimed(Player player, LivingEntity target, @Nullable AnatomySpec spec) {
        Vec3 eye = player.getEyePosition();
        Vec3 dir = player.getViewVector(1.0F);
        Vec3 feet = target.position();
        return SocketAim.pick(spec, eye.x - feet.x, eye.y - feet.y, eye.z - feet.z,
                dir.x, dir.y, dir.z, target.yBodyRot);
    }

    private static String names(LimbBody body) {
        List<String> out = new ArrayList<>();
        for (BodySocket socket : body.sockets()) out.add(socket.id());
        return out.isEmpty() ? "(none)" : String.join(", ", out);
    }

    private static void say(Player player, String text, boolean actionBar) {
        player.displayClientMessage(Component.literal(text), actionBar);
    }
}

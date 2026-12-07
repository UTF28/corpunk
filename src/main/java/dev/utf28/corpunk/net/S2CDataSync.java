package dev.utf28.corpunk.net;

import dev.utf28.corpunk.client.ClientBodyMirror;
import dev.utf28.corpunk.core.net.WireKind;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkDirection;

import java.util.List;
import java.util.function.Supplier;

/**
 * The string keys the two sides must agree on: attribute ids, limb ids, decay-curve keys.
 *
 * <p><b>Keys, never numeric registry ids.</b> A {@code ResourceLocation} maps to an int in a per-instance
 * registry, and the order depends on load order - so an id that means {@code corpunk:limb_mass} on the server
 * can mean something else, or nothing, on the client. The plan's risk table names this as low-probability and
 * fatal, and sending strings is the whole mitigation: a key is stable, loggable, and comparable against the
 * receiver's own registry without an id translation step that can be wrong.
 *
 * <p><b>What a mismatch does is log, not throw.</b> Extra limbs from a datapack on one side only mean the other
 * side cannot name them; gameplay keeps working on the subset both know. The count exists so {@code /corpunk
 * debug net} can answer "are these two installs actually in agreement" without a repro.
 */
public record S2CDataSync(List<String> attributeIds, List<String> limbIds, List<String> curveKeys) {

    static void encode(S2CDataSync message, FriendlyByteBuf buf) {
        WireIo.writeKeys(buf, message.attributeIds);
        WireIo.writeKeys(buf, message.limbIds);
        WireIo.writeKeys(buf, message.curveKeys);
    }

    static S2CDataSync decode(FriendlyByteBuf buf) {
        CorpunkChannel.counted();
        try {
            List<String> attributes = WireIo.readKeys(buf);
            List<String> limbs = WireIo.readKeys(buf);
            List<String> curves = WireIo.readKeys(buf);
            if (attributes == null || limbs == null || curves == null) return null;
            return new S2CDataSync(attributes, limbs, curves);
        } catch (Throwable t) {
            WireIo.dropped(WireKind.S2C_DATA_SYNC, t);
            return null;
        }
    }

    static void handle(S2CDataSync message, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.setPacketHandled(true);
        if (context.getDirection() != NetworkDirection.PLAY_TO_CLIENT) return;
        if (message == null) return;
        context.enqueueWork(() -> ClientBodyMirror.applyKeys(message));
    }

    /**
     * The keys this server actually registered, read back out of the registries rather than from a hard-coded
     * list - a list maintained by hand is a list that drifts. The curve half is only the built-in default for
     * now: the keys a pack declares become visible when the loader keeps them, and sending a partial set is
     * honest as long as the receiver treats a missing key as "unknown", which it must anyway.
     */
    public static S2CDataSync ofServer() {
        return new S2CDataSync(mine(net.minecraftforge.registries.ForgeRegistries.ATTRIBUTES.getKeys()),
                mine(net.minecraftforge.registries.ForgeRegistries.ITEMS.getKeys()),
                List.of(dev.utf28.corpunk.core.corpse.DecayCurves.DEFAULT));
    }

    private static List<String> mine(java.util.Set<net.minecraft.resources.ResourceLocation> keys) {
        return keys.stream().filter(id -> dev.utf28.corpunk.CP.MODID.equals(id.getNamespace()))
                .map(Object::toString).sorted().limit(WireIo.MAX_LIST).toList();
    }
}

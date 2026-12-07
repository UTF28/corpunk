package dev.utf28.corpunk.net;

import dev.utf28.corpunk.core.net.RevisionGuard;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkDirection;

import java.util.function.Supplier;

/**
 * "My mirror is at revision {@code seenRevision} (-1 when I have none) - send me the whole thing."
 *
 * <p>The only C2S intent that exists before the volume menu does, and the reason the acceptance test for C4 can
 * be run with two clients and no GUI: a request is what a client makes when it suspects it is out of date, so
 * the round trip proves the channel, the direction filter and the revision rule all work together.
 *
 * <p>{@link #handle} answers <em>only</em> when the revision the client names is not the server's current one.
 * Answering a request that is already satisfied is how a client that retries on timeout turns into a snapshot
 * storm, and the client cannot tell "the server ignored me" from "I was already right" - so the server decides.
 */
public record C2SRequestSnapshot(int seenRevision) {

    static void encode(C2SRequestSnapshot message, FriendlyByteBuf buf) {
        buf.writeVarInt(Math.max(RevisionGuard.UNSEEN, message.seenRevision));
    }

    /**
     * @return the request, or {@code null} for a revision below the sentinel: an impossible number means the
     *         peer is speaking a different layout, and dropping is safer than adopting its meaning.
     */
    static C2SRequestSnapshot decode(FriendlyByteBuf buf) {
        int seen = buf.readVarInt();
        return seen < RevisionGuard.UNSEEN ? null : new C2SRequestSnapshot(seen);
    }

    static void handle(C2SRequestSnapshot message, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.setPacketHandled(true);
        if (context.getDirection() != NetworkDirection.PLAY_TO_SERVER) return;
        context.enqueueWork(() -> {
            net.minecraft.server.level.ServerPlayer player = context.getSender();
            if (player == null) return;
            CorpunkChannel.counted();
            LimbStatePackets.answer(player, message.seenRevision());
        });
    }
}

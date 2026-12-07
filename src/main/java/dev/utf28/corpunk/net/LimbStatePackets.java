package dev.utf28.corpunk.net;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.body.BodyCaps;
import dev.utf28.corpunk.body.LimbBody;
import dev.utf28.corpunk.body.S2CLimbState;
import dev.utf28.corpunk.client.ClientBodyMirror;
import dev.utf28.corpunk.core.net.WireKind;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkDirection;

import javax.annotation.Nullable;
import java.util.List;
import java.util.function.Supplier;

/**
 * The wire side of {@link S2CLimbState}: encoding, decoding, applying, and the two server entry points that
 * push a body.
 *
 * <p>The payload class stays in {@code body/} and this file stays in {@code net/} on purpose. {@code S2CLimbState}
 * is a document - it already owns its NBT layout, its version pin and its own tests - and giving it a
 * {@code NetworkEvent.Context} would mean the thing the save format describes can also decide policy. Wrapping
 * it here instead keeps {@code toNbt()} as the single wire format, which is what the byte-stability assertions
 * in {@code S2CLimbStateTest} were written to protect.
 */
public final class LimbStatePackets {

    private LimbStatePackets() {
    }

    static void encode(S2CLimbState state, FriendlyByteBuf buf) {
        buf.writeNbt(state == null ? null : state.toNbt());
    }

    /**
     * A body this build cannot read arrives as {@code null} and the message is dropped. That is the promise
     * {@code S2CLimbState.fromNbt} makes - "the network handler must drop the message, never apply a half-read
     * mirror" - and honouring it here is what stops a malformed packet from reaching the surgery panel with a
     * limb list that is only partly parsed.
     */
    @Nullable
    static S2CLimbState decode(FriendlyByteBuf buf) {
        CorpunkChannel.counted();
        try {
            return S2CLimbState.fromNbt(WireIo.readBody(buf));
        } catch (Throwable t) {
            WireIo.dropped(WireKind.S2C_LIMB_STATE, t);
            return null;
        }
    }

    static void handle(S2CLimbState state, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.setPacketHandled(true);
        if (context.getDirection() != NetworkDirection.PLAY_TO_CLIENT) return;
        if (state == null || !state.isSupported()) return;
        // Client-only class behind enqueueWork: a dedicated server never resolves this reference.
        context.enqueueWork(() -> ClientBodyMirror.applyBody(state));
    }

    /**
     * Push {@code host}'s body to everyone tracking it. Called on join and by {@code /corpunk debug net sync};
     * deliberately not called from an attribute or tick path, because a body that nobody asked about still costs
     * a full document per send.
     *
     * @return the revision that went out, or -1 when there was nothing to send
     */
    public static int push(Entity host) {
        S2CLimbState state = stateOf(host);
        if (state == null) return -1;
        CorpunkChannel.sendToTrackers(state, host);
        return state.revision();
    }

    /**
     * Answer a client's snapshot request, but only when it is not already current: a client that re-asks while
     * the server has not changed must not produce a second copy of the same document.
     */
    static void answer(ServerPlayer viewer, int seenRevision) {
        S2CLimbState state = stateOf(viewer);
        if (state == null) {
            // No body to describe is still an answer: the client needs to stop asking.
            CorpunkChannel.sendToPlayer(new S2CDataSync(List.of(), List.of(), List.of()), viewer);
            return;
        }
        if (state.revision() == seenRevision) return;
        CorpunkChannel.sendToPlayer(state, viewer);
    }

    /**
     * Push a player's own body to that player - the login path, where there is nobody else tracking them yet
     * and {@link #push} would be a wider send than anything needs.
     */
    public static int answerSelf(ServerPlayer viewer) {
        S2CLimbState state = stateOf(viewer);
        if (state == null) return -1;
        CorpunkChannel.sendToPlayer(state, viewer);
        return state.revision();
    }

    /**
     * @return the document for a host that has limbs, or {@code null} for a bare entity. An empty body is not
     *         worth a packet: nearly every entity on a server has one, and sending it would put a body document
     *         in flight for every spawn.
     */
    @Nullable
    public static S2CLimbState stateOf(Entity host) {
        if (host == null || host.level().isClientSide) return null;
        LimbBody body = BodyCaps.mutable(host);
        if (body == null) return null;
        S2CLimbState state = S2CLimbState.of(body);
        if (state.entries().isEmpty() && state.revision() == 0) return null;
        CP.log().debug("corpunk prepared a limb document for {} revision {} ({} entr{})",
                host.getUUID(), state.revision(), state.entries().size(),
                state.entries().size() == 1 ? "y" : "ies");
        return state;
    }
}

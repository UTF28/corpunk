package dev.utf28.corpunk.net;

import dev.utf28.corpunk.client.ClientBodyMirror;
import dev.utf28.corpunk.core.net.WireKind;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkDirection;

import javax.annotation.Nullable;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * A whole {@code corpunk_volume} document plus the revision it was taken at, and the host it belongs to.
 *
 * <p>M1 sends full snapshots rather than diffs: {@code GridOps.diff} exists but an incremental protocol needs a
 * client that can be trusted to have applied the last patch, and the failure mode of getting that wrong is a
 * grid the player paints into and the server refuses. The snapshot is the authority, and {@link #sequence()} is
 * what makes an out-of-order one harmless.
 *
 * <p>The tag travels as-is because {@code VolumeNbt} already pins its own field names and version; re-encoding
 * the grid into primitive fields would put a second claim on the same layout, and the two would drift the first
 * time someone adds a field to the save format and forgets the packet.
 *
 * <p><b>Two numbers, two questions.</b> {@link #revision()} is the grid the document was taken at and is what an
 * edit names as the state it was computed against; {@link #sequence()} is the order the server handed this
 * snapshot out in and is the only thing the client may judge staleness by. A revision orders documents of one
 * grid and nothing else, so a second bag edited less often than the first would look older than it is.
 */
public record S2CVolumeSnapshot(@Nullable UUID hostId, int revision, int sequence,
                                @Nullable CompoundTag volume) {

    static void encode(S2CVolumeSnapshot message, FriendlyByteBuf buf) {
        buf.writeBoolean(message.hostId != null);
        if (message.hostId != null) buf.writeUUID(message.hostId);
        buf.writeVarInt(Math.max(0, message.revision));
        buf.writeVarInt(Math.max(0, message.sequence));
        buf.writeNbt(message.volume);
    }

    /**
     * @return the snapshot, or {@code null} when the peer sent a document over the size ceiling. The count is
     *         not validated beyond that: an oversized volume is a protocol violation, and dropping it is the
     *         same answer as a corrupt one.
     */
    @Nullable
    static S2CVolumeSnapshot decode(FriendlyByteBuf buf) {
        CorpunkChannel.counted();
        try {
            boolean hasHost = buf.readBoolean();
            UUID host = hasHost ? buf.readUUID() : null;
            int revision = WireIo.readRevision(buf);
            int sequence = WireIo.readRevision(buf);
            if (revision < 0 || !buf.isReadable()) return null;
            CompoundTag tag = WireIo.readBody(buf);
            return new S2CVolumeSnapshot(host, revision, sequence, tag);
        } catch (Throwable t) {
            WireIo.dropped(WireKind.S2C_VOLUME_SNAPSHOT, t);
            return null;
        }
    }

    static void handle(S2CVolumeSnapshot message, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.setPacketHandled(true);
        if (context.getDirection() != NetworkDirection.PLAY_TO_CLIENT) return;
        if (message == null) return;
        context.enqueueWork(() -> ClientBodyMirror.applyVolume(message));
    }
}

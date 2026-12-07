package dev.utf28.corpunk.net;

import dev.utf28.corpunk.client.ClientBodyMirror;
import dev.utf28.corpunk.core.net.RevisionGuard;
import dev.utf28.corpunk.core.net.WireKind;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkDirection;

import java.util.function.Supplier;

/**
 * "The intent you sent was refused" - with the {@code Nxxxx} code the server already had, the thing it was
 * about, and the revision the server is actually at.
 *
 * <p><b>Codes travel as strings, not ints.</b> The validation codes already exist as {@code N0001}-style
 * literals in {@code core/body/SocketOccupancy} and in the data-format doc, and they are printed in reports the
 * player pastes to a developer. Mapping them to a second numeric enum for the wire would mean a new code needs
 * two edits, and forgetting the second one silently turns a specific refusal into an unrelated message.
 *
 * <p><b>The revision rides along so a refusal can repair the mirror.</b> A refusal almost always means the
 * client thought something was free that the server had already filled - i.e. the client is behind. Reporting
 * the server's revision here is what lets {@link #handle} request a snapshot instead of waiting for the player
 * to notice the grid disagrees.
 */
public record S2CVolumeError(String code, String subject, int serverRevision) {

    static void encode(S2CVolumeError message, FriendlyByteBuf buf) {
        WireIo.writeKey(buf, message.code);
        WireIo.writeKey(buf, message.subject);
        buf.writeVarInt(Math.max(0, message.serverRevision));
    }

    static S2CVolumeError decode(FriendlyByteBuf buf) {
        CorpunkChannel.counted();
        try {
            String code = WireIo.readKey(buf);
            String subject = WireIo.readKey(buf);
            int revision = WireIo.readRevision(buf);
            if (code == null || subject == null || revision < 0) return null;
            return new S2CVolumeError(code, subject, revision);
        } catch (Throwable t) {
            WireIo.dropped(WireKind.S2C_VOLUME_ERROR, t);
            return null;
        }
    }

    static void handle(S2CVolumeError message, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.setPacketHandled(true);
        if (context.getDirection() != NetworkDirection.PLAY_TO_CLIENT) return;
        if (message == null || message.code.isBlank()) return;
        context.enqueueWork(() -> {
            ClientBodyMirror.applyError(message);
            // A refusal means the mirror is probably behind; ask rather than let the player discover it.
            CorpunkChannel.sendToServer(new C2SRequestSnapshot(RevisionGuard.UNSEEN));
        });
    }
}

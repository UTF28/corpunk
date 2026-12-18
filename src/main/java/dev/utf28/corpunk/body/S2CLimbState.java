package dev.utf28.corpunk.body;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.body.BodySnapshot;
import dev.utf28.corpunk.core.body.SocketOccupancy;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.util.LimbNbt;
import dev.utf28.corpunk.util.NbtJsonBridge;
import net.minecraft.nbt.CompoundTag;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One host's limb body in the form that crosses the wire: the {@code corpunk_body} document, plus the host
 * uuid and the version that produced it. The socket list and the audit list travel with it, not derived from
 * the limbs - which is what lets the client rebuild the exact set the server credited, ghosts included.
 *
 * <p>It carries limbs, not numbers. The client re-derives attribute totals with the same {@link BodySnapshot}
 * the server used, which is possible precisely because {@code core} has no Minecraft in it. Sending sums as
 * well would put two authorities on one fact and make a bridge-table change a wire-format change too.
 *
 * <p>{@link #FORMAT} is pinned to {@code CP.BODY_FORMAT_VERSION}, and {@link #toNbt()} writes it into the
 * saved layout's own {@code V} field rather than adding a second version number: the sync document <em>is</em>
 * the saved document plus {@code H}, so a format change to one is a change to the other and cannot be
 * half-applied. C4 wraps {@link #toNbt()} in the {@code SimpleChannel} message instead of inventing a second
 * encoding, so the byte stability the tests pin here is the packet's stability too.
 */
public record S2CLimbState(byte format, UUID hostId, int revision, String anatomyId, List<String> sockets,
                           List<String> auditIds, List<Entry> entries, List<String> missing) {

    public static final byte FORMAT = (byte) CP.BODY_FORMAT_VERSION;

    /** The host id rides inside the document: a client has no entity object, and routing by "whose capability
     *  was this sent to" breaks when an entity is added and removed between send and apply. */
    public static final String F_HOST = "H";

    /** The schema of the sync document: the saved layout plus {@code H}, since the client mirrors both halves. */
    public static final NbtJsonBridge.Schema SCHEMA = NbtJsonBridge.Schema.generic()
            .fields(NbtJsonBridge.Kind.INT, BodyNbt.F_VERSION, BodyNbt.F_REVISION)
            .field(F_HOST, NbtJsonBridge.Kind.STRING)
            .field(BodyNbt.F_ANATOMY, NbtJsonBridge.Kind.STRING)
            .field(BodyNbt.F_SOCKETS, NbtJsonBridge.Kind.LIST)
            .field(BodyNbt.F_LIMBS, NbtJsonBridge.Kind.LIST)
            .field(BodyNbt.F_MOD_IDS, NbtJsonBridge.Kind.LIST)
            .field(BodyNbt.F_MISSING, NbtJsonBridge.Kind.LIST)
            .elements(LimbNbt.SCHEMA.field(BodyNbt.F_SOCKET, NbtJsonBridge.Kind.STRING));

    /**
     * A limb and where it hangs. {@code socket} is empty for a ghost - a limb the server could not mount but
     * still shows - so the client's panel and its numbers describe the same pile of meat.
     */
    public record Entry(String socket, LimbInstance limb) {
    }

    public S2CLimbState {
        sockets = sockets == null ? List.of() : List.copyOf(sockets);
        auditIds = auditIds == null ? List.of() : List.copyOf(auditIds);
        entries = entries == null ? List.of() : List.copyOf(entries);
        missing = missing == null ? List.of() : List.copyOf(missing);
    }

    public static S2CLimbState of(LimbBody body) {
        if (body == null) throw new IllegalArgumentException("no body to sync");
        SocketOccupancy occupancy = body.occupancy();
        return new S2CLimbState(FORMAT, body.hostId(), body.revision(), body.anatomyId(),
                socketIds(occupancy), body.auditIds(), entriesOf(occupancy), missingIds(occupancy));
    }

    /**
     * The declared socket list, sent rather than derived from the entries: a body with an empty socket has to
     * look the same on both sides or the surgery panel offers fewer slots than the host has, and the point of
     * {@code sockets} is to be the answer to "what could go here".
     */
    private static List<String> socketIds(SocketOccupancy occupancy) {
        List<String> out = new ArrayList<>();
        for (BodySocket socket : occupancy.declared()) out.add(socket.id());
        return out;
    }

    /** Sockets whose own part is gone, so a client does not paint the host's original limb there. */
    private static List<String> missingIds(SocketOccupancy occupancy) {
        List<String> out = new ArrayList<>();
        for (BodySocket socket : occupancy.missing()) out.add(socket.id());
        return out;
    }

    private static List<Entry> entriesOf(SocketOccupancy occupancy) {
        List<Entry> out = new ArrayList<>();
        for (BodySocket socket : occupancy.declared()) {
            LimbInstance limb = occupancy.at(socket);
            if (limb != null) out.add(new Entry(socket.id(), limb));
        }
        for (LimbInstance ghost : occupancy.rejected()) {
            out.add(new Entry("", ghost));
        }
        return out;
    }

    /** Ordered exactly as {@link #fromNbt} will read it back: socket order, then ghosts. */
    public CompoundTag toNbt() {
        CompoundTag tag = BodyNbt.writeDocument(occupancy(), anatomyId, revision, auditIds, new CompoundTag());
        // The record's own version wins on the way out: forwarding a document this build only partly
        // understands must not relabel it as the one this build produces.
        tag.putInt(BodyNbt.F_VERSION, format & 0xFF);
        tag.putString(F_HOST, hostId == null ? "" : hostId.toString());
        return tag;
    }

    /**
     * @return the state, or {@code null} when the tag carries no body. A structurally broken body throws
     *         {@link BodyNbt.BodyDataException}: the network handler must drop the message, never apply a
     *         half-read mirror, and never let a malformed packet reach gameplay code.
     */
    @Nullable
    public static S2CLimbState fromNbt(@Nullable CompoundTag tag) {
        if (tag == null || !tag.contains(BodyNbt.F_LIMBS)) return null;
        String rawHost = tag.contains(F_HOST) ? NbtJsonBridge.reqString(tag, F_HOST, "/" + BodyNbt.KEY) : "";
        BodyNbt.Parsed parsed = BodyNbt.readSync(tag);
        if (parsed == null) return null;
        SocketOccupancy occupancy = parsed.occupancy();
        return new S2CLimbState((byte) parsed.version(),
                isUuid(rawHost) ? UUID.fromString(rawHost.trim()) : null,
                parsed.revision(), parsed.anatomyId(), socketIds(occupancy), occupancy.taggedIds(),
                entriesOf(occupancy), missingIds(occupancy));
    }

    /** A receiver on a layout it does not know must ignore the message rather than misread every field. */
    public boolean isSupported() {
        return format == FORMAT;
    }

    /** The receiving side's derived view; identical to the server's because both run {@code core}. */
    public BodySnapshot snapshot() {
        return BodySnapshot.from(occupancy(), ModAttributesBridge.INSTANCE, revision);
    }

    /**
     * The occupancy a receiver rebuilds, audit list included: {@link #snapshot()} on this side must equal the
     * server's, or the preview panel disagrees with the numbers the host really has.
     */
    public SocketOccupancy occupancy() {
        SocketOccupancy.Builder builder = SocketOccupancy.builder(declaredSockets())
                .withTaggedIds(auditIds);
        for (Entry entry : entries) builder.offer(entry.socket(), entry.limb());
        for (String socket : missing) builder.markMissing(socket);
        return builder.build();
    }

    /** Socket order is the order the server declared them in, empty slots included. */
    public List<BodySocket> declaredSockets() {
        List<BodySocket> out = new ArrayList<>();
        for (String socket : sockets) {
            if (socket != null && !socket.isBlank()) out.add(BodySocket.of(socket));
        }
        return out;
    }

    @Nullable
    public LimbInstance limbAt(BodySocket socket) {
        for (Entry entry : entries) {
            if (socket != null && entry.socket().equals(socket.id())) return entry.limb();
        }
        return null;
    }

    public List<LimbInstance> limbs() {
        List<LimbInstance> out = new ArrayList<>(entries.size());
        for (Entry entry : entries) out.add(entry.limb());
        return out;
    }

    private static boolean isUuid(String raw) {
        if (raw == null || raw.isBlank()) return false;
        try {
            UUID.fromString(raw.trim());
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}

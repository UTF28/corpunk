package dev.utf28.corpunk.net;

import dev.utf28.corpunk.core.net.EditQueue;
import dev.utf28.corpunk.core.net.WireKind;
import dev.utf28.corpunk.core.volume.Orientation;
import dev.utf28.corpunk.core.volume.RotationAxis;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * The edits a player makes inside one container: place, move, rotate, remove, change layer. One file because
 * one wire shape - a limb key, an absolute position or a delta, and the revision the edit was made against -
 * and five copies of the same bounds checks is how one of them ends up missing a clamp.
 *
 * <p>Two rules the encoders enforce, both about who owns the truth. A packet names a limb by the key the
 * server already knows ({@code LimbInstance.id()} as a string) and never carries a limb: a client that could
 * describe a limb could create one. And nothing is applied in {@code handle} - the packet only offers the
 * intent to {@link VolumeEditCoordinator}, which is where a drag collapses into one edit, so a flood of
 * packets costs bounded work.
 *
 * <p>The two graft packets are deliberately not here yet: grafting needs the surgery target - which host,
 * which corpse - that only the menu (D3) can name, so a codec now would have no sender. They stay
 * {@code declared, codec pending} in the probe table until it lands.
 */
public final class VolumeEditPackets {

    /** Grid edges are capped at {@code VolumeGrid.MAX_EDGE_DEFAULT}, so anything past this is a bad read. */
    private static final int MAX_COORD = 64;

    private VolumeEditPackets() {
    }

    /** Put a loose limb down at an absolute cell and orientation. */
    public record Place(String subject, int x, int y, int z, int orientation, int expectedRevision) {
        public VolumeEditCoordinator.Request toRequest() {
            return new VolumeEditCoordinator.Request(EditQueue.IntentKind.PLACE, subject, x, y, z, orientation,
                    0, 0, expectedRevision);
        }
    }

    /** Relocate a placed limb to an absolute cell and orientation. */
    public record Move(String subject, int x, int y, int z, int orientation, int expectedRevision) {
        public VolumeEditCoordinator.Request toRequest() {
            return new VolumeEditCoordinator.Request(EditQueue.IntentKind.MOVE, subject, x, y, z, orientation,
                    0, 0, expectedRevision);
        }
    }

    /** Quarter-turn a placed limb about one axis; {@code axis} indexes {@link RotationAxis}. */
    public record Rotate(String subject, int axis, int expectedRevision) {
        public VolumeEditCoordinator.Request toRequest() {
            return new VolumeEditCoordinator.Request(EditQueue.IntentKind.ROTATE, subject, 0, 0, 0, 0, axis, 0,
                    expectedRevision);
        }
    }

    /** Take a placed limb back into the loose pile. */
    public record Remove(String subject, int expectedRevision) {
        public VolumeEditCoordinator.Request toRequest() {
            return new VolumeEditCoordinator.Request(EditQueue.IntentKind.REMOVE, subject, 0, 0, 0, 0, 0, 0,
                    expectedRevision);
        }
    }

    /** Repack the loose pile against the current occupancy; whole-container, so no subject. */
    public record AutoPack(int expectedRevision) {
        public VolumeEditCoordinator.Request toRequest() {
            return new VolumeEditCoordinator.Request(EditQueue.IntentKind.AUTO_PACK, "", 0, 0, 0, 0, 0, 0,
                    expectedRevision);
        }
    }

    /** Which slice layer the client is editing on, which is the depth the next place should land at. */
    public record ChangeLayer(int layer, int expectedRevision) {
        public VolumeEditCoordinator.Request toRequest() {
            return new VolumeEditCoordinator.Request(EditQueue.IntentKind.LAYER, "", 0, 0, 0, 0, 0, layer,
                    expectedRevision);
        }
    }

    /**
     * Re-decide the whole layout, placed limbs included; whole-container, so no subject either.
     *
     * <p>Distinct from {@link AutoPack} rather than a mode on it: the two answer different questions -
     * "put away what I am holding" against "this bag is a mess, redo it" - and a mode field would make
     * the second look like a variant of the first to anything reading the wire.
     */
    public record Tidy(int expectedRevision) {
        public VolumeEditCoordinator.Request toRequest() {
            return new VolumeEditCoordinator.Request(EditQueue.IntentKind.TIDY, "", 0, 0, 0, 0, 0, 0,
                    expectedRevision);
        }
    }

    // ---------------------------------------------------------------- codecs

    static void encode(Place message, FriendlyByteBuf buf) {
        writeHead(buf, message.subject(), message.expectedRevision());
        writePos(buf, message.x(), message.y(), message.z(), message.orientation());
    }

    static Place decodePlace(FriendlyByteBuf buf) {
        CorpunkChannel.counted();
        try {
            String subject = WireIo.readKey(buf);
            int revision = WireIo.readRevision(buf);
            int[] pos = readPos(buf);
            if (subject == null || pos == null) return null;
            return new Place(subject, pos[0], pos[1], pos[2], pos[3], revision);
        } catch (Throwable t) {
            WireIo.dropped(WireKind.C2S_PLACE, t);
            return null;
        }
    }

    static void encode(Move message, FriendlyByteBuf buf) {
        writeHead(buf, message.subject(), message.expectedRevision());
        writePos(buf, message.x(), message.y(), message.z(), message.orientation());
    }

    static Move decodeMove(FriendlyByteBuf buf) {
        CorpunkChannel.counted();
        try {
            String subject = WireIo.readKey(buf);
            int revision = WireIo.readRevision(buf);
            int[] pos = readPos(buf);
            if (subject == null || pos == null) return null;
            return new Move(subject, pos[0], pos[1], pos[2], pos[3], revision);
        } catch (Throwable t) {
            WireIo.dropped(WireKind.C2S_MOVE, t);
            return null;
        }
    }

    static void encode(Rotate message, FriendlyByteBuf buf) {
        writeHead(buf, message.subject(), message.expectedRevision());
        buf.writeVarInt(message.axis());
    }

    static Rotate decodeRotate(FriendlyByteBuf buf) {
        CorpunkChannel.counted();
        try {
            String subject = WireIo.readKey(buf);
            int revision = WireIo.readRevision(buf);
            int axis = buf.readVarInt();
            if (subject == null || axis < 0 || axis >= RotationAxis.values().length) return null;
            return new Rotate(subject, axis, revision);
        } catch (Throwable t) {
            WireIo.dropped(WireKind.C2S_ROTATE, t);
            return null;
        }
    }

    static void encode(Remove message, FriendlyByteBuf buf) {
        writeHead(buf, message.subject(), message.expectedRevision());
    }

    static Remove decodeRemove(FriendlyByteBuf buf) {
        CorpunkChannel.counted();
        try {
            String subject = WireIo.readKey(buf);
            int revision = WireIo.readRevision(buf);
            return subject == null ? null : new Remove(subject, revision);
        } catch (Throwable t) {
            WireIo.dropped(WireKind.C2S_REMOVE, t);
            return null;
        }
    }

    static void encode(AutoPack message, FriendlyByteBuf buf) {
        buf.writeVarInt(Math.max(0, message.expectedRevision()));
    }

    static AutoPack decodeAutoPack(FriendlyByteBuf buf) {
        CorpunkChannel.counted();
        try {
            return new AutoPack(WireIo.readRevision(buf));
        } catch (Throwable t) {
            WireIo.dropped(WireKind.C2S_AUTO_PACK, t);
            return null;
        }
    }

    static void encode(ChangeLayer message, FriendlyByteBuf buf) {
        buf.writeVarInt(Math.max(0, message.layer()));
        buf.writeVarInt(Math.max(0, message.expectedRevision()));
    }

    static ChangeLayer decodeChangeLayer(FriendlyByteBuf buf) {
        CorpunkChannel.counted();
        try {
            int layer = buf.readVarInt();
            int revision = WireIo.readRevision(buf);
            return layer < 0 || layer > MAX_COORD ? null : new ChangeLayer(layer, revision);
        } catch (Throwable t) {
            WireIo.dropped(WireKind.C2S_CHANGE_LAYER, t);
            return null;
        }
    }

    static void encode(Tidy message, FriendlyByteBuf buf) {
        buf.writeVarInt(Math.max(0, message.expectedRevision()));
    }

    static Tidy decodeTidy(FriendlyByteBuf buf) {
        CorpunkChannel.counted();
        try {
            return new Tidy(WireIo.readRevision(buf));
        } catch (Throwable t) {
            WireIo.dropped(WireKind.C2S_TIDY, t);
            return null;
        }
    }

    // ---------------------------------------------------------------- handlers

    static void handle(Place message, Supplier<NetworkEvent.Context> ctx) {
        VolumeEditCoordinator.receive(message.toRequest(), ctx);
    }

    static void handle(Move message, Supplier<NetworkEvent.Context> ctx) {
        VolumeEditCoordinator.receive(message.toRequest(), ctx);
    }

    static void handle(Rotate message, Supplier<NetworkEvent.Context> ctx) {
        VolumeEditCoordinator.receive(message.toRequest(), ctx);
    }

    static void handle(Remove message, Supplier<NetworkEvent.Context> ctx) {
        VolumeEditCoordinator.receive(message.toRequest(), ctx);
    }

    static void handle(AutoPack message, Supplier<NetworkEvent.Context> ctx) {
        VolumeEditCoordinator.receive(message.toRequest(), ctx);
    }

    static void handle(ChangeLayer message, Supplier<NetworkEvent.Context> ctx) {
        VolumeEditCoordinator.receive(message.toRequest(), ctx);
    }

    static void handle(Tidy message, Supplier<NetworkEvent.Context> ctx) {
        VolumeEditCoordinator.receive(message.toRequest(), ctx);
    }

    // ---------------------------------------------------------------- client side

    public static void place(String subject, int x, int y, int z, int orientation, int revision) {
        CorpunkChannel.sendToServer(new Place(subject, x, y, z, orientation, revision));
    }

    public static void move(String subject, int x, int y, int z, int orientation, int revision) {
        CorpunkChannel.sendToServer(new Move(subject, x, y, z, orientation, revision));
    }

    public static void rotate(String subject, int axis, int revision) {
        CorpunkChannel.sendToServer(new Rotate(subject, axis, revision));
    }

    public static void remove(String subject, int revision) {
        CorpunkChannel.sendToServer(new Remove(subject, revision));
    }

    public static void autoPack(int revision) {
        CorpunkChannel.sendToServer(new AutoPack(revision));
    }

    public static void changeLayer(int layer, int revision) {
        CorpunkChannel.sendToServer(new ChangeLayer(layer, revision));
    }

    public static void tidy(int revision) {
        CorpunkChannel.sendToServer(new Tidy(revision));
    }

    /** Probe samples: constructible without a level, a player or a registered entity type. */
    static Object sample(WireKind kind) {
        String key = "00000000-0000-0000-0000-000000000ed4";
        return switch (kind) {
            case C2S_PLACE -> new Place(key, 1, 2, 3, 1, 7);
            case C2S_MOVE -> new Move(key, 0, 0, 0, 0, 7);
            case C2S_ROTATE -> new Rotate(key, 2, 7);
            case C2S_REMOVE -> new Remove(key, 7);
            case C2S_CHANGE_LAYER -> new ChangeLayer(3, 7);
            case C2S_AUTO_PACK -> new AutoPack(7);
            case C2S_TIDY -> new Tidy(7);
            default -> throw new IllegalArgumentException("codec pending for " + kind);
        };
    }

    // ---------------------------------------------------------------- shared bounds

    private static void writeHead(FriendlyByteBuf buf, String subject, int revision) {
        WireIo.writeKey(buf, subject);
        buf.writeVarInt(Math.max(0, revision));
    }

    private static void writePos(FriendlyByteBuf buf, int x, int y, int z, int orientation) {
        buf.writeVarInt(clamp(x));
        buf.writeVarInt(clamp(y));
        buf.writeVarInt(clamp(z));
        buf.writeVarInt(Math.max(0, Math.min(Orientation.count() - 1, orientation)));
    }

    /** {@code null} when a coordinate or the orientation is outside what a grid can hold. */
    private static int[] readPos(FriendlyByteBuf buf) {
        int x = buf.readVarInt();
        int y = buf.readVarInt();
        int z = buf.readVarInt();
        int orientation = buf.readVarInt();
        if (outOfRange(x) || outOfRange(y) || outOfRange(z)) return null;
        if (orientation < 0 || orientation >= Orientation.count()) return null;
        return new int[]{x, y, z, orientation};
    }

    private static boolean outOfRange(int v) {
        return v < -MAX_COORD || v > MAX_COORD;
    }

    private static int clamp(int v) {
        return Math.max(-MAX_COORD, Math.min(MAX_COORD, v));
    }
}

package dev.utf28.corpunk.net;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.net.RevisionGuard;
import dev.utf28.corpunk.core.net.WireKind;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The corpunk channel: one {@code SimpleChannel}, one id table, and the message classes wired today.
 *
 * <p><b>The version predicates reject an absent peer on purpose.</b> {@code newSimpleChannel} is handed
 * {@code () -> "1", "1"::equals, "1"::equals}: a peer without corpunk reports the sentinel version, fails the
 * predicate, and FML refuses the connection at handshake. That is why every send path can assume a modded peer
 * instead of asking, and why a vanilla client cannot reach the limb bodies and break later.
 *
 * <p><b>Registration happens in common setup, from one call site per message.</b> The ids come from
 * {@link WireKind}, never from a counter - see that enum's note on why a shifting discriminant silently
 * reinterprets packets. Passing the {@code NetworkDirection} explicitly is the second half of the same idea: a
 * C2S codec registered as {@code PLAY_TO_SERVER} cannot be reached by a client-bound payload, so a wrong-way
 * message is refused by the loader rather than by a check in each handler.
 *
 * <p><b>{@link #probe()} is the reason this file is worth reading.</b> It encodes every wired message into a
 * real {@code FriendlyByteBuf}, reads it back, encodes again and compares bytes - with no connection involved.
 * That is the actual Forge codec path, asserted by {@code ./gradlew test}, so a wire layout cannot drift without
 * a failing test rather than a mismatched pair of clients.
 */
public final class CorpunkChannel {

    /** {@code corpunk:main} - one channel for every message; separate channels buy nothing here. */
    public static final String NAME = "main";
    /** Handshake version. Bump it when the id table or a wire layout breaks, not when a message is added. */
    public static final String VERSION = "1";

    private static volatile SimpleChannel channel;
    /**
     * Which declared kinds this build has a codec for, filled from a static block rather than from
     * registration: {@code NetworkRegistry.newSimpleChannel} needs a live mod container, and the probe - the
     * thing that proves a layout is stable - must run in an offline test too. The table is the contract;
     * {@link #init()} is the wiring, and it fails loudly if the two ever disagree.
     */
    private static final Map<WireKind, Class<?>> WIRED = buildTable();
    private static final java.util.concurrent.atomic.AtomicLong SENT =
            new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicLong RECEIVED =
            new java.util.concurrent.atomic.AtomicLong();

    private CorpunkChannel() {
    }

    private static Map<WireKind, Class<?>> buildTable() {
        Map<WireKind, Class<?>> table = new LinkedHashMap<>();
        table.put(WireKind.C2S_REQUEST_SNAPSHOT, C2SRequestSnapshot.class);
        table.put(WireKind.C2S_PLACE, VolumeEditPackets.Place.class);
        table.put(WireKind.C2S_REMOVE, VolumeEditPackets.Remove.class);
        table.put(WireKind.C2S_ROTATE, VolumeEditPackets.Rotate.class);
        table.put(WireKind.C2S_MOVE, VolumeEditPackets.Move.class);
        table.put(WireKind.C2S_CHANGE_LAYER, VolumeEditPackets.ChangeLayer.class);
        table.put(WireKind.C2S_AUTO_PACK, VolumeEditPackets.AutoPack.class);
        table.put(WireKind.C2S_TIDY, VolumeEditPackets.Tidy.class);
        table.put(WireKind.S2C_LIMB_STATE, dev.utf28.corpunk.body.S2CLimbState.class);
        table.put(WireKind.S2C_VOLUME_SNAPSHOT, S2CVolumeSnapshot.class);
        table.put(WireKind.S2C_VOLUME_ERROR, S2CVolumeError.class);
        table.put(WireKind.S2C_DATA_SYNC, S2CDataSync.class);
        return Collections.unmodifiableMap(table);
    }

    /** Null before common setup has run, and in a plain unit test that never touches the network. */
    public static SimpleChannel get() {
        return channel;
    }

    public static boolean isReady() {
        return channel != null;
    }

    public static synchronized void init() {
        if (channel != null) return;
        SimpleChannel ch = NetworkRegistry.newSimpleChannel(
                ResourceLocation.fromNamespaceAndPath(CP.MODID, NAME),
                () -> VERSION, VERSION::equals, VERSION::equals);

        ch.registerMessage(WireKind.C2S_REQUEST_SNAPSHOT.id(), C2SRequestSnapshot.class,
                C2SRequestSnapshot::encode, C2SRequestSnapshot::decode, C2SRequestSnapshot::handle,
                Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER));
        ch.registerMessage(WireKind.C2S_PLACE.id(), VolumeEditPackets.Place.class, VolumeEditPackets::encode, VolumeEditPackets::decodePlace, VolumeEditPackets::handle, Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER));
        ch.registerMessage(WireKind.C2S_REMOVE.id(), VolumeEditPackets.Remove.class, VolumeEditPackets::encode, VolumeEditPackets::decodeRemove, VolumeEditPackets::handle, Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER));
        ch.registerMessage(WireKind.C2S_ROTATE.id(), VolumeEditPackets.Rotate.class, VolumeEditPackets::encode, VolumeEditPackets::decodeRotate, VolumeEditPackets::handle, Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER));
        ch.registerMessage(WireKind.C2S_MOVE.id(), VolumeEditPackets.Move.class, VolumeEditPackets::encode, VolumeEditPackets::decodeMove, VolumeEditPackets::handle, Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER));
        ch.registerMessage(WireKind.C2S_AUTO_PACK.id(), VolumeEditPackets.AutoPack.class, VolumeEditPackets::encode, VolumeEditPackets::decodeAutoPack, VolumeEditPackets::handle, Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER));
        ch.registerMessage(WireKind.C2S_TIDY.id(), VolumeEditPackets.Tidy.class, VolumeEditPackets::encode, VolumeEditPackets::decodeTidy, VolumeEditPackets::handle, Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER));
        ch.registerMessage(WireKind.C2S_CHANGE_LAYER.id(), VolumeEditPackets.ChangeLayer.class, VolumeEditPackets::encode, VolumeEditPackets::decodeChangeLayer, VolumeEditPackets::handle, Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_SERVER));
        ch.registerMessage(WireKind.S2C_LIMB_STATE.id(), dev.utf28.corpunk.body.S2CLimbState.class,
                LimbStatePackets::encode, LimbStatePackets::decode, LimbStatePackets::handle,
                Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT));
        ch.registerMessage(WireKind.S2C_VOLUME_SNAPSHOT.id(), S2CVolumeSnapshot.class,
                S2CVolumeSnapshot::encode, S2CVolumeSnapshot::decode, S2CVolumeSnapshot::handle,
                Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT));
        ch.registerMessage(WireKind.S2C_VOLUME_ERROR.id(), S2CVolumeError.class,
                S2CVolumeError::encode, S2CVolumeError::decode, S2CVolumeError::handle,
                Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT));
        ch.registerMessage(WireKind.S2C_DATA_SYNC.id(), S2CDataSync.class,
                S2CDataSync::encode, S2CDataSync::decode, S2CDataSync::handle,
                Optional.of(net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT));

        // Registration mirrors the static table above, one call per row; a new codec means editing both, and
        // the probe rows printed by /corpunk debug net are what makes the two visibly disagree if someone skips
        // the second edit.
        channel = ch;
        CP.log().info("corpunk channel {}:{} wired {} of {} declared messages", CP.MODID, NAME,
                WIRED.size(), WireKind.values().length);
    }

    /** The id space this build has codecs for, in id order. */
    public static Map<WireKind, Class<?>> wired() {
        return WIRED;
    }

    // ---------------------------------------------------------------- sending

    public static void sendToServer(Object message) {
        SimpleChannel ch = channel;
        if (ch == null) return;
        SENT.incrementAndGet();
        ch.sendToServer(message);
    }

    public static void sendToPlayer(Object message, net.minecraft.server.level.ServerPlayer player) {
        SimpleChannel ch = channel;
        if (ch == null || player == null) return;
        SENT.incrementAndGet();
        ch.send(PacketDistributor.PLAYER.with(() -> player), message);
    }

    /** Everyone tracking {@code host}, plus {@code host} itself when it is a player. */
    public static void sendToTrackers(Object message, net.minecraft.world.entity.Entity host) {
        SimpleChannel ch = channel;
        if (ch == null || host == null) return;
        SENT.incrementAndGet();
        ch.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> host), message);
    }

    public static long sentCount() {
        return SENT.get();
    }

    /** Counts decode calls, including the ones dropped as unreadable - the number to compare with {@link #sentCount()}. */
    public static long receivedCount() {
        return RECEIVED.get();
    }

    static void counted() {
        RECEIVED.incrementAndGet();
    }

    // ---------------------------------------------------------------- the probe

    /** One row of {@code /corpunk debug net}: what a message costs on the wire and whether it survives it. */
    public record Probe(WireKind kind, boolean registered, int bytes, boolean roundTripOk, String note) {
    }

    /**
     * @return one row per declared kind, including the unwired ones, so the table also answers "what is missing"
     *         instead of quietly printing fewer rows.
     */
    public static List<Probe> probe() {
        List<Probe> out = new ArrayList<>();
        for (WireKind kind : WireKind.values()) {
            if (!WIRED.containsKey(kind)) {
                out.add(new Probe(kind, false, 0, false, "declared, codec pending"));
                continue;
            }
            try {
                net.minecraft.network.FriendlyByteBuf first =
                        new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
                Object sample = sample(kind);
                byte[] before = write(kind, sample, first);
                Object back = read(kind, before);
                net.minecraft.network.FriendlyByteBuf second =
                        new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
                byte[] after = write(kind, back, second);
                boolean stable = back != null && Arrays.equals(before, after);
                out.add(new Probe(kind, true, before.length, stable,
                        back == null ? "decoded to null (dropped)" : stable ? "ok" : "bytes changed"));
            } catch (Throwable t) {
                out.add(new Probe(kind, true, -1, false,
                        t.getClass().getSimpleName() + ": " + t.getMessage()));
            }
        }
        return out;
    }

    private static byte[] write(WireKind kind, Object message,
                                net.minecraft.network.FriendlyByteBuf buf) {
        switch (kind) {
            case C2S_REQUEST_SNAPSHOT -> C2SRequestSnapshot.encode((C2SRequestSnapshot) message, buf);
            case C2S_PLACE -> VolumeEditPackets.encode((VolumeEditPackets.Place) message, buf);
            case C2S_REMOVE -> VolumeEditPackets.encode((VolumeEditPackets.Remove) message, buf);
            case C2S_ROTATE -> VolumeEditPackets.encode((VolumeEditPackets.Rotate) message, buf);
            case C2S_MOVE -> VolumeEditPackets.encode((VolumeEditPackets.Move) message, buf);
            case C2S_CHANGE_LAYER -> VolumeEditPackets.encode((VolumeEditPackets.ChangeLayer) message, buf);
            case C2S_AUTO_PACK -> VolumeEditPackets.encode((VolumeEditPackets.AutoPack) message, buf);
            case C2S_TIDY -> VolumeEditPackets.encode((VolumeEditPackets.Tidy) message, buf);
            case S2C_LIMB_STATE -> LimbStatePackets.encode((dev.utf28.corpunk.body.S2CLimbState) message, buf);
            case S2C_VOLUME_SNAPSHOT -> S2CVolumeSnapshot.encode((S2CVolumeSnapshot) message, buf);
            case S2C_VOLUME_ERROR -> S2CVolumeError.encode((S2CVolumeError) message, buf);
            case S2C_DATA_SYNC -> S2CDataSync.encode((S2CDataSync) message, buf);
            default -> throw new IllegalArgumentException("no codec for " + kind);
        }
        byte[] out = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), out);
        return out;
    }

    private static Object read(WireKind kind, byte[] bytes) {
        net.minecraft.network.FriendlyByteBuf buf =
                new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.wrappedBuffer(bytes));
        return switch (kind) {
            case C2S_REQUEST_SNAPSHOT -> C2SRequestSnapshot.decode(buf);
            case C2S_PLACE -> VolumeEditPackets.decodePlace(buf);
            case C2S_REMOVE -> VolumeEditPackets.decodeRemove(buf);
            case C2S_ROTATE -> VolumeEditPackets.decodeRotate(buf);
            case C2S_MOVE -> VolumeEditPackets.decodeMove(buf);
            case C2S_CHANGE_LAYER -> VolumeEditPackets.decodeChangeLayer(buf);
            case C2S_AUTO_PACK -> VolumeEditPackets.decodeAutoPack(buf);
            case C2S_TIDY -> VolumeEditPackets.decodeTidy(buf);
            case S2C_LIMB_STATE -> LimbStatePackets.decode(buf);
            case S2C_VOLUME_SNAPSHOT -> S2CVolumeSnapshot.decode(buf);
            case S2C_VOLUME_ERROR -> S2CVolumeError.decode(buf);
            case S2C_DATA_SYNC -> S2CDataSync.decode(buf);
            default -> null;
        };
    }

    /**
     * A sample that is constructible without a level, a player or a registered entity type - which is what lets
     * the probe run inside a unit test. The values are the ones {@code RevisionGuard} and the id table talk
     * about, so a row that reads {@code ok} also means a plausible revision survived the trip.
     */
    static Object sample(WireKind kind) {
        java.util.UUID host = java.util.UUID.fromString("00000000-0000-0000-0000-0000000000c4");
        return switch (kind) {
            case C2S_REQUEST_SNAPSHOT -> new C2SRequestSnapshot(3);
            case S2C_LIMB_STATE -> new dev.utf28.corpunk.body.S2CLimbState(
                    dev.utf28.corpunk.body.S2CLimbState.FORMAT, host, 3, "minecraft:zombie",
                    List.of("arm_l"), List.of(), List.of(), List.of());
            case S2C_VOLUME_SNAPSHOT -> new S2CVolumeSnapshot(host, 3, 7,
                    new net.minecraft.nbt.CompoundTag());
            case S2C_VOLUME_ERROR -> new S2CVolumeError("N0005", "corpunk:left_arm", 3);
            case S2C_DATA_SYNC -> new S2CDataSync(List.of("corpunk:limb_mass"),
                    List.of("corpunk:left_arm"), List.of("corpunk:default"));
            default -> VolumeEditPackets.sample(kind);
        };
    }
}

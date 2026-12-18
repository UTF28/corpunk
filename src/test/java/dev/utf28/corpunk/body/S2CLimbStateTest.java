package dev.utf28.corpunk.body;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.body.BodySnapshot;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.registry.ModAttributes;
import dev.utf28.corpunk.util.LimbNbt;
import dev.utf28.corpunk.util.NbtAssert;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 一条同步消息的全部承诺：客户端拿到的镜像和服务端存的是同一份文档，因此
 * "另一台客户端也看得到这条手臂"不需要第二套编码。
 *
 * <p>{@link #theSyncDocumentIsTheSavedDocumentPlusTheHostId()} 是这组用例的核心：它把
 * {@code S2CLimbState.toNbt()} 和 {@code BodyNbt.write()} 按字节比对（只差 {@code H}），所以以后谁改了
 * 一侧的字段而没改另一侧，这里就会红——而不是等到某个客户端显示了一具服务端没有的身体。
 */
class S2CLimbStateTest {

    private static final UUID HOST = UUID.fromString("00000000-0000-0000-0000-0000000000c4");

    private static LimbInstance limb(String path, double mass, double vitality) {
        UUID id = LimbInstance.deterministicId("sync", List.of(path));
        return new LimbInstance(id, LimbId.parse("corpunk:" + path), "corpunk:" + path + "_shape",
                LimbAttributes.of(Map.of("corpunk:mass", mass)), vitality, Origin.unknown(), 7L,
                Set.of("corpunk:limb"));
    }

    private static LimbInstance arm() {
        return limb("arm_left", 3.4, 1.0);
    }

    private static LimbInstance head() {
        return limb("skull", 5.0, 0.5);
    }

    private static LimbBody body(BodySocket... sockets) {
        return LimbBody.fresh(HOST, "corpunk:human", List.of(sockets));
    }

    @Test
    void theSyncDocumentIsTheSavedDocumentPlusTheHostId() {
        LimbBody body = body(BodySocket.HEAD, BodySocket.ARM_L);
        body.install(head(), BodySocket.HEAD);
        body.install(arm(), BodySocket.ARM_L);

        CompoundTag wire = S2CLimbState.of(body).toNbt();
        CompoundTag saved = BodyNbt.write(body);
        assertEquals(HOST.toString(), wire.getString(S2CLimbState.F_HOST));
        wire.remove(S2CLimbState.F_HOST);
        NbtAssert.assertBytesIdentical(saved, wire,
                "a client that mirrors the save must be handed the save, not a sibling of it");
    }

    /** Datagen, logs and the packet all print this document; two writes of one state are one byte string. */
    @Test
    void theSameStateAlwaysWritesTheSameBytes() {
        LimbBody body = body(BodySocket.HEAD, BodySocket.ARM_L, BodySocket.ARM_R);
        body.install(head(), BodySocket.HEAD);
        body.install(arm(), BodySocket.ARM_L);
        S2CLimbState state = S2CLimbState.of(body);

        NbtAssert.assertBytesIdentical(state.toNbt(), S2CLimbState.of(body).toNbt(),
                "an unchanged body must not look like an edit to anything downstream");
    }

    @Test
    void aStateSurvivesTheWireWithItsRevisionSocketsAndAuditList() {
        LimbBody body = body(BodySocket.HEAD, BodySocket.ARM_L, BodySocket.TORSO);
        body.install(head(), BodySocket.HEAD);
        body.install(arm(), BodySocket.ARM_L);
        S2CLimbState sent = S2CLimbState.of(body);

        S2CLimbState received = S2CLimbState.fromNbt(sent.toNbt());

        assertNotNull(received);
        assertTrue(received.isSupported());
        assertEquals(HOST, received.hostId());
        assertEquals(sent.revision(), received.revision());
        assertEquals(sent.anatomyId(), received.anatomyId());
        assertEquals(sent.sockets(), received.sockets());
        assertEquals(sent.auditIds(), received.auditIds());
        assertEquals(sent.entries(), received.entries());
        assertEquals(List.of(head(), arm()), received.limbs(), "socket order, not map order");
    }

    /** The empty socket is what the surgery panel offers a player, so it cannot be inferred from the limbs. */
    @Test
    void anEmptySocketStillReachesTheClientAsASlot() {
        S2CLimbState received = S2CLimbState.fromNbt(
                S2CLimbState.of(body(BodySocket.ARM_L, BodySocket.ARM_R)).toNbt());

        assertNotNull(received);
        assertEquals(List.of("arm_l", "arm_r"), received.sockets());
        assertEquals(List.of(BodySocket.ARM_L, BodySocket.ARM_R), received.declaredSockets());
        assertNull(received.limbAt(BodySocket.ARM_R));
        assertEquals(0, received.entries().size());
    }

    /** A client has to tell an untouched socket from an operated one, or it paints a limb that is gone. */
    @Test
    void aSocketThatLostItsOwnPartCrossesTheWire() {
        LimbBody body = body(BodySocket.HEAD, BodySocket.ARM_L);
        body.removeNative(BodySocket.ARM_L);
        S2CLimbState sent = S2CLimbState.of(body);

        S2CLimbState received = S2CLimbState.fromNbt(sent.toNbt());

        assertNotNull(received);
        assertEquals(List.of("arm_l"), received.missing());
        assertTrue(received.occupancy().isMissing(BodySocket.ARM_L));
        assertTrue(received.occupancy().isNative(BodySocket.HEAD));
    }

    /**
     * A limb the host is credited for but cannot mount still has to cross the wire: the client's numbers are
     * derived from exactly this list, so dropping the ghost makes the preview disagree with the host.
     */
    @Test
    void aCreditedGhostCrossesTheWireAndKeepsTheNumbersIdentical() {
        LimbInstance stray = limb("stray_leg", 8.0, 1.0);
        LimbBody body = bodyWithGhost(BodySocket.ARM_L, arm(), stray);
        assertEquals(List.of(arm(), stray), body.graftLimbs(), "the fixture itself must hold a ghost");

        S2CLimbState received = S2CLimbState.fromNbt(S2CLimbState.of(body).toNbt());

        assertNotNull(received);
        assertEquals(List.of("arm_l"), received.sockets(), "the ghost owns no slot");
        assertEquals(List.of(stray.id().toString()), received.auditIds());
        assertEquals("", received.entries().get(1).socket());
        assertEquals(List.of(arm(), stray), received.limbs());

        BodySnapshot server = body.snapshot();
        BodySnapshot client = received.snapshot();
        assertEquals(server.sums(), client.sums(), "the client re-derives, so it must derive the same thing");
        assertEquals(server.graftedIds(), client.graftedIds());
        assertEquals(11.4, client.sum(ModAttributes.id(ModAttributes.LIMB_MASS)), 1e-9, "3.4 + 8.0");
    }

    @Test
    void aTagFromANewerLayoutIsDroppedRatherThanHalfDecoded() {
        CompoundTag wire = S2CLimbState.of(body(BodySocket.ARM_L)).toNbt();
        wire.putInt(BodyNbt.F_VERSION, CP.BODY_FORMAT_VERSION + 1);

        assertThrows(BodyNbt.BodyDataException.class, () -> S2CLimbState.fromNbt(wire),
                "a message this build cannot fully read has no safe partial interpretation");
    }

    /** {@link #isSupported()} is the receiver's guard for a state it built from a foreign format. */
    @Test
    void aForeignFormatIsStillReadableButNeverApplied() {
        S2CLimbState future = new S2CLimbState((byte) (S2CLimbState.FORMAT + 1), HOST, 1,
                "corpunk:human", List.of("arm_l"), List.of(), List.of(), List.of());

        assertFalse(future.isSupported());
        assertEquals(1, future.revision(), "the guard is a separate question from the parse");
    }

    @Test
    void aTagWithoutABodyIsNotAMessage() {
        assertNull(S2CLimbState.fromNbt(null));
        assertNull(S2CLimbState.fromNbt(new CompoundTag()));

        CompoundTag hostless = S2CLimbState.of(body(BodySocket.ARM_L)).toNbt();
        hostless.remove(S2CLimbState.F_HOST);
        S2CLimbState received = S2CLimbState.fromNbt(hostless);
        assertNotNull(received);
        assertNull(received.hostId(), "no uuid means no owner to route to, not a crash");

        hostless.putString(S2CLimbState.F_HOST, "not-a-uuid");
        assertNull(S2CLimbState.fromNbt(hostless).hostId(), "and a mistyped one is the same answer");
    }

    /**
     * {@code LimbBody} has no "add a ghost" mutator on purpose - a ghost is what a save remembers and the
     * anatomy no longer declares - so the fixture goes through the load path rather than inventing an API.
     */
    private static LimbBody bodyWithGhost(BodySocket declared, LimbInstance mounted, LimbInstance stray) {
        LimbBody body = LimbBody.fresh(HOST, "corpunk:human", List.of(declared));
        body.install(mounted, declared);
        CompoundTag stored = BodyNbt.write(body);
        ListTag limbs = stored.getList(BodyNbt.F_LIMBS, Tag.TAG_COMPOUND);
        CompoundTag entry = LimbNbt.toNbt(stray);
        entry.putString(BodyNbt.F_SOCKET, "");
        limbs.add(entry);
        stored.put(BodyNbt.F_MOD_IDS, ids(stray));
        stored.putInt(BodyNbt.F_REVISION, body.revision() + 1);
        CompoundTag root = new CompoundTag();
        root.put(BodyNbt.KEY, stored);
        return LimbBody.load(HOST, "corpunk:human", List.of(declared), root);
    }

    private static ListTag ids(LimbInstance... limbs) {
        ListTag out = new ListTag();
        for (LimbInstance limb : limbs) out.add(StringTag.valueOf(limb.id().toString()));
        return out;
    }
}

package dev.utf28.corpunk.net;

import dev.utf28.corpunk.body.S2CLimbState;
import dev.utf28.corpunk.core.net.RevisionGuard;
import dev.utf28.corpunk.core.net.EditQueue;
import dev.utf28.corpunk.core.net.WireKind;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The packet layouts, exercised through a real {@code FriendlyByteBuf} - no connection, no game, but the same
 * read and write methods the channel calls. This is what keeps "the wire format is stable" a checked claim
 * rather than a promise that only a two-client test can break.
 */
class CorpunkWireCodecTest {

    private static final UUID HOST = UUID.fromString("00000000-0000-0000-0000-0000000000c4");

    private static FriendlyByteBuf buffer() {
        return new FriendlyByteBuf(Unpooled.buffer());
    }

    private static S2CLimbState sampleBody(int revision) {
        return new S2CLimbState(S2CLimbState.FORMAT, HOST, revision, "minecraft:zombie",
                List.of("arm_l"), List.of(), List.of(), List.of());
    }

    @Test
    void aSnapshotRequestSurvivesTheTrip() {
        FriendlyByteBuf buf = buffer();
        C2SRequestSnapshot.encode(new C2SRequestSnapshot(12), buf);
        C2SRequestSnapshot back = C2SRequestSnapshot.decode(buf);
        assertNotNull(back);
        assertEquals(12, back.seenRevision());
    }

    @Test
    void theUnseenSentinelTravelsAsItself() {
        FriendlyByteBuf buf = buffer();
        C2SRequestSnapshot.encode(new C2SRequestSnapshot(RevisionGuard.UNSEEN), buf);
        assertEquals(RevisionGuard.UNSEEN, C2SRequestSnapshot.decode(buf).seenRevision());
    }

    /** Below the sentinel is not a revision any client can legitimately mean, so it is not a request either. */
    @Test
    void anImpossibleRevisionIsNotTrusted() {
        FriendlyByteBuf buf = buffer();
        buf.writeVarInt(-9);
        assertNull(C2SRequestSnapshot.decode(buf));
    }

    @Test
    void aLimbStateCarriesItsOwnDocumentUnchanged() {
        S2CLimbState state = sampleBody(3);
        FriendlyByteBuf buf = buffer();
        LimbStatePackets.encode(state, buf);
        S2CLimbState back = LimbStatePackets.decode(buf);
        assertNotNull(back, "the document has to be readable or the mirror never fills");
        assertEquals(HOST, back.hostId());
        assertEquals(3, back.revision());
        assertEquals("minecraft:zombie", back.anatomyId());
        assertEquals(List.of("arm_l"), back.sockets());
        assertEquals(state.toNbt(), back.toNbt(), "encode-decode-encode must be byte-stable");
    }

    /** An absent document is "nothing to say", not a crash: {@code null} means drop, and drop must be quiet. */
    @Test
    void anEmptyLimbDocumentDecodesToNullRatherThanThrowing() {
        FriendlyByteBuf buf = buffer();
        buf.writeNbt(null);
        assertNull(LimbStatePackets.decode(buf));
    }

    @Test
    void aVolumeSnapshotToleratesNoHostAndNoTag() {
        FriendlyByteBuf buf = buffer();
        S2CVolumeSnapshot.encode(new S2CVolumeSnapshot(null, 0, 0, null), buf);
        S2CVolumeSnapshot back = S2CVolumeSnapshot.decode(buf);
        assertNotNull(back);
        assertNull(back.hostId());
        assertNull(back.volume());
        assertEquals(0, back.revision());
        assertEquals(0, back.sequence());
    }

    @Test
    void aVolumeSnapshotCarriesItsTag() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("V", 1);
        tag.putIntArray("Occ", new int[]{1, 2, 4});
        FriendlyByteBuf buf = buffer();
        S2CVolumeSnapshot.encode(new S2CVolumeSnapshot(HOST, 5, 9, tag), buf);
        S2CVolumeSnapshot back = S2CVolumeSnapshot.decode(buf);
        assertNotNull(back);
        assertEquals(HOST, back.hostId());
        assertEquals(5, back.revision());
        assertEquals(9, back.sequence(), "the hand-out order travels beside the grid revision, not inside it");
        assertEquals(tag, back.volume());
    }

    @Test
    void anErrorCodeRoundTripsAndIsClippedRatherThanFatalOnTheWriteSide() {
        String longCode = "X".repeat(WireIo.MAX_KEY + 64);
        FriendlyByteBuf buf = buffer();
        S2CVolumeError.encode(new S2CVolumeError(longCode, "", 4), buf);
        S2CVolumeError back = S2CVolumeError.decode(buf);
        assertNotNull(back, "a datapack-sized surprise must not end a session");
        assertEquals(WireIo.MAX_KEY, back.code().length());
        assertEquals(4, back.serverRevision());
    }

    /** A field over the cap that arrives on the wire is a protocol violation, and a violation is dropped. */
    @Test
    void anOverlongFieldOnTheWireIsRejectedNotRead() {
        FriendlyByteBuf buf = buffer();
        buf.writeUtf("Y".repeat(WireIo.MAX_KEY + 5), WireIo.MAX_KEY + 64);
        buf.writeUtf("subject");
        buf.writeVarInt(1);
        assertNull(S2CVolumeError.decode(buf));
    }

    @Test
    void keyListsKeepOrderAndContent() {
        S2CDataSync sync = new S2CDataSync(List.of("corpunk:b", "corpunk:a"), List.of(),
                List.of("corpunk:default"));
        FriendlyByteBuf buf = buffer();
        S2CDataSync.encode(sync, buf);
        S2CDataSync back = S2CDataSync.decode(buf);
        assertNotNull(back);
        assertEquals(List.of("corpunk:b", "corpunk:a"), back.attributeIds(), "order is part of the contract");
        assertEquals(List.of(), back.limbIds());
        assertEquals(List.of("corpunk:default"), back.curveKeys());
    }

    @Test
    void aTruncatedKeyListIsDropped() {
        FriendlyByteBuf buf = buffer();
        buf.writeVarInt(50);
        buf.writeUtf("only-one-of-the-fifty");
        assertNull(S2CDataSync.decode(buf));
    }

    /**
     * The probe is the table {@code /corpunk debug net} prints. Whether or not the channel has been wired in this
     * JVM, it must answer once per declared kind, in id order, and never claim a round trip that did not happen.
     */
    @Test
    void theProbeCoversEveryDeclaredKindInIdOrder() {
        List<CorpunkChannel.Probe> rows = CorpunkChannel.probe();
        assertEquals(WireKind.values().length, rows.size());
        int previous = 0;
        for (CorpunkChannel.Probe row : rows) {
            assertTrue(row.kind().id() > previous, "one row per id, ascending");
            previous = row.kind().id();
            if (!row.registered()) {
                assertEquals("declared, codec pending", row.note());
                assertEquals(0, row.bytes());
                assertFalse(row.roundTripOk());
            } else {
                assertTrue(row.roundTripOk(), row.kind().label() + " failed its own round trip: " + row.note());
                assertTrue(row.bytes() > 0, row.kind().label() + " encoded to nothing");
            }
        }
    }

    /**
     * The table and the registration live in one file and must say the same thing. Asserting the mapping here
     * means adding a codec without registering it - or the reverse - fails a test instead of shipping a message
     * that the peer cannot decode.
     */
    @Test
    void theWiredTableStaysInsideTheDeclaredIdSpace() {
        assertEquals(12, CorpunkChannel.wired().size(), "twelve of the fifteen declared kinds have a codec");
        assertEquals(S2CDataSync.class, CorpunkChannel.wired().get(WireKind.S2C_DATA_SYNC));
        assertEquals(C2SRequestSnapshot.class, CorpunkChannel.wired().get(WireKind.C2S_REQUEST_SNAPSHOT));
        assertEquals(S2CLimbState.class, CorpunkChannel.wired().get(WireKind.S2C_LIMB_STATE));
        for (WireKind kind : CorpunkChannel.wired().keySet()) {
            assertTrue(kind.id() >= 1 && kind.id() <= WireKind.MAX_ID, kind.label() + " is outside the space");
            assertEquals(kind, WireKind.byId(kind.id()));
            assertEquals(kind.name().startsWith("C2S_"), kind.side() == WireKind.Side.C2S);
        }
    }

    /**
     * The probe path - sample, encode, decode, re-encode - with no channel and no mod container, which is what
     * lets {@code /corpunk debug net} and this test print the same rows.
     */
    @Test
    void everyWiredKindPassesItsOwnProbeRow() {
        int wired = 0;
        for (CorpunkChannel.Probe row : CorpunkChannel.probe()) {
            if (!row.registered()) continue;
            wired++;
            assertTrue(row.roundTripOk(), row.kind().label() + ": " + row.note());
            assertTrue(row.bytes() > 0, row.kind().label() + " encoded to nothing");
        }
        assertEquals(CorpunkChannel.wired().size(), wired);
    }
    /** The edit packets are the reason the id table is pinned: a shifted discriminant is a wrong edit. */
    @Test
    void everyVolumeEditPacketIsByteStableAndMapsToOneIntent() {
        java.util.List<WireKind> kinds = java.util.List.of(WireKind.C2S_PLACE, WireKind.C2S_REMOVE,
                WireKind.C2S_ROTATE, WireKind.C2S_MOVE, WireKind.C2S_CHANGE_LAYER,
                WireKind.C2S_AUTO_PACK, WireKind.C2S_TIDY);
        for (WireKind kind : kinds) {
            CorpunkChannel.Probe row = CorpunkChannel.probe().stream()
                    .filter(p -> p.kind() == kind).findFirst().orElseThrow();
            assertTrue(row.registered(), kind + " must be registered");
            assertTrue(row.roundTripOk(), kind + " is not byte stable: " + row.note());
            assertTrue(row.bytes() > 0, kind + " encoded to nothing");
            assertTrue(CorpunkChannel.wired().get(kind).getName().startsWith("dev.utf28.corpunk.net.VolumeEditPackets"),
                    kind + " codec class moved");
        }
        assertEquals(EditQueue.IntentKind.PLACE,
                new VolumeEditPackets.Place("k", 1, 2, 3, 1, 7).toRequest().kind());
        assertEquals(EditQueue.IntentKind.ROTATE, new VolumeEditPackets.Rotate("k", 1, 2).toRequest().kind());
        assertEquals("", new VolumeEditPackets.ChangeLayer(2, 1).toRequest().subject(),
                "a layer change addresses the container, not a limb");
        assertEquals(EditQueue.IntentKind.TIDY, new VolumeEditPackets.Tidy(7).toRequest().kind());
        assertEquals("", new VolumeEditPackets.Tidy(7).toRequest().subject(),
                "tidy addresses the container too");
    }

    /** A coordinate no grid can hold is a bad read, not something to clamp into a legal cell. */
    @Test
    void anOutOfRangeCellOrAxisIsDroppedRatherThanClamped() {
        FriendlyByteBuf wild = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        WireIo.writeKey(wild, "limb-1");
        wild.writeVarInt(7);
        wild.writeVarInt(9999);
        wild.writeVarInt(0);
        wild.writeVarInt(0);
        wild.writeVarInt(0);
        assertEquals(null, VolumeEditPackets.decodePlace(wild));

        FriendlyByteBuf spin = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        WireIo.writeKey(spin, "limb-1");
        spin.writeVarInt(7);
        spin.writeVarInt(9);
        assertEquals(null, VolumeEditPackets.decodeRotate(spin));
    }
}

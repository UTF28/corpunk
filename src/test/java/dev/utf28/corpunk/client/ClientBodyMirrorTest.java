package dev.utf28.corpunk.client;

import dev.utf28.corpunk.net.S2CVolumeSnapshot;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The volume half of the mirror, which is the half whose gate cannot be a grid revision: a revision orders
 * documents of one grid, and the mirror holds whichever bag the server pushed last.
 */
class ClientBodyMirrorTest {

    private static final UUID HOST = UUID.fromString("00000000-0000-0000-0000-0000000000c4");

    @BeforeEach
    void emptyMirror() {
        ClientBodyMirror.reset();
    }

    private static S2CVolumeSnapshot snapshot(int revision, int sequence, String marker) {
        CompoundTag tag = new CompoundTag();
        tag.putString("M", marker);
        return new S2CVolumeSnapshot(HOST, revision, sequence, tag);
    }

    private static String heldMarker() {
        S2CVolumeSnapshot held = ClientBodyMirror.volume();
        return held == null ? null : held.volume().getString("M");
    }

    @Test
    void aSecondBagIsNotMistakenForAnOlderPacket() {
        assertTrue(ClientBodyMirror.applyVolume(snapshot(12, 1, "first bag")));
        assertTrue(ClientBodyMirror.applyVolume(snapshot(0, 2, "second bag")),
                "a bag edited less often than the previous one is not an older packet");
        assertEquals("second bag", heldMarker());
    }

    @Test
    void aLatePacketFromThePreviousBagIsDropped() {
        ClientBodyMirror.applyVolume(snapshot(12, 1, "first bag"));
        ClientBodyMirror.applyVolume(snapshot(0, 2, "second bag"));

        assertFalse(ClientBodyMirror.applyVolume(snapshot(13, 1, "first bag")),
                "a higher grid revision does not make a packet that was handed out earlier the current one");
        assertEquals("second bag", heldMarker());
        assertEquals(1, ClientBodyMirror.staleDropped());
    }

    @Test
    void anEquallyOldPacketIsStillApplied() {
        ClientBodyMirror.applyVolume(snapshot(4, 3, "first"));
        assertTrue(ClientBodyMirror.applyVolume(snapshot(4, 3, "repair")),
                "equal order is how a repair request is answered at all");
        assertEquals("repair", heldMarker());
    }

    @Test
    void aFreshConnectionStartsFromNothing() {
        ClientBodyMirror.applyVolume(snapshot(4, 9, "old world"));
        ClientBodyMirror.reset();

        assertNull(ClientBodyMirror.volume());
        assertTrue(ClientBodyMirror.applyVolume(snapshot(0, 1, "new world")),
                "the hand-out order belongs to one server process, so a kept watermark would refuse all of it");
    }
}

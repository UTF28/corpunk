package dev.utf28.corpunk.body;

import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.limb.BodySocket;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The aim test is pure geometry, so it runs offline. A yaw of 180 degrees leaves the frame unturned, which
 * is what lets the other cases read in world axes; the yaw case below is the one that proves the turn.
 */
class SocketAimTest {

    @Test
    void aRayThroughTheBoxPicksItsSocket() {
        AnatomySpec spec = specOf(part(BodySocket.TORSO, 0, 1, 0, 0.3, 0.45, 0.2));
        assertEquals(BodySocket.TORSO, SocketAim.pick(spec, 0, 1, 2, 0, 0, -1, 180.0F));
        assertNull(SocketAim.pick(spec, 0, 2, 2, 0, 0, -1, 180.0F));
    }

    @Test
    void theNearerBoxWins() {
        AnatomySpec spec = specOf(
                part(BodySocket.TORSO, 0, 1, 0, 0.2, 0.2, 0.2),
                part(BodySocket.HEAD, 0, 1, 1, 0.2, 0.2, 0.2));
        assertEquals(BodySocket.HEAD, SocketAim.pick(spec, 0, 1, 2, 0, 0, -1, 180.0F));
    }

    @Test
    void theFrameTurnsWithTheBodyYaw() {
        AnatomySpec spec = specOf(part(BodySocket.TORSO, 0.5, 1, 0, 0.1, 0.1, 0.1));
        assertEquals(BodySocket.TORSO, SocketAim.pick(spec, 0.5, 1, 2, 0, 0, -1, 180.0F));
        assertNull(SocketAim.pick(spec, 0.5, 1, 2, 0, 0, -1, 0.0F));
    }

    @Test
    void aRayThatStartsInsideTheBoxIsAlreadyOnIt() {
        AnatomySpec spec = specOf(part(BodySocket.HEAD, 0, 1, 0, 0.3, 0.3, 0.3));
        assertEquals(BodySocket.HEAD, SocketAim.pick(spec, 0, 1, 0, 0, 0, 1, 180.0F));
    }

    @Test
    void nothingToAimAtWithoutAnAnatomy() {
        assertNull(SocketAim.pick(null, 0, 1, 2, 0, 0, -1, 0.0F));
    }

    private static AnatomySpec specOf(AnatomySpec.LimbSpec... parts) {
        return new AnatomySpec(1, "corpunk:test", 0, Set.of(), "", null, List.of(8, 8, 8), List.of(),
                List.of(parts));
    }

    private static AnatomySpec.LimbSpec part(BodySocket socket, double x, double y, double z,
                                             double rx, double ry, double rz) {
        return new AnatomySpec.LimbSpec(null, socket, "", List.of(), 8, List.of(), "",
                List.of(x, y, z), List.of(rx, ry, rz), Map.of(), Set.of(), null);
    }
}

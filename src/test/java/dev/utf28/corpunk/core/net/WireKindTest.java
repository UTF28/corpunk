package dev.utf28.corpunk.core.net;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The id table, asserted without a network. This is the cheapest place in the project to catch the one mistake
 * that would be catastrophic at runtime: a message registered under an id that already belongs to something else.
 */
class WireKindTest {

    @Test
    void idsAreUnique() {
        Set<Integer> seen = new HashSet<>();
        for (WireKind kind : WireKind.values()) {
            assertTrue(seen.add(kind.id()), "wire id " + kind.id() + " is used twice (" + kind.label() + ")");
        }
    }

    @Test
    void idsAreContiguousFromOne() {
        int[] sorted = new int[WireKind.values().length];
        for (WireKind kind : WireKind.values()) sorted[kind.id() - 1] = kind.id();
        for (int i = 0; i < sorted.length; i++) {
            assertEquals(i + 1, sorted[i], "no id may be skipped: a gap means a build that used it");
        }
        assertEquals(WireKind.values().length, WireKind.MAX_ID);
    }

    @Test
    void nineIntentsAndFiveStates() {
        int c2s = 0;
        int s2c = 0;
        for (WireKind kind : WireKind.values()) {
            if (kind.side() == WireKind.Side.C2S) c2s++;
            else s2c++;
        }
        assertEquals(9, c2s, "the nine edit intents the protocol doc names");
        assertEquals(5, s2c, "snapshot, error, data sync, limb state, identify");
    }

    /** A name-prefix mismatch is a mislabelled row: an intent registered as a state would be accepted the wrong way. */
    @Test
    void namePrefixMatchesSide() {
        for (WireKind kind : WireKind.values()) {
            assertEquals(kind.side() == WireKind.Side.C2S, kind.name().startsWith("C2S_"),
                    kind.name() + " is filed under the wrong side");
            assertEquals(kind.side().fromClient(), kind.name().startsWith("C2S_"));
        }
    }

    @Test
    void byIdResolvesEveryKindAndRefusesTheEdges() {
        for (WireKind kind : WireKind.values()) {
            assertSame(kind, WireKind.byId(kind.id()));
        }
        assertNull(WireKind.byId(0), "id 0 is not in the space");
        assertNull(WireKind.byId(WireKind.MAX_ID + 1));
        assertNull(WireKind.byId(-3));
    }

    /** Labels are what a log line and {@code /corpunk debug net} print, so their exact spelling is a contract. */
    @Test
    void labelsAreLowercaseAndStable() {
        assertEquals("c2s_request_snapshot", WireKind.C2S_REQUEST_SNAPSHOT.label());
        assertEquals("s2c_limb_state", WireKind.S2C_LIMB_STATE.label());
        for (WireKind kind : WireKind.values()) {
            assertNotNull(kind.label());
            assertEquals(kind.label().toLowerCase(), kind.label());
        }
    }
}

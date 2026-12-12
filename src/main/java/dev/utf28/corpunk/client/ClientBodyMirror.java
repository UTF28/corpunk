package dev.utf28.corpunk.client;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.body.S2CLimbState;
import dev.utf28.corpunk.core.net.RevisionGuard;
import dev.utf28.corpunk.net.S2CDataSync;
import dev.utf28.corpunk.net.S2CVolumeError;
import dev.utf28.corpunk.net.S2CVolumeSnapshot;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * What this client currently believes about bodies, the open volume, and the server's key sets - and the only
 * place the revision rule is enforced on the receiving side.
 *
 * <p><b>Why a mirror rather than a read of the entity.</b> A client's {@code Player} may have no capability at
 * all: corpunk attaches the body on the server and capabilities are not synced by Forge. So every client-visible
 * fact about a body arrives through {@code net/}, and this map is the authority on the client for exactly the
 * duration of the connection.
 *
 * <p><b>Every write is gated, but the two halves are gated by different numbers.</b> A body is one host's, and
 * its revision only ever grows, so the revision orders body packets. A volume document is whichever bag the
 * server last pushed, and a grid revision says nothing about which bag that is - a second bag edited less often
 * than the first would look older than it is. So a volume snapshot is gated on {@link
 * S2CVolumeSnapshot#sequence()}, the order the server handed it out in, and the grid revision travels with the
 * document for the edit that names the state it was computed against. {@link RevisionGuard#applies(int, int)} is
 * the rule for both, and its tests are why the rule lives in {@code core/}.
 *
 * <p><b>The volume half is emptied on login.</b> The hand-out order belongs to one server process, so a mirror
 * kept across a world exit would refuse every packet of the next world. Bodies need no such thing: the next
 * login pushes a fresh document for the local player before any screen reads it.
 */
public final class ClientBodyMirror {

    private static final Map<UUID, S2CLimbState> BODIES = new ConcurrentHashMap<>();
    private static final AtomicInteger STALE = new AtomicInteger();

    @Nullable
    private static volatile S2CVolumeSnapshot volume;
    @Nullable
    private static volatile S2CVolumeError lastError;
    @Nullable
    private static volatile S2CDataSync keys;

    private ClientBodyMirror() {
    }

    /** @return whether the document was applied, i.e. it was at least as new as what was already held */
    public static boolean applyBody(S2CLimbState state) {
        if (state == null || state.hostId() == null) return false;
        boolean[] applied = {false};
        BODIES.compute(state.hostId(), (uuid, held) -> {
            int seen = held == null ? RevisionGuard.UNSEEN : held.revision();
            if (!RevisionGuard.applies(seen, state.revision())) {
                STALE.incrementAndGet();
                CP.log().debug("corpunk limb packet {}", RevisionGuard.describe(seen, state.revision()));
                return held;
            }
            applied[0] = true;
            return state;
        });
        return applied[0];
    }

    public static boolean applyVolume(S2CVolumeSnapshot snapshot) {
        S2CVolumeSnapshot held = volume;
        int seen = held == null ? RevisionGuard.UNSEEN : held.sequence();
        if (!RevisionGuard.applies(seen, snapshot.sequence())) {
            STALE.incrementAndGet();
            CP.log().debug("corpunk volume packet {}", RevisionGuard.describe(seen, snapshot.sequence()));
            return false;
        }
        volume = snapshot;
        return true;
    }

    public static void applyError(S2CVolumeError error) {
        lastError = error;
        CP.log().debug("corpunk refused an edit: {} ({}) at revision {}", error.code(),
                error.subject().isEmpty() ? "-" : error.subject(), error.serverRevision());
    }

    public static void applyKeys(S2CDataSync sync) {
        keys = sync;
    }

    @Nullable
    public static S2CLimbState body(UUID host) {
        return host == null ? null : BODIES.get(host);
    }

    @Nullable
    public static S2CVolumeSnapshot volume() {
        return volume;
    }

    @Nullable
    public static S2CVolumeError lastError() {
        return lastError;
    }

    @Nullable
    public static S2CDataSync keys() {
        return keys;
    }

    public static int bodyCount() {
        return BODIES.size();
    }

    /** Packets this client refused because they described an older state. */
    public static int staleDropped() {
        return STALE.get();
    }

    /** Empties the mirror. Called when a connection begins, and by tests that need a clean slate. */
    public static void reset() {
        BODIES.clear();
        volume = null;
        lastError = null;
        keys = null;
        STALE.set(0);
    }
}

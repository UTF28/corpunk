package dev.utf28.corpunk.body;

import dev.utf28.corpunk.core.limb.LimbInstance;

import javax.annotation.Nullable;

/**
 * What an install did: whether the limb went on, and what it pushed off.
 *
 * <p>Two answers in one value because the caller needs both at once and a bare {@code null} could not tell
 * "the body refused" from "the socket was empty". The displaced limb is handed back rather than destroyed,
 * so whoever asked for the mount decides where the old part goes - the operator's inventory, or the floor
 * at the host's feet. A body that quietly kept a second copy would be a second source of truth.
 */
public record MountResult(boolean mounted, @Nullable LimbInstance displaced) {

    /** The body refused: read-only, undeclared socket, or no limb to mount. */
    public static final MountResult REFUSED = new MountResult(false, null);

    public static MountResult of(@Nullable LimbInstance displaced) {
        return new MountResult(true, displaced);
    }

    /** True when something was already on that socket and came back with this answer. */
    public boolean replaced() {
        return displaced != null;
    }
}

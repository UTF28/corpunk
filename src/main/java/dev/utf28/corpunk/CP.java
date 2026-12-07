package dev.utf28.corpunk;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Shared constants; anything that needs the mod id must read it from here. */
public final class CP {
    public static final String MODID = "corpunk";

    /** Data-driven limb voxel pitch: 1 voxel = 1/8 block = 2 pixels. Changing this is an ADR. */
    public static final int DEFAULT_VOXELS_PER_BLOCK = 8;

    /** NBT / wire format version for stored volume grids. */
    public static final int VOLUME_FORMAT_VERSION = 1;

    /**
     * NBT format version for a living entity's limb body ({@code corpunk_body}), and with it the layout the
     * S2C sync message copies out of it. One number for both halves on purpose: the message <em>is</em> the
     * saved document plus the host uuid, so a bump must move both or a client would decode a new body with
     * old rules.
     */
    public static final int BODY_FORMAT_VERSION = 1;

    /**
     * NBT format version for the corpse ledger ({@code data/corpunk_corpses.dat}). Kept separate from
     * {@link #BODY_FORMAT_VERSION}: a ledger is world-global bookkeeping whose rows can be dropped without
     * corrupting a body, so the two files must not be forced to move together.
     */
    public static final int CORPSE_FORMAT_VERSION = 1;

    /** Namespace used for every logged validation issue, e.g. {@code [CORPUNK-A0009]}. */
    public static final String ISSUE_PREFIX = "CORPUNK";

    private static final Logger LOG = LoggerFactory.getLogger(MODID);

    public static Logger log() {
        return LOG;
    }

    private CP() {
    }
}

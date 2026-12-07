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

    /** Namespace used for every logged validation issue, e.g. {@code [CORPUNK-A0009]}. */
    public static final String ISSUE_PREFIX = "CORPUNK";

    private static final Logger LOG = LoggerFactory.getLogger(MODID);

    public static Logger log() {
        return LOG;
    }

    private CP() {
    }
}

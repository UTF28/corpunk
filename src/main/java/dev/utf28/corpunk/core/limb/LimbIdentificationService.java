package dev.utf28.corpunk.core.limb;

import dev.utf28.corpunk.core.volume.LimbModification;
import dev.utf28.corpunk.core.volume.LimbShape;

import java.util.List;
import java.util.UUID;

/**
 * The two-step mechanism: an unidentified limb becomes a level-1 limb, and a level-1 limb becomes a
 * level-2 one. No entry items, no GUI - {@code /corpunk identify} drives it until the surgery content
 * arrives, because a mechanism that only a command can reach is still a mechanism, and a mechanism hidden
 * behind a button that does not exist yet is not.
 *
 * <p><b>You cannot skip level 1.</b> Level 2 reads the volume level 1 measured, so promoting an unidentified
 * limb straight to level 2 would leave a second pass describing a limb nobody measured. That is a refusal,
 * not a convenience trade.
 *
 * <p>Game-free, and it takes the shapes rather than composing them: composing is {@code shape/}'s job, and
 * a {@code core} class reaching upwards into it would invert the layering the offline layer is built on.
 */
public final class LimbIdentificationService {

    public static final int LEVEL_1 = 1;
    public static final int LEVEL_2 = 2;

    private LimbIdentificationService() {
    }

    /**
     * The first pass: generation at cube precision, plus the key the full snapshot is filed under.
     *
     * @param preset the shape this limb started from, before anything was done to it
     * @param seed   the generation seed, so the same limb identified twice does not grow a second wound
     * @return the identified limb, or {@code null} when it already carries a generation or nothing was found
     */
    public static LimbInstance identifyLevel1(LimbInstance limb, LimbShape preset, long seed) {
        if (limb == null || preset == null || limb.generation().isIdentified()) return null;
        List<LimbModification> found = LimbGenerator.level1(limb, preset, seed);
        if (found.isEmpty()) return null;
        return limb.withGeneration(LimbGeneration.level1(found, snapshotKey(limb, seed)));
    }

    /**
     * The high-precision pass, on top of the first.
     *
     * @param identified the volume level 1 left standing, which is what the snapshot holds
     * @return the promoted limb, or {@code null} when the limb is not at level 1 or nothing was found
     */
    public static LimbInstance identifyLevel2(LimbInstance limb, LimbShape identified, long seed) {
        if (limb == null || identified == null
                || limb.generation().state() != LimbGeneration.State.LEVEL_1) {
            return null;
        }
        List<LimbModification> extra = LimbGenerator.level2(limb, identified, seed);
        if (extra.isEmpty()) return null;
        return limb.withGeneration(limb.generation().toLevel2(extra));
    }

    /** The full volume an identified limb occupies, which is what level 2 reads after the limb is cut up. */
    public static byte[] snapshot(LimbShape identified) {
        return identified == null ? null : LimbSnapshot.write(identified);
    }

    /**
     * Derived from the limb and the seed rather than random, so identifying the same limb twice files the
     * same snapshot instead of orphaning the first one.
     */
    public static UUID snapshotKey(LimbInstance limb, long seed) {
        return LimbInstance.deterministicId("corpunk:snapshot",
                List.of(limb.id().toString(), Long.toString(seed)));
    }
}

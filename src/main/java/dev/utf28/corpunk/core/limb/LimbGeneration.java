package dev.utf28.corpunk.core.limb;

import dev.utf28.corpunk.core.volume.LimbModification;
import dev.utf28.corpunk.core.volume.Precision;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * How far a limb has been identified, and what was found when it was.
 *
 * <p>Three states, and the transitions between them are the whole mechanism:
 * <ul>
 *   <li>{@code UNIDENTIFIED} is what a harvested limb is. It carries no modifications and no snapshot,
 *       and it writes nothing to storage - an untouched limb must keep producing the document it
 *       always did.</li>
 *   <li>{@code LEVEL_1} is generation at {@link Precision#CUBE}: the preset limb is read, the damage and
 *       decay are turned into modifications, and a full snapshot is filed under a uuid. That snapshot is
 *       what makes the second level survive the limb being cut into pieces afterwards.</li>
 *   <li>{@code LEVEL_2} is the high-precision pass - nerves, vessels - and it is built on top of the
 *       level-1 snapshot rather than on whatever is left of the limb by then.</li>
 * </ul>
 *
 * <p>The state is deliberately part of the value rather than a flag beside it: a limb whose
 * modifications were written without a snapshot would make a later level-2 pass read a partial limb
 * and call it the whole thing, which is exactly the failure the two-tier design exists to prevent.
 */
public final class LimbGeneration {

    public enum State {
        UNIDENTIFIED,
        LEVEL_1,
        LEVEL_2
    }

    public static final LimbGeneration UNIDENTIFIED =
            new LimbGeneration(State.UNIDENTIFIED, List.of(), null);

    private final State state;
    private final List<LimbModification> modifications;
    private final UUID snapshotKey;
    private final String deltaDigest;

    private LimbGeneration(State state, List<LimbModification> modifications, UUID snapshotKey) {
        if (state == null) throw new IllegalArgumentException("generation state required");
        List<LimbModification> mods = modifications == null ? List.of() : List.copyOf(modifications);
        if (state == State.UNIDENTIFIED) {
            if (!mods.isEmpty()) {
                throw new IllegalArgumentException("an unidentified limb cannot carry modifications");
            }
            if (snapshotKey != null) {
                throw new IllegalArgumentException("an unidentified limb cannot point at a snapshot");
            }
        } else {
            if (snapshotKey == null) {
                throw new IllegalArgumentException(state + " needs a snapshot key; level 2 is read from "
                        + "the level-1 snapshot, so it cannot exist without one");
            }
            if (state == State.LEVEL_1) {
                for (LimbModification m : mods) {
                    if (m.precision() == Precision.PIXEL) {
                        throw new IllegalArgumentException("level 1 is the " + Precision.CUBE
                                + " pass, but modification " + m.digest() + " is " + Precision.PIXEL);
                    }
                }
            }
        }
        this.state = state;
        this.modifications = mods;
        this.snapshotKey = snapshotKey;
        this.deltaDigest = computeDeltaDigest(mods);
    }

    public static LimbGeneration unidentified() {
        return UNIDENTIFIED;
    }

    /**
     * The result of a level-1 identification: modifications at {@link Precision#CUBE} or coarser, plus
     * the key the full snapshot was filed under.
     */
    public static LimbGeneration level1(List<LimbModification> modifications, UUID snapshotKey) {
        return new LimbGeneration(State.LEVEL_1, modifications, snapshotKey);
    }

    /**
     * A stored level-2 generation: the whole modification list, level-1 pass included, plus the level-1
     * snapshot key. A storage read reconstructs rather than transitions, which is why this exists
     * alongside {@link #toLevel2}; what it cannot do is skip the snapshot, so a level-2 limb whose
     * snapshot key was lost is still refused.
     */
    public static LimbGeneration level2(List<LimbModification> modifications, UUID snapshotKey) {
        return new LimbGeneration(State.LEVEL_2, modifications, snapshotKey);
    }

    /**
     * Adds the high-precision pass on top of an existing level-1 generation, keeping its snapshot key.
     *
     * <p>Only valid from {@code LEVEL_1}: promoting from an unidentified limb would let a caller skip
     * the snapshot that level 2 is supposed to read from.
     */
    public LimbGeneration toLevel2(List<LimbModification> extra) {
        if (state != State.LEVEL_1) {
            throw new IllegalStateException("only a level-1 generation can be promoted, this one is "
                    + state);
        }
        List<LimbModification> all = new java.util.ArrayList<>(modifications);
        if (extra != null) all.addAll(extra);
        return level2(all, snapshotKey);
    }

    public State state() {
        return state;
    }

    public List<LimbModification> modifications() {
        return modifications;
    }

    /** Where the level-1 full snapshot lives, or {@code null} while the limb is unidentified. */
    public UUID snapshotKey() {
        return snapshotKey;
    }

    public boolean isUnidentified() {
        return state == State.UNIDENTIFIED;
    }

    public boolean isIdentified() {
        return state != State.UNIDENTIFIED;
    }

    /**
     * Content hash over the ordered modifications, which is what names a derived shape
     * ({@code base#<deltaDigest>}). The state is not part of it: two generations that applied the same
     * modifications describe the same geometry even if one of them went on to level 2.
     */
    public String deltaDigest() {
        return deltaDigest;
    }

    private static String computeDeltaDigest(List<LimbModification> mods) {
        StringBuilder sb = new StringBuilder(16 + mods.size() * 17);
        for (LimbModification m : mods) sb.append(m.digest()).append(';');
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < sb.length(); i++) {
            h ^= sb.charAt(i);
            h *= 0x100000001b3L;
        }
        return String.format(Locale.ROOT, "%016x", h);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof LimbGeneration other
                && state == other.state
                && modifications.equals(other.modifications)
                && java.util.Objects.equals(snapshotKey, other.snapshotKey);
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(state, modifications, snapshotKey);
    }

    @Override
    public String toString() {
        return "LimbGeneration[" + state + " mods=" + modifications.size()
                + (snapshotKey == null ? "" : " snap=" + snapshotKey) + "]";
    }
}

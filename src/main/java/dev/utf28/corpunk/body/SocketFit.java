package dev.utf28.corpunk.body;

import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.shape.GeneratedShapeIndex;
import dev.utf28.corpunk.shape.LimbTemplates;
import dev.utf28.corpunk.shape.ShapeIndex;

import javax.annotation.Nullable;

/**
 * The one rule a socket enforces: a limb has to fit in the space its socket offers.
 *
 * <p>A socket is a space, not an identity. Nothing here asks whether the limb is "the right kind" for the
 * socket - a pack that wants a tentacle in an arm socket gets one as long as it fits, because the
 * alternative is a hardcoded type table that every third-party limb has to be added to by hand. What the
 * socket does own is its size, which is the shape the anatomy authored for that part.
 *
 * <p>Unknown on either side means no limit. A pack that declares a socket without a shape, a limb whose
 * preset is not loaded, a client that never saw the file - all of them are "this build cannot say", and a
 * mod that refuses a mount it cannot measure would turn a missing datapack into a broken surgery table.
 *
 * <p>Game-free: it reads two tables and compares boxes.
 */
public final class SocketFit {

    private SocketFit() {
    }

    /** The shape a limb occupies right now - its preset composed with its own damage - or {@code null}. */
    @Nullable
    public static LimbShape shapeOf(@Nullable LimbInstance limb) {
        if (limb == null) return null;
        LimbShape preset = ShapeIndex.get(
                LimbTemplates.presetShapeId(limb.limbId().asString(), limb.shapeId()));
        return GeneratedShapeIndex.compose(preset, limb.generation());
    }

    /** The space a socket offers: the shape its anatomy part was authored with, or {@code null}. */
    @Nullable
    public static LimbShape spaceOf(@Nullable AnatomySpec.LimbSpec part) {
        if (part == null || part.limb() == null) return null;
        return ShapeIndex.get(LimbTemplates.presetShapeId(part.limb().asString(), part.effectiveShapeId()));
    }

    /** Whether this limb fits the space this socket offers; an unknown box on either side fits. */
    public static boolean fits(@Nullable AnatomySpec.LimbSpec part, @Nullable LimbInstance limb) {
        return fits(spaceOf(part), shapeOf(limb));
    }

    /** Box against box, in blocks rather than cells, so two shapes authored at different pitches still compare. */
    public static boolean fits(@Nullable LimbShape space, @Nullable LimbShape shape) {
        if (space == null || shape == null) return true;
        return blocks(shape.width(), shape.voxelsPerBlock()) <= blocks(space.width(), space.voxelsPerBlock())
                && blocks(shape.height(), shape.voxelsPerBlock()) <= blocks(space.height(), space.voxelsPerBlock())
                && blocks(shape.depth(), shape.voxelsPerBlock()) <= blocks(space.depth(), space.voxelsPerBlock());
    }

    /** {@code 4x6x2} at 8 voxels per block reads as {@code 0.50x0.75x0.25 blocks}, which is what a player is told. */
    public static String describe(@Nullable LimbShape shape) {
        if (shape == null) return "unknown";
        return shape.width() + "x" + shape.height() + "x" + shape.depth() + " cells ("
                + String.format(java.util.Locale.ROOT, "%.3fx%.3fx%.3f blocks",
                blocks(shape.width(), shape.voxelsPerBlock()), blocks(shape.height(), shape.voxelsPerBlock()),
                blocks(shape.depth(), shape.voxelsPerBlock())) + ")";
    }

    private static double blocks(int cells, int voxelsPerBlock) {
        return cells / (double) Math.max(1, voxelsPerBlock);
    }
}

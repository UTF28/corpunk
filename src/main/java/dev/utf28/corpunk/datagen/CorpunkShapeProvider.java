package dev.utf28.corpunk.datagen;

import dev.utf28.corpunk.core.shape.BakeProvenance;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.shape.ShapeDumpWriter;
import net.minecraft.data.CachedOutput;
import net.minecraft.data.PackOutput;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The built-in {@code limb_shape} files, written by the same writer a live bake uses.
 *
 * <p>That reuse is the whole provider. {@code /corpunk shape bake} already knows how to turn a
 * {@link LimbShape} into a committed file, so the shipped shapes go through the same bytes: one format,
 * one set of tests, and a bake that overwrites {@code corpunk:arm_left} produces a diff of voxels rather
 * than a diff of formatting.
 *
 * <p>{@code derived_from.tool} says {@code datagen} instead of a bake tool, which is what separates a
 * shipped baseline from a captured model - the player-facing difference is that a bake may replace it.
 */
final class CorpunkShapeProvider extends CorpunkDataProvider {

    /** {@code derived_from.tool} for a shape that ships with the mod. */
    static final String TOOL = "datagen";

    CorpunkShapeProvider(PackOutput output) {
        super(output);
    }

    @Override
    public String getName() {
        return "CorpunkLimbShapes";
    }

    @Override
    public CompletableFuture<?> run(CachedOutput cache) {
        Map<Path, String> out = files();
        for (LimbShape shape : BuiltInShapes.all()) {
            out.put(underData(ShapeDumpWriter.relativePath(shape.id())),
                    ShapeDumpWriter.json(shape, provenance(shape.id())));
        }
        return write(cache, out);
    }

    /** The two arms are the zombie's own, which is the body plan M1 ships and identifies against. */
    private static BakeProvenance provenance(String id) {
        boolean right = id.endsWith("right");
        return new BakeProvenance("minecraft:zombie", right ? "right_arm" : "left_arm", null, TOOL);
    }
}

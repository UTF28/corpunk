package dev.utf28.corpunk.data;

import com.google.gson.JsonObject;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.VolumeGrid;
import dev.utf28.corpunk.shape.ShapeProvider;
import dev.utf28.corpunk.shape.ShapeProviders;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * {@code data/corpunk/limb_shape/**}{@code .json} -> {@link CorpunkDataRegistry#publishShapes}.
 *
 * <p>Shapes are the one table a saved specimen bag depends on directly, so the grid edge limit is applied
 * here: a shape no grid could hold is refused at load, not at placement.
 *
 * <p>Like {@link AnatomyLoader}, the directory is namespace-free: vanilla lists
 * {@code data/<namespace>/<directory>}, so this reads {@code data/corpunk/limb_shape/**}. The dump writer
 * spells the same tree as {@code data/corpunk/limb_shape} because it writes under the namespace, and
 * {@code ShapeDumpWriterTest} pins the two halves to one another.
 */
public final class ShapeLoader extends CorpunkJsonListener<LimbShape> {

    public static final String DIRECTORY = "limb_shape";

    public ShapeLoader() {
        this(VolumeGrid.MAX_EDGE_DEFAULT);
    }

    public ShapeLoader(int maxEdge) {
        super(DIRECTORY, ShapeJson.FAMILY, maxEdge, "limb shape");
    }

    @Override
    protected LimbShape convert(JsonObject root, String sourceId, List<ValidationIssue> warnings) {
        return ShapeJson.parse(root, maxEdge(), warnings, sourceId);
    }

    /**
     * Files and providers reach the registry in one call, because {@code publishShapes} replaces the whole
     * table and a second call would drop the first one's issues.
     *
     * <p>A file always wins over a contributed shape with the same id. That is the direction an author can
     * reason about: writing the JSON is the deliberate act, and a mod guessing a volume should lose to
     * someone who measured it.
     */
    @Override
    protected void publish(List<LimbShape> loaded, List<ValidationIssue> issues, ResourceManager rm) {
        List<LimbShape> merged = new ArrayList<>(loaded);
        Set<String> fromFiles = new HashSet<>();
        for (LimbShape shape : loaded) fromFiles.add(shape.id());
        ShapeProviders.Contribution contributed = ShapeProviders.collect(
                new ShapeProvider.Context(maxEdge(), rm,
                        message -> issues.add(ValidationIssue.warn(code(JsonCodes.CONTRIBUTION),
                                "shape provider", "", message))));
        for (String warning : contributed.warnings()) {
            // The contest and the refusals both live in the collected warnings, and the collector only
            // speaks in sentences - it has no code to offer. One code for "a shape from code did not make
            // it" keeps /corpunk debug issues --code=S0013 able to find every one of them.
            issues.add(ValidationIssue.warn(code(JsonCodes.CONTRIBUTION), "shape provider", "", warning));
        }
        for (LimbShape shape : contributed.shapes().values()) {
            if (fromFiles.contains(shape.id())) {
                issues.add(ValidationIssue.warn(code(JsonCodes.CONTRIBUTION), shape.id(), "",
                        "a shape file declares this id too, so the file wins and the contributed "
                                + shape + " definition is ignored"));
                continue;
            }
            merged.add(shape);
        }
        CorpunkDataRegistry.publishShapes(merged, issues);
    }
}

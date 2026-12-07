package dev.utf28.corpunk.data;

import com.google.gson.JsonObject;
import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.VolumeGrid;

import java.util.List;

/**
 * {@code data/corpunk/limb_shape/**}{@code .json} -> {@link CorpunkDataRegistry#publishShapes}.
 *
 * <p>Shapes are the one table a saved specimen bag depends on directly, so the grid edge limit is applied
 * here: a shape no grid could hold is refused at load, not at placement.
 */
public final class ShapeLoader extends CorpunkJsonListener<LimbShape> {

    public static final String DIRECTORY = CP.MODID + "/limb_shape";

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

    @Override
    protected void publish(List<LimbShape> loaded, List<ValidationIssue> issues) {
        CorpunkDataRegistry.publishShapes(loaded, issues);
    }
}

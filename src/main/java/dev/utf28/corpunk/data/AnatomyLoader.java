package dev.utf28.corpunk.data;

import com.google.gson.JsonObject;
import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.volume.VolumeGrid;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.List;

/**
 * {@code data/corpunk/anatomy/**}{@code .json} -> {@link CorpunkDataRegistry#publishAnatomies}.
 *
 * <p>Shape references are resolved after the whole directory has been read, in the registry, because a
 * spec naming {@code corpunk:arm_left} says nothing about whether that shape exists until every file has
 * been seen.
 */
public final class AnatomyLoader extends CorpunkJsonListener<AnatomySpec> {

    public static final String DIRECTORY = CP.MODID + "/anatomy";

    public AnatomyLoader() {
        this(VolumeGrid.MAX_EDGE_DEFAULT);
    }

    public AnatomyLoader(int maxEdge) {
        super(DIRECTORY, AnatomyJson.FAMILY, maxEdge, "anatomy");
    }

    @Override
    protected AnatomySpec convert(JsonObject root, String sourceId, List<ValidationIssue> warnings) {
        return AnatomyJson.parse(root, maxEdge(), warnings, sourceId);
    }

    @Override
    protected void publish(List<AnatomySpec> loaded, List<ValidationIssue> issues, ResourceManager rm) {
        CorpunkDataRegistry.publishAnatomies(loaded, issues);
    }
}

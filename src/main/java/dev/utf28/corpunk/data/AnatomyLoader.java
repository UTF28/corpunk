package dev.utf28.corpunk.data;

import com.google.gson.JsonObject;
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
 *
 * <p><b>The directory carries no namespace.</b> Vanilla lists {@code data/<namespace>/<directory>}, so
 * {@code "anatomy"} finds {@code data/corpunk/anatomy/**} and every other namespace's anatomy too. Spelling
 * it {@code corpunk/anatomy} looked in {@code data/corpunk/corpunk/anatomy}, which does not exist - and a
 * directory that is not there is not an error, it is an empty listing, so the whole table stayed empty with
 * nothing in the log to say so. {@code LoaderDirectoryTest} is what keeps the two spellings from drifting.
 */
public final class AnatomyLoader extends CorpunkJsonListener<AnatomySpec> {

    public static final String DIRECTORY = "anatomy";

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

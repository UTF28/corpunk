package dev.utf28.corpunk.data;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Vanilla finds data files by walking {@code data/<namespace>/<directory>}, and a directory that is not there
 * is not an error: the listing comes back empty, the loader is handed nothing, and nothing is logged. So a
 * loader whose directory does not match the shipped tree does not fail - it silently behaves as if no datapack
 * existed at all.
 *
 * <p>That is what happened. The loaders spelled their directory {@code corpunk/anatomy} and
 * {@code corpunk/limb_shape} while the shipped tree sits at {@code data/corpunk/anatomy} and
 * {@code data/corpunk/limb_shape}, so every reload looked in {@code data/corpunk/corpunk/...}. In game it read
 * as three unrelated symptoms: a handed-out limb carried no attributes, a socket measured no space, and the
 * renderer had no shape to draw, so a graft changed the numbers by nothing and the model by nothing.
 *
 * <p>The unit tests could not see it because they parse the shipped files by path. This one compares the two
 * spellings instead, which is the only place the mistake is visible.
 */
class LoaderDirectoryTest {

    /** The shipped namespace root; every path below is relative to it, exactly as vanilla lists them. */
    private static final Path NAMESPACE_ROOT = Path.of("src", "generated", "resources", "data", "corpunk");

    @Test
    void everyShippedAnatomyFileSitsUnderTheDirectoryTheAnatomyLoaderLists() throws IOException {
        assertEveryFileIsListed(AnatomyLoader.DIRECTORY, "anatomy");
    }

    @Test
    void everyShippedShapeFileSitsUnderTheDirectoryTheShapeLoaderLists() throws IOException {
        assertEveryFileIsListed(ShapeLoader.DIRECTORY, "limb_shape");
    }

    /**
     * @param directory what the loader passes to {@code FileToIdConverter}
     * @param folder    where the shipped files actually are, under the namespace root
     */
    private static void assertEveryFileIsListed(String directory, String folder) throws IOException {
        Path root = NAMESPACE_ROOT.resolve(folder);
        List<String> paths = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            files.filter(path -> path.toString().endsWith(".json"))
                    .forEach(path -> paths.add(NAMESPACE_ROOT.relativize(path).toString().replace('\\', '/')));
        }
        assertFalse(paths.isEmpty(),
                "no shipped file under data/corpunk/" + folder + ", so this test would pass on an empty tree");
        for (String path : paths) {
            assertTrue(path.startsWith(directory + "/"),
                    "data/corpunk/" + path + " is not under data/<namespace>/" + directory
                            + ", so no reload ever lists it");
        }
    }
}

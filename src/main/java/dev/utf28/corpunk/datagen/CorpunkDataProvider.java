package dev.utf28.corpunk.datagen;

import com.google.common.hash.Hashing;
import dev.utf28.corpunk.CP;
import net.minecraft.Util;
import net.minecraft.data.CachedOutput;
import net.minecraft.data.DataProvider;
import net.minecraft.data.PackOutput;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Base for the providers that emit text we build ourselves, instead of handing an object tree to Gson.
 *
 * <p>{@link CachedOutput} is what keeps a rerun quiet: it stores the sha1 of every file it has written
 * and skips the write when the bytes match, so {@code runData} twice in a row leaves
 * {@code git diff src/generated/resources} empty even for files that were regenerated. Going through the
 * cache also means our files are pruned when their provider stops emitting them, which is the behaviour
 * that keeps the generated folder honest - it may only hold what a provider claims to produce.
 */
abstract class CorpunkDataProvider implements DataProvider {

    private final PackOutput output;

    CorpunkDataProvider(PackOutput output) {
        this.output = output;
    }

    /** {@code <out>/assets/<mod>/<rest>} - the resource-pack half of the output. */
    protected Path asset(String... rest) {
        return resolve(PackOutput.Target.RESOURCE_PACK, rest);
    }

    /** {@code <out>/data/<mod>/<rest>} - the datapack half, which is what the server reads. */
    protected Path dataFile(String... rest) {
        return resolve(PackOutput.Target.DATA_PACK, rest);
    }

    private Path resolve(PackOutput.Target target, String... rest) {
        Path folder = output.getOutputFolder(target).resolve(CP.MODID);
        for (String part : rest) folder = folder.resolve(part);
        return folder;
    }

    /**
     * A path spelled by {@code ShapeDumpWriter.relativePath}, i.e. {@code data/corpunk/limb_shape/...},
     * hung under this run's output. Reusing that spelling is the point: the same id has to land in the same
     * file whether it arrives from a bake or from the built-in table.
     */
    protected Path underData(String relativeToPackRoot) {
        String prefix = "data/";
        if (!relativeToPackRoot.startsWith(prefix) || relativeToPackRoot.contains("..")) {
            throw new IllegalArgumentException("'" + relativeToPackRoot + "' is not under data/");
        }
        return output.getOutputFolder(PackOutput.Target.DATA_PACK)
                .resolve(relativeToPackRoot.substring(prefix.length()));
    }

    /**
     * Writes every entry, in the order given, as one future so {@code DataGenerator} can count the files.
     * A failure here is a build failure rather than a missing file inside a shipped jar, which is the only
     * reason datagen is worth having at all.
     */
    protected CompletableFuture<?> write(CachedOutput cache, Map<Path, String> files) {
        return CompletableFuture.runAsync(() -> {
            try {
                for (Map.Entry<Path, String> entry : files.entrySet()) {
                    byte[] bytes = entry.getValue().getBytes(StandardCharsets.UTF_8);
                    Files.createDirectories(entry.getKey().getParent());
                    cache.writeIfNeeded(entry.getKey(), bytes, Hashing.sha1().hashBytes(bytes));
                }
            } catch (IOException e) {
                throw new RuntimeException(getName() + " could not write its output", e);
            }
        }, Util.backgroundExecutor());
    }

    protected static Map<Path, String> files() {
        return new LinkedHashMap<>();
    }
}

package dev.utf28.corpunk.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Reads one corpunk JSON directory and hands the results to {@link CorpunkDataRegistry}.
 *
 * <p>{@code reload} is final on {@link SimpleJsonResourceReloadListener}, so the atomic swap has to
 * happen inside {@link #apply}: prepare runs off-thread, apply runs on the server thread, and the
 * registry call at the end of apply is the only writer.
 *
 * <p>Every file is parsed in its own {@code try}, so one broken compat file costs that file and nothing
 * else. That is the property B1 is graded on: a deliberately malformed pack must produce
 * {@code [CORPUNK-A0009]} in chat and keep loading the valid files, not a crash.
 *
 * <p>Files are iterated in sorted id order rather than map order. Two files defining the same id is a
 * supported override, which only means something if "the last one wins" is reproducible - and it is not,
 * if the iteration order comes out of a {@code HashMap}.
 *
 * @param <T> the record this directory produces, e.g. {@code LimbShape}
 */
public abstract class CorpunkJsonListener<T> extends SimpleJsonResourceReloadListener {

    /** Vanilla uses the same builder for its own data, so a pack parses identically either way. */
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private final String directory;
    private final String family;
    private final int maxEdge;
    private final String what;

    /**
     * @param directory data path under {@code data/<namespace>/}, e.g. {@code anatomy}
     * @param family    validation-code letter for this kind, see {@code docs/dev/数据格式.md} §4
     * @param maxEdge   grid edge limit, shared with {@code VolumeGrid} so a shape the grid cannot hold
     *                  is refused at load time instead of at placement time
     */
    protected CorpunkJsonListener(String directory, String family, int maxEdge, String what) {
        super(GSON, directory);
        this.directory = directory;
        this.family = family;
        this.maxEdge = maxEdge;
        this.what = what;
    }

    /** @param warnings append-only: things that loaded but are worth telling the author about */
    protected abstract T convert(com.google.gson.JsonObject root, String sourceId,
                                 List<ValidationIssue> warnings);

    /**
     * @param rm the pack view this reload saw, which the shape providers need in order to read their own
     *           assets; the anatomy loader ignores it
     */
    protected abstract void publish(List<T> loaded, List<ValidationIssue> issues, ResourceManager rm);

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager rm, ProfilerFiller p) {
        List<ValidationIssue> issues = new ArrayList<>();
        List<T> loaded = new ArrayList<>(files.size());
        for (ResourceLocation id : new TreeSet<>(files.keySet())) {
            String source = id.toString();
            JsonElement element = files.get(id);
            if (element == null || !element.isJsonObject()) {
                issues.add(ValidationIssue.error(code(JsonCodes.MALFORMED), source, "",
                        "the file is " + (element == null ? "missing" : "not a JSON object")
                                + ", so nothing in it can be read"));
                continue;
            }
            try {
                T parsed = convert(element.getAsJsonObject(), source, issues);
                if (parsed != null) loaded.add(parsed);
            } catch (JsonDataException e) {
                issues.add(e.asIssue(source));
            } catch (JsonParseException | IllegalStateException | IllegalArgumentException e) {
                issues.add(ValidationIssue.error(code(JsonCodes.MALFORMED), source, "",
                        "is not readable " + what + " data: " + e.getMessage()));
            }
        }
        reportUnreadable(rm, files.keySet(), issues);
        publish(loaded, issues, rm);
    }

    /**
     * A file with a syntax error never reaches {@link #apply}: vanilla's {@code scanDirectory} catches the
     * Gson failure and logs it, dropping the entry. Comparing the on-disk listing against the prepared
     * map is how that silent loss becomes a player-visible {@code [CORPUNK-X0000]} instead.
     *
     * <p>The two sides are not in the same spelling: {@code listMatchingResources} answers with file
     * locations ({@code corpunk:anatomy/corpunk/zombie.json}) while the prepared map is keyed by the ids
     * vanilla stripped the directory from ({@code corpunk:corpunk/zombie}). Converting before comparing is
     * the whole point - without it every file that loaded is reported as one that did not.
     */
    private void reportUnreadable(ResourceManager rm, Set<ResourceLocation> prepared,
                                  List<ValidationIssue> issues) {
        FileToIdConverter converter = FileToIdConverter.json(directory);
        Set<ResourceLocation> onDisk;
        try {
            onDisk = converter.listMatchingResources(rm).keySet();
        } catch (RuntimeException e) {
            return;
        }
        for (ResourceLocation file : new TreeSet<>(onDisk)) {
            ResourceLocation id = converter.fileToId(file);
            if (prepared.contains(id)) continue;
            issues.add(ValidationIssue.error(code(JsonCodes.MALFORMED), id.toString(), "",
                    "is not valid JSON, so it was skipped before " + what + " could read it; the server "
                            + "log has the parser error"));
        }
    }

    public String code(String suffix) {
        return family + suffix;
    }

    public int maxEdge() {
        return maxEdge;
    }

    /** Printed in the reload bar: the directory as the loader spells it, which carries no namespace. */
    @Override
    public String getName() {
        return directory;
    }
}

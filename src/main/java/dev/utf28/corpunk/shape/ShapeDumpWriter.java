package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.shape.BakeProvenance;
import dev.utf28.corpunk.core.volume.ConnectorCell;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.ShapeParser;
import dev.utf28.corpunk.core.volume.Voxel;
import dev.utf28.corpunk.util.JsonText;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Writes a baked {@link LimbShape} back out as a {@code limb_shape} JSON file.
 *
 * <p>The output is a datapack file first and a debug dump second, so the promise it has to keep is that
 * {@code data/ShapeJson} reads it back into the same shape - digest included. That is why geometry is
 * emitted as {@code layers} only: {@code cells} and {@code boxes} are author conveniences, and a file
 * that carries two spellings of one shape invites them to disagree.
 *
 * <p>Byte-for-byte stability matters more here than terseness. A bake is committed, so a diff should show
 * the voxels that moved and nothing else: keys in a fixed order, connectors and tags sorted, LF endings,
 * and nothing that depends on the machine that ran the command.
 */
public final class ShapeDumpWriter {

    /**
     * Where a dump goes, spelled against {@code ShapeLoader.DIRECTORY} rather than imported from it: the
     * writer belongs to the volume layer and must not depend on the loader. This one is the path <em>under
     * {@code data/}</em>, so it carries the namespace the loader does not - vanilla lists
     * {@code data/<namespace>/<ShapeLoader.DIRECTORY>}. {@code ShapeDumpWriterTest} asserts the two halves
     * still spell one tree.
     */
    public static final String DIRECTORY = CP.MODID + "/limb_shape";

    /** Mirrors {@code ShapeJson.SCHEMA}; same reasoning as {@link #DIRECTORY}. */
    public static final int SCHEMA = 1;

    private static final String NL = "\n";

    private ShapeDumpWriter() {
    }

    public static String json(LimbShape shape, BakeProvenance from) {
        List<String> entries = new ArrayList<>();
        entries.add(entry(1, "\"schema_version\": " + SCHEMA));
        entries.add(entry(1, "\"id\": " + string(shape.id())));
        entries.add(entry(1, "\"voxels_per_block\": " + shape.voxelsPerBlock()));
        entries.add(entry(1, "\"anchor\": " + array(shape.anchor())));
        entries.add(layers(shape));
        entries.add(connectors(shape));
        entries.add(forbidden(shape));
        if (from != null) entries.add(derived(from));
        StringBuilder sb = new StringBuilder(256 + shape.cellCount() * 4);
        sb.append('{').append(NL);
        sb.append(String.join("," + NL, entries)).append(NL);
        sb.append('}').append(NL);
        return sb.toString();
    }

    /** {@code layers[z][row]}: z bottom to top, row 0 at the top, characters left to right along +X. */
    private static String layers(LimbShape shape) {
        List<List<String>> layers = ShapeParser.toLayers(shape);
        if (layers.isEmpty()) return entry(1, "\"layers\": []");
        StringBuilder sb = new StringBuilder();
        sb.append(entry(1, "\"layers\": [")).append(NL);
        for (int z = 0; z < layers.size(); z++) {
            List<String> rows = layers.get(z);
            sb.append(indent(2)).append('[').append(NL);
            for (int r = 0; r < rows.size(); r++) {
                sb.append(indent(3)).append(string(rows.get(r)));
                sb.append(r + 1 < rows.size() ? "," : "").append(NL);
            }
            sb.append(indent(2)).append(']');
            sb.append(z + 1 < layers.size() ? "," : "").append(NL);
        }
        sb.append(indent(1)).append(']');
        return sb.toString();
    }

    private static String connectors(LimbShape shape) {
        List<ConnectorCell> cells = new ArrayList<>(shape.connectors());
        if (cells.isEmpty()) return entry(1, "\"connectors\": []");
        cells.sort(Comparator.comparing(ConnectorCell::id));
        List<String> blocks = new ArrayList<>(cells.size());
        for (ConnectorCell c : cells) blocks.add(connector(c));
        return entry(1, "\"connectors\": [") + NL + String.join("," + NL, blocks) + NL + indent(1) + "]";
    }

    private static String connector(ConnectorCell c) {
        List<String> entries = new ArrayList<>();
        entries.add(entry(3, "\"id\": " + string(c.id())));
        entries.add(entry(3, "\"cell\": " + array(c.local())));
        entries.add(entry(3, "\"normal\": " + array(c.normal())));
        entries.add(entry(3, "\"bus\": " + string(c.bus().name().toLowerCase(Locale.ROOT))));
        entries.add(entry(3, "\"pin\": " + string(c.pin().name().toLowerCase(Locale.ROOT))));
        entries.add(entry(3, "\"gauge\": " + string(c.gauge())));
        entries.add(entry(3, "\"channels\": " + c.channels()));
        entries.add(entry(3, "\"tags\": " + inline(new TreeSet<>(c.tags()))));
        StringBuilder sb = new StringBuilder(160);
        sb.append(indent(2)).append('{').append(NL);
        sb.append(String.join("," + NL, entries)).append(NL);
        sb.append(indent(2)).append('}');
        return sb.toString();
    }

    private static String forbidden(LimbShape shape) {
        Set<Integer> sorted = new TreeSet<>(shape.forbiddenOrientations());
        return entry(1, "\"forbidden_orientations\": " + (sorted.isEmpty() ? "[]"
                : sorted.stream().map(String::valueOf).reduce((a, b) -> a + ", " + b).map(s -> "[" + s + "]").orElse("[]")));
    }

    private static String derived(BakeProvenance from) {
        List<String> entries = new ArrayList<>();
        if (from.entityType() != null) entries.add(entry(3, "\"entity_type\": " + string(from.entityType())));
        if (from.part() != null) entries.add(entry(3, "\"part\": " + string(from.part())));
        if (from.pose() != null) entries.add(entry(3, "\"pose\": " + string(from.pose())));
        if (from.tool() != null) entries.add(entry(3, "\"tool\": " + string(from.tool())));
        if (entries.isEmpty()) return entry(1, "\"derived_from\": {}");
        StringBuilder sb = new StringBuilder();
        sb.append(entry(1, "\"derived_from\": {")).append(NL);
        sb.append(String.join("," + NL, entries)).append(NL);
        sb.append(indent(1)).append('}');
        return sb.toString();
    }

    /** A {@code "key": value} line at the given depth, without a trailing comma. */
    private static String entry(int depth, String body) {
        return JsonText.entry(depth, body);
    }

    private static String indent(int depth) {
        return JsonText.indent(depth);
    }

    private static String inline(TreeSet<String> values) {
        if (values.isEmpty()) return "[]";
        List<String> quoted = new ArrayList<>(values.size());
        for (String v : values) quoted.add(string(v));
        return "[" + String.join(", ", quoted) + "]";
    }

    private static String array(Voxel v) {
        return "[" + v.x() + ", " + v.y() + ", " + v.z() + "]";
    }

    /** Hand-rolled so the bytes never depend on a JSON library's escaping or number formatting. */
    private static String string(String raw) {
        return JsonText.string(raw);
    }

    /** {@code data/corpunk/limb_shape/<namespace>/<path>.json}, the location {@code ShapeLoader} scans. */
    public static String relativePath(String shapeId) {
        LimbId id = LimbId.parse(shapeId);
        return "data/" + DIRECTORY + "/" + id.namespace() + "/" + safeFileName(id.path()) + ".json";
    }

    public static Path resolve(Path dataRoot, String shapeId) {
        LimbId id = LimbId.parse(shapeId);
        return dataRoot.resolve(DIRECTORY).resolve(id.namespace())
                .resolve(safeFileName(id.path()) + ".json");
    }

    /**
     * A baked id may carry {@code /} segments, which is what keeps one file per limb readable. Nothing in
     * that path may escape the folder it belongs to, so segments are cleaned and {@code ..} is dropped.
     * The {@code .json} suffix is the caller's, so one spelling of an id cannot become two files.
     */
    private static String safeFileName(String path) {
        String[] segments = path.split("/");
        List<String> kept = new ArrayList<>(segments.length);
        for (String segment : segments) {
            String name = segment.trim().replaceAll("^\\.+$", "").replaceAll("[^A-Za-z0-9._-]", "_");
            if (name.isBlank()) continue;
            kept.add(name);
        }
        return kept.isEmpty() ? "unnamed" : String.join("/", kept);
    }

    /** How many directories, starting at the one handed in, are tried before the dev layout is given up on. */
    private static final int PROJECT_WALK_UP = 4;

    /**
     * Where a dump should go. A Gradle checkout wins, because the whole point of a bake is that it gets
     * committed and read by the server. The checkout is not one fixed depth above the world: a
     * singleplayer save sits at {@code <project>/run/saves/<world>/datapacks} while a dedicated server's
     * world sits at {@code <server>/<world>/datapacks}, so the layout is recognised by walking up rather
     * than by assuming a depth. The walk is bounded - several levels above a server folder is the
     * operator's home directory, and a bake written there would be silently wrong.
     *
     * <p>The checkout's data home is the generated tree (ADR-0007): {@code src/main/resources} holds no
     * shipped JSON any more, so a dump written there would be invisible to {@code processResources} and
     * rejected by {@code LangSyncTest}. A clean tree that never ran {@code runData} is still recognised, by
     * its {@code mods.toml}, and {@link #write} makes the folder it needs.
     *
     * <p>Anywhere else, the world's own datapack folder is the only place the next {@code /reload} will
     * actually look.
     *
     * @param gameDir     the instance or world directory, e.g. {@code <project>/run}
     * @param datapackDir the current world's {@code datapacks} folder, for a live test world
     */
    public static Path suggestRoot(Path gameDir, Path datapackDir) {
        Path walk = gameDir;
        for (int up = 0; walk != null && up < PROJECT_WALK_UP; up++) {
            Path data = walk.resolve("src").resolve("generated").resolve("resources").resolve("data");
            Path manifest = walk.resolve("src").resolve("main").resolve("resources").resolve("META-INF")
                    .resolve("mods.toml");
            if (Files.isDirectory(data) || Files.isRegularFile(manifest)) return data;
            walk = walk.getParent();
        }
        if (datapackDir != null) return datapackDir.resolve("corpunk_bake").resolve("data");
        return gameDir != null ? gameDir.resolve("corpunk").resolve("bake").resolve("data") : null;
    }

    /**
     * Never overwrites by accident: an existing file is reported back instead, because the usual reason a
     * dev re-runs a bake is that the first one looked wrong, and silently replacing it makes the
     * comparison impossible.
     */
    public static Dump write(Path dataRoot, LimbShape shape, BakeProvenance from, boolean overwrite)
            throws IOException {
        Path target = resolve(dataRoot, shape.id());
        String text = json(shape, from);
        if (Files.exists(target) && !overwrite) {
            return new Dump(target, false, shape.digest(), text);
        }
        Path parent = target.getParent();
        if (parent != null) Files.createDirectories(parent);
        Files.writeString(target, text, StandardCharsets.UTF_8);
        return new Dump(target, true, shape.digest(), text);
    }

    /** @param written false when a file was already there and {@code overwrite} was not asked for */
    public record Dump(Path path, boolean written, String digest, String json) {

        public int bytes() {
            return json.getBytes(StandardCharsets.UTF_8).length;
        }
    }
}

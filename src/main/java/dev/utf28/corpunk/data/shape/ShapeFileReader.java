package dev.utf28.corpunk.data.shape;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonIOException;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.data.ValidationIssue;
import dev.utf28.corpunk.shape.ShapeDoc;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * One {@code limb_shape} file, from text to shape. Minecraft-free on purpose: the guarantee that
 * bad data costs one file instead of one reload is only worth something if a test can feed it a
 * broken file without booting a game.
 *
 * <p>Two codes belong to this layer rather than to {@link ShapeDoc}, because they are about the file
 * and not the document: {@code S0015} the text is not JSON, {@code S0020} a field has the wrong JSON
 * type. {@code S0016} (unreadable) is raised by the caller that holds the stream.
 */
public final class ShapeFileReader {

    private ShapeFileReader() {
    }

    /**
     * @param sourceLabel what to blame in the issue, e.g. {@code corpunk:limb_shape/corpunk/arm_left.json}
     * @param maxEdge     per-side cell limit; a datapack may raise it
     */
    public static Optional<LimbShape> fromText(String sourceLabel, String text, int maxEdge, LoadContext ctx) {
        JsonElement root;
        try {
            root = JsonParser.parseString(text);
        } catch (JsonParseException | IllegalStateException e) {
            // Gson reports a syntax error as an unchecked exception (JsonSyntaxException is the
            // usual one, and JsonIOException is its sibling under this same type). Catching the
            // family rather than one leaf is what keeps a typo in one pack from failing the reload.
            ctx.report(ValidationIssue.error("S0015", sourceLabel, null, "malformed JSON: " + e.getMessage()));
            return Optional.empty();
        }
        return fromJson(sourceLabel, root, maxEdge, ctx);
    }

    public static Optional<LimbShape> fromJson(String sourceLabel, JsonElement root, int maxEdge, LoadContext ctx) {
        if (root == null || root.isJsonNull()) {
            ctx.report(ValidationIssue.error("S0015", sourceLabel, null, "file is empty"));
            return Optional.empty();
        }
        if (!root.isJsonObject()) {
            ctx.report(ValidationIssue.error("S0015", sourceLabel, null,
                    "top level value must be an object, found " + root.getClass().getSimpleName()));
            return Optional.empty();
        }
        ShapeDoc doc;
        try {
            doc = docOf(root.getAsJsonObject());
        } catch (UnsupportedOperationException | IllegalStateException | NumberFormatException
                | JsonParseException e) {
            // Gson's accessors throw a different unchecked type per mistake: getAsJsonArray on a
            // primitive is IllegalStateException, getAsInt on "x" is NumberFormatException, on an
            // object UnsupportedOperationException. All of them mean "wrong JSON type", and none of
            // them may escape as a reload failure.
            ctx.report(ValidationIssue.error("S0020", sourceLabel, null,
                    "a field has the wrong JSON type: " + e.getMessage()));
            return Optional.empty();
        }

        ShapeDoc.Outcome outcome = doc.compile(maxEdge);
        ctx.reportAll(outcome.issues());
        return outcome.accepted() ? Optional.ofNullable(outcome.shape()) : Optional.empty();
    }

    /**
     * Read the tree into a document without deciding whether it is usable; that is
     * {@link ShapeDoc#compile(int)}. Kept public so {@code /corpunk shape bake} and datagen emit the
     * same fields the loader reads.
     *
     * <p>Unknown members are ignored, which is what lets {@code derived_from} ride along as provenance.
     */
    public static ShapeDoc docOf(JsonObject json) {
        String id = text(json, "id");
        int schema = integer(json, "schema_version");
        int voxelsPerBlock = integer(json, "voxels_per_block");
        List<Integer> anchor = ints(json, "anchor");

        List<List<String>> layers = new ArrayList<>();
        if (isArray(json, "layers")) {
            for (JsonElement slice : json.getAsJsonArray("layers")) {
                List<String> rows = new ArrayList<>();
                for (JsonElement row : slice.getAsJsonArray()) rows.add(row.getAsString());
                layers.add(rows);
            }
        }
        List<int[]> cells = new ArrayList<>();
        if (isArray(json, "cells")) {
            for (JsonElement c : json.getAsJsonArray("cells")) cells.add(vec(c.getAsJsonArray()));
        }
        List<int[][]> boxes = new ArrayList<>();
        if (isArray(json, "boxes")) {
            for (JsonElement b : json.getAsJsonArray("boxes")) {
                JsonArray pair = b.getAsJsonArray();
                if (pair.size() >= 2) {
                    boxes.add(new int[][]{vec(pair.get(0).getAsJsonArray()), vec(pair.get(1).getAsJsonArray())});
                }
            }
        }

        List<ShapeDoc.Connector> connectors = new ArrayList<>();
        if (isArray(json, "connectors")) {
            for (JsonElement e : json.getAsJsonArray("connectors")) {
                JsonObject c = e.getAsJsonObject();
                List<String> tags = new ArrayList<>();
                if (isArray(c, "tags")) {
                    for (JsonElement t : c.getAsJsonArray("tags")) tags.add(t.getAsString());
                }
                int channels = c.has("channels") ? c.get("channels").getAsInt() : 1;
                connectors.add(new ShapeDoc.Connector(text(c, "id"), ints(c, "cell"), ints(c, "normal"),
                        text(c, "bus"), text(c, "pin"), text(c, "gauge"), channels, tags));
            }
        }
        List<Integer> forbidden = ints(json, "forbidden_orientations");

        return new ShapeDoc(schema, id, voxelsPerBlock, anchor, layers, cells, boxes, connectors,
                forbidden == null ? List.of() : forbidden);
    }

    private static String text(JsonObject json, String key) {
        return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsString() : null;
    }

    private static int integer(JsonObject json, String key) {
        return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsInt() : 0;
    }

    private static boolean isArray(JsonObject json, String key) {
        return json.has(key) && json.get(key).isJsonArray();
    }

    private static List<Integer> ints(JsonObject json, String key) {
        if (!isArray(json, key)) return null;
        List<Integer> out = new ArrayList<>();
        for (JsonElement e : json.getAsJsonArray(key)) out.add(e.getAsInt());
        return out;
    }

    private static int[] vec(JsonArray array) {
        int[] out = new int[array.size()];
        for (int i = 0; i < array.size(); i++) out[i] = array.get(i).getAsInt();
        return out;
    }
}

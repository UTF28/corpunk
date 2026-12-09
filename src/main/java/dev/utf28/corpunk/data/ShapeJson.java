package dev.utf28.corpunk.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.volume.BusKind;
import dev.utf28.corpunk.core.volume.ConnectorCell;
import dev.utf28.corpunk.core.volume.PinKind;
import dev.utf28.corpunk.core.volume.ShapeParser;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Voxel;
import dev.utf28.corpunk.shape.ShapeTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * {@code data/corpunk/limb_shape/<ns>/<name>.json} -> {@link LimbShape}.
 *
 * <p>Anything that would make a shape <i>different</i> rather than merely imperfect is refused here:
 * disconnected cells would break reachability later on, and an over-limit edge would be truncated into
 * another limb. Refusal costs a pack author one edit; guessing costs them a save.
 *
 * <p>The read side accepts all four geometry spellings ({@code layers}, {@code cells}, {@code boxes} and
 * the procedural {@code template} + {@code seed} + {@code noise}); the write side emits {@code layers}
 * only, so bake output stays diffable.
 */
public final class ShapeJson {

    public static final String FAMILY = "S";
    public static final int SCHEMA = 1;

    private static final JsonReader R = new JsonReader(FAMILY);
    private static final Set<String> FIELDS = Set.of("schema_version", "id", "voxels_per_block",
            "layers", "cells", "boxes", "template", "seed", "noise", "anchor", "connectors",
            "forbidden_orientations", "derived_from");
    private static final Set<String> GEOMETRY_KEYS = Set.of("layers", "cells", "boxes", "template");
    /**
     * Precedence when a file declares more than one: the visual format wins because it is the one the
     * write side emits, and a stale {@code cells} block left behind by an editor is the likelier accident.
     * {@code template} comes last because it is the only spelling that is not the geometry itself but a
     * rule for producing it - an author who wrote both meant the explicit one.
     * Declared order rather than alphabetical, so the rule fits in one documented line.
     */
    private static final List<String> GEOMETRY_PRIORITY = List.of("layers", "cells", "boxes", "template");
    private static final Set<String> TEMPLATE_FIELDS = Set.of("kind", "size");
    private static final Set<String> NOISE_FIELDS = Set.of("knockout");
    private static final Set<String> CONNECTOR_FIELDS = Set.of("id", "cell", "normal", "bus", "pin",
            "gauge", "channels", "tags");

    private ShapeJson() {
    }

    public static LimbShape parse(JsonObject root, int maxEdge, List<ValidationIssue> warnings,
                                 String sourceId) {
        int schema = R.integer(root, "schema_version", "", SCHEMA);
        if (schema > SCHEMA) {
            throw R.error(JsonCodes.NEWER_SCHEMA, "/schema_version", "shape format " + schema
                    + " is newer than this build reads (" + SCHEMA + ")");
        }
        String id = R.requireString(root, "id", "");
        try {
            LimbId.parse(id);
        } catch (IllegalArgumentException e) {
            throw R.error(JsonCodes.OUT_OF_RANGE, "/id", "'" + id + "' is not a namespaced id");
        }
        int vpb = R.integer(root, "voxels_per_block", "", CP.DEFAULT_VOXELS_PER_BLOCK);
        if (vpb != CP.DEFAULT_VOXELS_PER_BLOCK) {
            throw R.error(JsonCodes.OUT_OF_RANGE, "/voxels_per_block", "this build bakes at "
                    + CP.DEFAULT_VOXELS_PER_BLOCK + " voxels per block, found " + vpb
                    + " (the pitch is a decision, see docs/adr/0002)");
        }

        String geometryPointer = geometryPointer(root);
        Set<Voxel> cells = geometry(root, geometryPointer, warnings, sourceId);
        Voxel anchor = vector(root.get("anchor"), Voxel.ZERO, "/anchor");
        if (!cells.contains(anchor)) {
            R.warn(warnings, sourceId, JsonCodes.CLAMPED, "/anchor", "anchor " + anchor
                    + " lies outside the meat; normalisation clamps it to the lowest cell");
        }

        LimbShape shape;
        try {
            shape = LimbShape.of(id, cells, anchor, connectors(root, cells, warnings, sourceId), vpb,
                    forbidden(root));
        } catch (IllegalArgumentException e) {
            throw R.error(JsonCodes.OUT_OF_RANGE, "", e.getMessage());
        }

        overLimit(shape.width(), "width", maxEdge, geometryPointer);
        overLimit(shape.height(), "height", maxEdge, geometryPointer);
        overLimit(shape.depth(), "depth", maxEdge, geometryPointer);
        if (shape.cellCount() > maxEdge * maxEdge * maxEdge) {
            throw R.error(JsonCodes.OUT_OF_RANGE, geometryPointer, shape.cellCount() + " cells exceed the "
                    + maxEdge + "^3 grid budget");
        }
        if (!shape.isContiguous()) {
            throw R.error(JsonCodes.NOT_CONTIGUOUS, geometryPointer, "cells are not face-connected, so "
                    + "this is two objects rather than one limb");
        }
        R.warnUnknownKeys(root, "", FIELDS, warnings, sourceId);
        return shape;
    }

    /** So a rejection names the block the author actually wrote, not a guess at one. */
    private static String geometryPointer(JsonObject root) {
        String winner = winner(root);
        return winner == null ? "" : "/" + winner;
    }

    private static String winner(JsonObject root) {
        for (String key : GEOMETRY_PRIORITY) {
            if (R.has(root, key)) return key;
        }
        return null;
    }

    private static Set<Voxel> geometry(JsonObject root, String pointer, List<ValidationIssue> warnings,
                                       String sourceId) {
        String key = winner(root);
        if (key == null) {
            throw R.error(JsonCodes.MISSING, "", "none of layers / cells / boxes / template is present");
        }
        for (String loser : new TreeSet<>(root.keySet())) {
            if (GEOMETRY_KEYS.contains(loser) && !loser.equals(key)) {
                R.warn(warnings, sourceId, JsonCodes.DUPLICATE, "/" + loser, "geometry is declared twice; "
                        + "'" + key + "' wins and '" + loser + "' is ignored");
            }
        }
        try {
            if (key.equals("layers")) {
                return ShapeParser.fromLayers(layers(root.getAsJsonArray("layers"), pointer));
            }
            if (key.equals("cells")) {
                return ShapeParser.fromCells(vectors(root.getAsJsonArray("cells"), pointer));
            }
            if (key.equals("template")) {
                return template(root, pointer, warnings, sourceId);
            }
            return ShapeParser.fromBoxes(boxes(root.getAsJsonArray("boxes"), pointer));
        } catch (IllegalArgumentException e) {
            String message = String.valueOf(e.getMessage());
            throw R.error(message.contains("unknown shape char") ? JsonCodes.UNKNOWN_TOKEN
                    : JsonCodes.EMPTY_GEOMETRY, pointer, message);
        }
    }

    /**
     * The procedural spelling: a rule, a seed and a noise level instead of the cells themselves.
     *
     * <p>The seed is read as an int because that is what a JSON number reliably carries through every
     * editor; {@link ShapeTemplate} widens it, so the whole 32-bit range is still usable and the value a
     * client derives is the value the server derives.
     */
    private static Set<Voxel> template(JsonObject root, String pointer, List<ValidationIssue> warnings,
                                       String sourceId) {
        JsonObject block = R.object(root.get("template"), pointer);
        String kind = R.string(block, "kind", pointer, ShapeTemplate.BOX);
        List<Integer> size = R.intVector(block, "size", pointer, 3);
        if (size == null || size.size() != 3 || size.get(0) < 1 || size.get(1) < 1 || size.get(2) < 1) {
            throw R.error(JsonCodes.OUT_OF_RANGE, R.at(pointer, "size"),
                    "a template needs a size of three positive numbers");
        }
        long seed = R.integer(root, "seed", "", 0);
        double knockout = 0.0;
        if (R.has(root, "noise")) {
            JsonObject noise = R.object(root.get("noise"), "/noise");
            knockout = R.real(noise, "knockout", "/noise", 0.0);
            R.warnUnknownKeys(noise, "/noise", NOISE_FIELDS, warnings, sourceId);
        }
        R.warnUnknownKeys(block, pointer, TEMPLATE_FIELDS, warnings, sourceId);
        return ShapeTemplate.generate(kind, size.get(0), size.get(1), size.get(2), seed, knockout);
    }

    private static List<List<String>> layers(JsonArray array, String pointer) {
        List<List<String>> out = new ArrayList<>(array.size());
        for (int z = 0; z < array.size(); z++) {
            JsonElement layer = array.get(z);
            String ptr = R.at(pointer, z);
            if (!layer.isJsonArray()) {
                throw R.error(JsonCodes.WRONG_TYPE, ptr, "a layer is an array of row strings");
            }
            List<String> rows = new ArrayList<>();
            for (int r = 0; r < layer.getAsJsonArray().size(); r++) {
                JsonElement row = layer.getAsJsonArray().get(r);
                if (!row.isJsonPrimitive() || !row.getAsJsonPrimitive().isString()) {
                    throw R.error(JsonCodes.WRONG_TYPE, R.at(ptr, r), "a row must be a string of . / # / C");
                }
                rows.add(row.getAsString());
            }
            out.add(rows);
        }
        return out;
    }

    private static List<int[]> vectors(JsonArray array, String pointer) {
        List<int[]> out = new ArrayList<>(array.size());
        for (int i = 0; i < array.size(); i++) {
            String ptr = R.at(pointer, i);
            JsonElement el = array.get(i);
            if (!el.isJsonArray() || el.getAsJsonArray().size() != 3) {
                throw R.error(JsonCodes.OUT_OF_RANGE, ptr, "needs [x,y,z]");
            }
            int[] v = new int[3];
            for (int c = 0; c < 3; c++) {
                JsonElement num = el.getAsJsonArray().get(c);
                if (!num.isJsonPrimitive() || !num.getAsJsonPrimitive().isNumber()) {
                    throw R.error(JsonCodes.WRONG_TYPE, R.at(ptr, c), "needs a number");
                }
                v[c] = num.getAsInt();
            }
            out.add(v);
        }
        return out;
    }

    private static List<int[][]> boxes(JsonArray array, String pointer) {
        List<int[][]> out = new ArrayList<>(array.size());
        for (int i = 0; i < array.size(); i++) {
            String ptr = R.at(pointer, i);
            JsonElement el = array.get(i);
            if (!el.isJsonArray() || el.getAsJsonArray().size() != 2) {
                throw R.error(JsonCodes.OUT_OF_RANGE, ptr, "a box needs [min,max]");
            }
            List<int[]> corners = vectors(el.getAsJsonArray(), ptr);
            int[] min = corners.get(0);
            int[] max = corners.get(1);
            for (int c = 0; c < 3; c++) {
                if (min[c] > max[c]) throw R.error(JsonCodes.OUT_OF_RANGE, ptr, "corner " + c + " runs backwards");
            }
            out.add(new int[][]{min, max});
        }
        return out;
    }

    private static Voxel vector(JsonElement el, Voxel fallback, String pointer) {
        if (el == null || el.isJsonNull()) return fallback;
        if (!el.isJsonArray() || el.getAsJsonArray().size() != 3) {
            throw R.error(JsonCodes.OUT_OF_RANGE, pointer, "needs [x,y,z]");
        }
        int[] v = new int[3];
        for (int i = 0; i < 3; i++) v[i] = el.getAsJsonArray().get(i).getAsInt();
        return new Voxel(v[0], v[1], v[2]);
    }

    private static List<ConnectorCell> connectors(JsonObject root, Set<Voxel> cells,
                                                  List<ValidationIssue> warnings, String sourceId) {
        if (!R.has(root, "connectors")) return List.of();
        JsonArray array = R.requireArray(root, "connectors", "");
        List<ConnectorCell> out = new ArrayList<>(array.size());
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < array.size(); i++) {
            String ptr = R.at("/connectors", i);
            JsonObject c = R.object(array.get(i), ptr);
            String id = R.requireString(c, "id", ptr);
            if (!seen.add(id)) {
                throw R.error(JsonCodes.DUPLICATE, R.at(ptr, "id"), "connector '" + id + "' is declared "
                        + "twice, so a mating limb could not say which pin it joined");
            }
            Voxel local = vector(c.get("cell"), null, R.at(ptr, "cell"));
            if (local == null) throw R.error(JsonCodes.MISSING, R.at(ptr, "cell"), "required");
            if (!cells.contains(local)) {
                throw R.error(JsonCodes.OUT_OF_RANGE, R.at(ptr, "cell"), local + " is not a solid cell, "
                        + "so nothing could ever mate with this pin");
            }
            Voxel normal = vector(c.get("normal"), new Voxel(0, 1, 0), R.at(ptr, "normal"));
            if (!isAxisUnit(normal)) {
                throw R.error(JsonCodes.OUT_OF_RANGE, R.at(ptr, "normal"), normal + " must be one step "
                        + "along a single axis, since a diagonal mouth has no mating cell");
            }
            out.add(new ConnectorCell(id, local, normal,
                    R.enumValue(BusKind.class, c, "bus", ptr, BusKind.STRUCTURE),
                    R.enumValue(PinKind.class, c, "pin", ptr, PinKind.NEUTRAL),
                    R.string(c, "gauge", ptr, "corpunk:standard-8"),
                    R.rangedInt(c, "channels", ptr, 1, 16, 1),
                    R.stringSet(c, "tags", ptr)));
            R.warnUnknownKeys(c, ptr, CONNECTOR_FIELDS, warnings, sourceId);
        }
        return out;
    }

    private static boolean isAxisUnit(Voxel v) {
        int nonzero = 0;
        for (int c : new int[]{v.x(), v.y(), v.z()}) {
            if (c != 0) {
                if (Math.abs(c) != 1) return false;
                nonzero++;
            }
        }
        return nonzero == 1;
    }

    private static Set<Integer> forbidden(JsonObject root) {
        if (!R.has(root, "forbidden_orientations")) return Set.of();
        JsonArray array = R.requireArray(root, "forbidden_orientations", "");
        Set<Integer> out = new TreeSet<>();
        for (int i = 0; i < array.size(); i++) {
            String ptr = R.at("/forbidden_orientations", i);
            JsonElement el = array.get(i);
            if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) {
                throw R.error(JsonCodes.WRONG_TYPE, ptr, "needs a number");
            }
            int index = el.getAsInt();
            if (index < 0 || index >= 24) {
                throw R.error(JsonCodes.OUT_OF_RANGE, ptr, index + " is outside the 24 rotations 0..23");
            }
            out.add(index);
        }
        return out;
    }

    private static void overLimit(int edge, String what, int maxEdge, String pointer) {
        if (edge > maxEdge) {
            throw R.error(JsonCodes.OUT_OF_RANGE, pointer, what + " " + edge + " exceeds the configured "
                    + "maximum " + maxEdge + " and is not truncated");
        }
    }
}

package dev.utf28.corpunk.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbId;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * {@code data/corpunk/anatomy/<ns>/<name>.json} -> {@link AnatomySpec}.
 *
 * <p>Unknown fields warn instead of failing; known fields are strict. A pack written for a future build
 * should still load here, which is what {@code schema_version} is for, whereas a misspelt field is the
 * one mistake that changes behaviour silently - so it is reported.
 *
 * <p>Shape references are not resolved here: whether {@code corpunk:arm_left} exists depends on the
 * whole shape table, which is only complete once every file has been read. {@link CorpunkDataRegistry}
 * does that check with the full picture.
 */
public final class AnatomyJson {

    public static final String FAMILY = "A";
    public static final int SCHEMA = 1;
    /** The only bake sources M1 knows; anything else is a typo or an unbaked future feature. */
    static final Set<String> DERIVE_SOURCES = Set.of("collision", "render_model", "procedural");

    private static final JsonReader R = new JsonReader(FAMILY);
    private static final Set<String> FIELDS = Set.of("schema_version", "id", "priority", "target",
            "fallback", "cavity", "parts");
    private static final Set<String> TARGET_FIELDS = Set.of("entity_types", "tag");
    private static final Set<String> CAVITY_FIELDS = Set.of("dims", "connectors");
    private static final Set<String> PART_FIELDS = Set.of("limb", "socket", "shape", "model", "hit_box",
            "base_attributes", "tags", "roll");
    private static final Set<String> SHAPE_FIELDS = Set.of("ref", "derive", "voxels_per_block");
    private static final Set<String> MODEL_FIELDS = Set.of("vanilla", "geckolib");
    private static final Set<String> HIT_FIELDS = Set.of("center", "radius");
    private static final Set<String> ROLL_FIELDS = Set.of("mode", "seed_key", "bounds");

    private AnatomyJson() {
    }

    public static AnatomySpec parse(JsonObject root, int maxEdge, List<ValidationIssue> warnings,
                                   String sourceId) {
        int schema = R.integer(root, "schema_version", "", SCHEMA);
        if (schema > SCHEMA) {
            throw R.error(JsonCodes.NEWER_SCHEMA, "/schema_version", "anatomy format " + schema
                    + " is newer than this build reads (" + SCHEMA + ")");
        }
        String id = R.requireString(root, "id", "");
        idOk(id, "/id");
        int priority = R.integer(root, "priority", "", 0);
        String fallback = R.optionalString(root, "fallback", "", "");

        boolean hasTarget = R.has(root, "target");
        List<String> entityTypes = List.of();
        String tag = null;
        if (hasTarget) {            JsonObject target = R.object(root.get("target"), "/target");
            entityTypes = R.stringList(target, "entity_types", "/target", List.of());
            tag = R.string(target, "tag", "/target", null);
            for (int i = 0; i < entityTypes.size(); i++) {
                idOk(entityTypes.get(i), R.at("/target/entity_types", i));
            }
            if (tag != null && !tag.startsWith("#")) {
                throw R.error(JsonCodes.OUT_OF_RANGE, "/target/tag", "'" + tag + "' must be written as "
                        + "'#namespace:path', because a bare string is indistinguishable from an entity id");
            }
            R.warnUnknownKeys(target, "/target", TARGET_FIELDS, warnings, sourceId);
        }
        if (entityTypes.isEmpty() && tag == null && blank(fallback)) {
            throw R.error(JsonCodes.MISSING, "/target", "no entity_types, no tag and no fallback, so "
                    + "nothing could ever match this spec");
        }

        List<Integer> cavity = List.of(0, 0, 0);
        List<String> cavityConnectors = List.of();
        if (R.has(root, "cavity")) {
            JsonObject c = R.object(root.get("cavity"), "/cavity");
            if (R.has(c, "dims")) {
                List<Integer> dims = R.intVector(c, "dims", "/cavity", 3);
                for (int i = 0; i < dims.size(); i++) {
                    int edge = dims.get(i);
                    if (edge < 0 || edge > maxEdge) {
                        throw R.error(JsonCodes.OUT_OF_RANGE, R.at("/cavity/dims", i), edge
                                + " is outside 0.." + maxEdge + " (0 means this creature stores nothing)");
                    }
                }
                cavity = dims;
            }
            cavityConnectors = R.stringList(c, "connectors", "/cavity", List.of());
            R.warnUnknownKeys(c, "/cavity", CAVITY_FIELDS, warnings, sourceId);
        }

        List<AnatomySpec.LimbSpec> parts = parts(root, warnings, sourceId);
        if (parts.isEmpty() && blank(fallback)) {
            R.warn(warnings, sourceId, JsonCodes.CLAMPED, "/parts", "declares neither parts nor a "
                    + "fallback, so identifying this creature yields nothing");
        }
        R.warnUnknownKeys(root, "", FIELDS, warnings, sourceId);
        return new AnatomySpec(schema, id, priority, new TreeSet<>(entityTypes), tag, fallback, cavity,
                cavityConnectors, parts);
    }

    private static List<AnatomySpec.LimbSpec> parts(JsonObject root, List<ValidationIssue> warnings,
                                                    String sourceId) {
        if (!R.has(root, "parts")) return List.of();
        JsonArray array = R.requireArray(root, "parts", "");
        List<AnatomySpec.LimbSpec> out = new ArrayList<>(array.size());
        Set<BodySocket> sockets = new HashSet<>();
        Set<LimbId> limbs = new HashSet<>();
        for (int i = 0; i < array.size(); i++) {
            String ptr = R.at("/parts", i);
            JsonObject p = R.object(array.get(i), ptr);
            LimbId limb = LimbId.parse(R.requireString(p, "limb", ptr));
            idOk(limb.asString(), R.at(ptr, "limb"));
            BodySocket socket = BodySocket.of(R.requireString(p, "socket", ptr));
            if (!sockets.add(socket)) {
                throw R.error(JsonCodes.DUPLICATE, R.at(ptr, "socket"), "socket '" + socket.id()
                        + "' is declared twice, so grafting would not know which entry to detach");
            }
            if (!limbs.add(limb)) {
                throw R.error(JsonCodes.DUPLICATE, R.at(ptr, "limb"), limb
                        + " is already bound to another socket in this spec");
            }
            ShapeBlock shape = shape(p, ptr, warnings, sourceId);
            ModelBlock model = model(p, ptr, warnings, sourceId);
            HitBlock hit = hit(p, ptr, warnings, sourceId);
            out.add(new AnatomySpec.LimbSpec(limb, socket, shape.ref(), shape.derive(), shape.vpb(),
                    model.vanilla(), model.gecko(), hit.center(), hit.radius(),
                    R.numbers(p, "base_attributes", ptr), R.stringSet(p, "tags", ptr),
                    roll(p, ptr, warnings, sourceId)));
            R.warnUnknownKeys(p, ptr, PART_FIELDS, warnings, sourceId);
        }
        return out;
    }

    /** The {@code shape} block, or the derived-geometry defaults when a pack omits it. */
    private static ShapeBlock shape(JsonObject part, String ptr, List<ValidationIssue> warnings,
                                    String sourceId) {
        if (!R.has(part, "shape")) {
            return new ShapeBlock("", List.of("collision"), CP.DEFAULT_VOXELS_PER_BLOCK);
        }
        String sp = R.at(ptr, "shape");
        JsonObject s = R.object(part.get("shape"), sp);
        String ref = R.optionalString(s, "ref", sp, "");
        if (!ref.isEmpty()) idOk(ref, R.at(sp, "ref"));
        int vpb = R.integer(s, "voxels_per_block", sp, CP.DEFAULT_VOXELS_PER_BLOCK);
        if (vpb != CP.DEFAULT_VOXELS_PER_BLOCK) {
            throw R.error(JsonCodes.OUT_OF_RANGE, R.at(sp, "voxels_per_block"), vpb + " is not "
                    + CP.DEFAULT_VOXELS_PER_BLOCK + "; see docs/adr/0002 for why the grid is fixed");
        }
        R.warnUnknownKeys(s, sp, SHAPE_FIELDS, warnings, sourceId);
        return new ShapeBlock(ref, derive(s, sp, warnings, sourceId), vpb);
    }

    private record ShapeBlock(String ref, List<String> derive, int vpb) {
    }

    private static List<String> derive(JsonObject shape, String ptr, List<ValidationIssue> warnings,
                                       String sourceId) {
        List<String> known = new ArrayList<>();
        for (String token : R.stringList(shape, "derive", ptr, List.of("collision"))) {
            String normalised = token.toLowerCase(Locale.ROOT);
            if (DERIVE_SOURCES.contains(normalised)) known.add(normalised);
            else R.warn(warnings, sourceId, JsonCodes.UNKNOWN_TOKEN, R.at(ptr, "derive"), "'" + token
                    + "' is not a bake source this build knows " + new TreeSet<>(DERIVE_SOURCES));
        }
        return known.isEmpty() ? List.of("collision") : List.copyOf(new TreeSet<>(known));
    }

    private record ModelBlock(List<String> vanilla, String gecko) {
    }

    private static ModelBlock model(JsonObject part, String ptr, List<ValidationIssue> warnings,
                                    String sourceId) {
        if (!R.has(part, "model")) return new ModelBlock(List.of(), null);
        String mp = R.at(ptr, "model");
        JsonObject m = R.object(part.get("model"), mp);
        R.warnUnknownKeys(m, mp, MODEL_FIELDS, warnings, sourceId);
        return new ModelBlock(R.stringList(m, "vanilla", mp, List.of()), R.string(m, "geckolib", mp, null));
    }

    private record HitBlock(List<Double> center, List<Double> radius) {
    }

    /** The arm's ellipsoid is centre plus half-extents, never two corners: rotation must stay exact. */
    private static HitBlock hit(JsonObject part, String ptr, List<ValidationIssue> warnings,
                                String sourceId) {
        if (!R.has(part, "hit_box")) {
            return new HitBlock(List.of(0.0, 0.0, 0.0), List.of(0.2, 0.4, 0.2));
        }
        String hp = R.at(ptr, "hit_box");
        JsonObject h = R.object(part.get("hit_box"), hp);
        List<Double> center = R.has(h, "center") ? R.realVector(h, "center", hp, 3) : List.of(0.0, 0.0, 0.0);
        List<Double> radius = R.has(h, "radius") ? R.realVector(h, "radius", hp, 3) : List.of(0.2, 0.4, 0.2);
        for (int a = 0; a < 3; a++) {
            if (radius.get(a) <= 0.0) {
                throw R.error(JsonCodes.OUT_OF_RANGE, R.at(R.at(hp, "radius"), a),
                        "a hit ellipsoid needs a positive half-extent, found " + radius.get(a));
            }
        }
        R.warnUnknownKeys(h, hp, HIT_FIELDS, warnings, sourceId);
        return new HitBlock(List.copyOf(center), List.copyOf(radius));
    }

    private static AnatomySpec.RollSpec roll(JsonObject part, String ptr, List<ValidationIssue> warnings,
                                             String sourceId) {
        if (!R.has(part, "roll")) return AnatomySpec.RollSpec.fixed();
        String rp = R.at(ptr, "roll");
        JsonObject r = R.object(part.get("roll"), rp);
        String mode = R.string(r, "mode", rp, "fixed");
        if ("random".equalsIgnoreCase(mode)) {
            R.warn(warnings, sourceId, JsonCodes.CLAMPED, R.at(rp, "mode"), "stat rolling is parsed but "
                    + "not rolled until the enchanting milestone, so this limb keeps its fixed attributes");
        }
        Map<String, List<Double>> bounds = new LinkedHashMap<>();
        if (R.has(r, "bounds")) {
            String bp = R.at(rp, "bounds");
            JsonObject b = R.object(r.get("bounds"), bp);
            for (String key : new TreeSet<>(b.keySet())) {
                List<Double> range = R.realVector(b, key, bp, 2);
                if (range.get(0) > range.get(1)) {
                    throw R.error(JsonCodes.OUT_OF_RANGE, R.at(bp, key), key
                            + " rolls an empty range " + range);
                }
                bounds.put(key, range);
            }
        }
        R.warnUnknownKeys(r, rp, ROLL_FIELDS, warnings, sourceId);
        return new AnatomySpec.RollSpec(mode, R.string(r, "seed_key", rp, null), bounds);
    }

    private static void idOk(String raw, String pointer) {
        try {
            LimbId.parse(raw);
        } catch (IllegalArgumentException e) {
            throw R.error(JsonCodes.OUT_OF_RANGE, pointer, "'" + raw + "' is not a usable id: "
                    + e.getMessage());
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}

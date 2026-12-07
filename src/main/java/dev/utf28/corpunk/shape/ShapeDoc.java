package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.volume.BusKind;
import dev.utf28.corpunk.core.volume.ConnectorCell;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Orientation;
import dev.utf28.corpunk.core.volume.PinKind;
import dev.utf28.corpunk.core.volume.ShapeParser;
import dev.utf28.corpunk.core.volume.Voxel;
import dev.utf28.corpunk.data.ValidationIssue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A {@code limb_shape} document exactly as authored on disk, plus the rules that decide whether it
 * may enter the game. The document layer is separate from {@link LimbShape} because a file is
 * allowed to be wrong: {@code LimbShape} throws on bad input, which would turn one typo in a
 * resource pack into a failed reload. {@link #compile(int)} reports instead.
 *
 * <p>Game-free on purpose, so {@code javac} over {@code core/} plus this package still runs the
 * validation offline (see {@code docs/test/测试规范.md} §0).
 */
public record ShapeDoc(int schemaVersion,
                       String id,
                       int voxelsPerBlock,
                       List<Integer> anchor,
                       List<List<String>> layers,
                       List<int[]> cells,
                       List<int[][]> boxes,
                       List<Connector> connectors,
                       List<Integer> forbiddenOrientations) {

    public static final int CURRENT_SCHEMA = 1;

    /** Single-edge cell limit from {@code docs/dev/数据格式.md} §2.2. */
    public static final int MAX_EDGE = 16;

    public static final int DEFAULT_VOXELS_PER_BLOCK = 8;

    /** Above this pitch a single limb is more voxels than any grid can hold. */
    public static final int MAX_VOXELS_PER_BLOCK = 64;

    public static final String DEFAULT_GAUGE = "corpunk:standard-8";

    /**
     * @param bus  {@link BusKind} name as written; unknown names are an error here, not at parse time
     * @param pin  {@link PinKind} name as written
     * @param gauge {@code null} selects {@link #DEFAULT_GAUGE}
     */
    public record Connector(String id, List<Integer> cell, List<Integer> normal,
                            String bus, String pin, String gauge, int channels, List<String> tags) {
    }

    /** The compiled shape, or {@code null} when an ERROR-level issue rejected the file. */
    public record Outcome(LimbShape shape, List<ValidationIssue> issues) {

        public boolean accepted() {
            return shape != null && issues.stream().noneMatch(ValidationIssue::blocks);
        }
    }

    public ShapeDoc {
        layers = layers == null ? List.of() : List.copyOf(layers);
        cells = cells == null ? List.of() : List.copyOf(cells);
        boxes = boxes == null ? List.of() : List.copyOf(boxes);
        connectors = connectors == null ? List.of() : List.copyOf(connectors);
        forbiddenOrientations = forbiddenOrientations == null ? List.of() : List.copyOf(forbiddenOrientations);
    }

    public static ShapeDoc layersOnly(String id, List<List<String>> layers) {
        return new ShapeDoc(CURRENT_SCHEMA, id, DEFAULT_VOXELS_PER_BLOCK, null, layers,
                List.of(), List.of(), List.of(), List.of());
    }

    /**
     * Turn the document into a shape, collecting every reason it may not be used.
     *
     * @param maxEdge per-side cell limit; a datapack may raise it, but see {@link #MAX_EDGE}
     */
    public Outcome compile(int maxEdge) {
        List<ValidationIssue> issues = new ArrayList<>();

        if (schemaVersion != CURRENT_SCHEMA) {
            // A schema we have never seen has unknown field meanings; guessing would store a shape
            // whose digest differs from what a later version computes for the same file.
            return new Outcome(null, List.of(ValidationIssue.error("S0001", id, "/schema_version",
                    "expected schema_version " + CURRENT_SCHEMA + " but found " + schemaVersion)));
        }

        LimbId limbId;
        try {
            limbId = LimbId.parse(id);
        } catch (IllegalArgumentException e) {
            return new Outcome(null, List.of(ValidationIssue.error("S0017", id, "/id", e.getMessage())));
        }
        String source = limbId.asString();

        List<Set<Voxel>> geometries = new ArrayList<>();
        List<String> geometryNames = new ArrayList<>();
        if (!layers.isEmpty()) {
            geometries.add(parse(issues, source, "/layers", () -> ShapeParser.fromLayers(layers), Set.of()));
            geometryNames.add("layers");
        }
        if (!cells.isEmpty()) {
            geometries.add(parse(issues, source, "/cells", () -> ShapeParser.fromCells(cells), Set.of()));
            geometryNames.add("cells");
        }
        if (!boxes.isEmpty()) {
            geometries.add(parse(issues, source, "/boxes", () -> ShapeParser.fromBoxes(boxes), Set.of()));
            geometryNames.add("boxes");
        }
        if (geometryNames.isEmpty()) {
            return new Outcome(null, List.of(ValidationIssue.error("S0002", source, null,
                    "no geometry: layers, cells and boxes are all empty")));
        }
        if (geometryNames.size() > 1) {
            issues.add(ValidationIssue.warn("S0003", source, null,
                    "several geometry sources " + geometryNames + ", using " + geometryNames.get(0)));
        }
        Set<Voxel> geometry = geometries.get(0);
        if (geometry.isEmpty()) {
            // S0004 is already on the list when the parser threw; this only stops the compile.
            return new Outcome(null, issues);
        }

        int vpb = voxelsPerBlock;
        if (vpb < 1) {
            issues.add(ValidationIssue.warn("S0005", source, "/voxels_per_block",
                    "voxels_per_block " + vpb + " is not positive, using " + DEFAULT_VOXELS_PER_BLOCK));
            vpb = DEFAULT_VOXELS_PER_BLOCK;
        } else if (vpb > MAX_VOXELS_PER_BLOCK) {
            issues.add(ValidationIssue.error("S0005", source, "/voxels_per_block",
                    "voxels_per_block " + vpb + " exceeds " + MAX_VOXELS_PER_BLOCK));
        }

        int width = 0;
        int height = 0;
        int depth = 0;
        for (Voxel v : geometry) {
            width = Math.max(width, v.x() + 1);
            height = Math.max(height, v.y() + 1);
            depth = Math.max(depth, v.z() + 1);
        }
        if (width > maxEdge || height > maxEdge || depth > maxEdge) {
            return new Outcome(null, append(issues, ValidationIssue.error("S0006", source, null,
                    "shape is " + width + "x" + height + "x" + depth + ", over the max_edge " + maxEdge)));
        }

        Voxel anchorCell = null;
        if (anchor != null) {
            if (anchor.size() < 3) {
                issues.add(ValidationIssue.warn("S0007", source, "/anchor", "anchor needs 3 components, ignored"));
            } else {
                anchorCell = new Voxel(anchor.get(0), anchor.get(1), anchor.get(2));
                if (!geometry.contains(anchorCell)) {
                    // Legal (a hand rooted at a wrist that was trimmed away), but LimbShape clamps it,
                    // so the authored placement origin the pack sees is not the one stored.
                    issues.add(ValidationIssue.warn("S0007", source, "/anchor",
                            "anchor " + anchorCell + " is not a solid cell; it will be clamped to the shape"));
                }
            }
        }

        List<ConnectorCell> connectorCells = new ArrayList<>();
        Set<String> seenConnectorIds = new HashSet<>();
        for (int i = 0; i < connectors.size(); i++) {
            String pointer = "/connectors/" + i;
            Connector c = connectors.get(i);
            if (c.id() == null || c.id().isBlank()) {
                issues.add(ValidationIssue.error("S0008", source, pointer + "/id", "connector id required"));
                continue;
            }
            if (!seenConnectorIds.add(c.id())) {
                // The digest sorts connector strings, so a duplicate silently rewrites the content hash.
                issues.add(ValidationIssue.error("S0008", source, pointer + "/id",
                        "duplicate connector id " + c.id()));
                continue;
            }
            Voxel local = vector(c.cell(), 3);
            if (local == null) {
                issues.add(ValidationIssue.error("S0009", source, pointer + "/cell",
                        "connector cell needs 3 integer components"));
                continue;
            }
            if (!geometry.contains(local)) {
                issues.add(ValidationIssue.error("S0009", source, pointer + "/cell",
                        "connector cell " + local + " is not a solid cell"));
                continue;
            }
            Voxel normal = vector(c.normal(), 3);
            if (normal == null || !isUnitAxis(normal)) {
                issues.add(ValidationIssue.error("S0010", source, pointer + "/normal",
                        "connector normal must be one of the six unit axes"));
                continue;
            }
            BusKind bus = enumOrNull(BusKind.class, c.bus());
            PinKind pin = enumOrNull(PinKind.class, c.pin());
            if (bus == null || pin == null) {
                issues.add(ValidationIssue.error("S0011", source, pointer,
                        "connector needs a known bus (" + c.bus() + ") and pin (" + c.pin() + ")"));
                continue;
            }
            if (c.channels() < 0) {
                issues.add(ValidationIssue.error("S0012", source, pointer + "/channels",
                        "channels must be >= 0 but was " + c.channels()));
                continue;
            }
            String gauge = c.gauge() == null || c.gauge().isBlank() ? DEFAULT_GAUGE : c.gauge();
            connectorCells.add(new ConnectorCell(c.id(), local, normal, bus, pin, gauge,
                    c.channels(), Set.copyOf(c.tags() == null ? List.of() : c.tags())));
        }

        Set<Integer> forbidden = new HashSet<>();
        for (int i = 0; i < forbiddenOrientations.size(); i++) {
            int index = forbiddenOrientations.get(i);
            if (index < 0 || index >= Orientation.count()) {
                issues.add(ValidationIssue.error("S0013", source, "/forbidden_orientations/" + i,
                        "orientation index " + index + " is outside 0.." + (Orientation.count() - 1)));
            } else {
                forbidden.add(index);
            }
        }

        LimbShape shape;
        try {
            shape = LimbShape.of(limbId.asString(), geometry, anchorCell, connectorCells, vpb, forbidden);
        } catch (IllegalArgumentException e) {
            return new Outcome(null, append(issues,
                    ValidationIssue.error("S0004", source, null, e.getMessage())));
        }

        if (!shape.isContiguous()) {
            issues.add(ValidationIssue.error("S0014", source, null,
                    "shape has " + shape.cellCount() + " cells that are not one 6-connected piece"));
        }
        return new Outcome(shape, issues);
    }

    /** The limit every datapack-authored shape gets unless a config raises it. */
    public Outcome compile() {
        return compile(MAX_EDGE);
    }

    private static Set<Voxel> parse(List<ValidationIssue> issues, String source, String pointer,
                                    GeometryParse body, Set<Voxel> fallback) {
        try {
            return body.get();
        } catch (IllegalArgumentException e) {
            issues.add(ValidationIssue.error("S0004", source, pointer, e.getMessage()));
            return fallback;
        }
    }

    private interface GeometryParse {
        Set<Voxel> get();
    }

    private static Voxel vector(List<Integer> raw, int needed) {
        if (raw == null || raw.size() < needed) return null;
        return new Voxel(raw.get(0), raw.get(1), raw.get(2));
    }

    /** Exactly one non-zero component, which is the only normal a LEGO pin can have. */
    private static boolean isUnitAxis(Voxel v) {
        int nonzero = 0;
        for (int c : new int[]{v.x(), v.y(), v.z()}) {
            if (c != 0) {
                if (c != 1 && c != -1) return false;
                nonzero++;
            }
        }
        return nonzero == 1;
    }

    private static <E extends Enum<E>> E enumOrNull(Class<E> type, String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static List<ValidationIssue> append(List<ValidationIssue> issues, ValidationIssue extra) {
        List<ValidationIssue> all = new ArrayList<>(issues);
        all.add(extra);
        return all;
    }
}

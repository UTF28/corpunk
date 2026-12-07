package dev.utf28.corpunk.data;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.shape.ShapeIndex;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Everything the datapacks said about limbs, plus every reason a file did not make it in.
 *
 * <p>Two independent loaders (shapes and anatomies) publish here, and neither knows which one ran first.
 * So each {@code publish} replaces only its own half and then re-derives the cross-file checks from
 * whatever both halves currently hold - the result is order-independent, and a reload that changes
 * nothing produces the same {@link #digest()}.
 *
 * <p>The swap itself is the point of this class. {@code ShapeIndex} is read while a grid is being
 * restored from NBT, and a reload that cleared the table before refilling it would make every specimen
 * bag in the world report {@code UNKNOWN_SHAPE} for a few hundred milliseconds. Neither map is ever
 * emptied in place: a new {@link Map} is built, then the reference moves.
 *
 * <p>Two files declaring the same id is not an error - it is how a pack overrides the built-in zombie -
 * so the last file in sorted-path order wins and the loser is reported as {@code [CORPUNK-X0011]}.
 * "Last" is deterministic because the loaders iterate resource ids in sorted order.
 */
public final class CorpunkDataRegistry {

    private static final Object LOCK = new Object();
    private static volatile Map<String, LimbShape> shapes = Map.of();
    private static volatile Map<String, AnatomySpec> anatomies = Map.of();
    private static volatile List<ValidationIssue> shapeIssues = List.of();
    private static volatile List<ValidationIssue> anatomyIssues = List.of();
    private static volatile List<ValidationIssue> issues = List.of();
    private static volatile String digest = "empty";

    private CorpunkDataRegistry() {
    }

    public static void publishShapes(Collection<LimbShape> loaded, List<ValidationIssue> fileIssues) {
        synchronized (LOCK) {
            Map<String, LimbShape> next = new TreeMap<>();
            List<ValidationIssue> collected = new ArrayList<>(fileIssues);
            for (LimbShape shape : loaded) {
                LimbShape previous = next.put(shape.id(), shape);
                if (previous != null) {
                    collected.add(ValidationIssue.warn(ShapeJson.FAMILY + JsonCodes.OVERRIDDEN, shape.id(),
                            "", "declared by more than one file, so the last one read wins and the "
                                    + previous + " definition is ignored"));
                }
            }
            shapes = next;
            shapeIssues = List.copyOf(collected);
            ShapeIndex.replace(next);
            recheck();
        }
        CP.log().info("limb shapes: {} loaded, {} issue(s), digest {}", shapes.size(), issues.size(), digest);
    }

    public static void publishAnatomies(Collection<AnatomySpec> loaded, List<ValidationIssue> fileIssues) {
        synchronized (LOCK) {
            Map<String, AnatomySpec> next = new TreeMap<>();
            List<ValidationIssue> collected = new ArrayList<>(fileIssues);
            for (AnatomySpec spec : loaded) {
                AnatomySpec previous = next.put(spec.id(), spec);
                if (previous != null) {
                    collected.add(ValidationIssue.warn(AnatomyJson.FAMILY + JsonCodes.OVERRIDDEN, spec.id(),
                            "", "declared by more than one file, so the last one read wins and the "
                                    + "priority=" + previous.priority() + " definition is ignored"));
                }
            }
            anatomies = next;
            anatomyIssues = List.copyOf(collected);
            recheck();
        }
        CP.log().info("anatomy specs: {} loaded, {} issue(s), digest {}", anatomies.size(), issues.size(),
                digest);
    }

    public static LimbShape shape(String shapeId) {
        return shapeId == null ? null : shapes.get(shapeId);
    }

    /** Id-sorted and immutable; a caller cannot corrupt the live table through this. */
    public static Map<String, LimbShape> shapes() {
        return shapes;
    }

    public static AnatomySpec anatomy(String id) {
        return id == null ? null : anatomies.get(id);
    }

    public static Map<String, AnatomySpec> anatomies() {
        return anatomies;
    }

    public static int shapeCount() {
        return shapes.size();
    }

    public static int anatomyCount() {
        return anatomies.size();
    }

    /**
     * Every problem found in the last reload: per-file failures, duplicate ids, and the cross-file
     * checks. Nothing here stops the game - a file that failed is simply absent from the maps and the
     * rest loaded. That is the contract: a broken compat file must not take a server down.
     */
    public static List<ValidationIssue> issues() {
        return issues;
    }

    /** The subset that skipped a whole file, i.e. what an operator should hear about unasked. */
    public static List<ValidationIssue> errors() {
        List<ValidationIssue> out = new ArrayList<>();
        for (ValidationIssue issue : issues) {
            if (issue.blocks()) out.add(issue);
        }
        return List.copyOf(out);
    }

    public static boolean hasIssues() {
        return !issues.isEmpty();
    }

    /**
     * Stable fingerprint of both tables, printed by {@code /corpunk debug data} and
     * {@code /corpunk anatomy dump}. Two machines with the same packs must agree on this string, which
     * turns "my client shows a different arm" into a checkable fact.
     */
    public static String digest() {
        return digest;
    }

    /** Cross-file rules need both halves, so they re-run after either publish. */
    private static void recheck() {
        List<ValidationIssue> derived = new ArrayList<>();
        for (AnatomySpec spec : anatomies.values()) {
            List<AnatomySpec.LimbSpec> parts = spec.parts();
            for (int i = 0; i < parts.size(); i++) {
                String ref = parts.get(i).shapeRef();
                if (ref == null || ref.isBlank() || shapes.containsKey(ref)) continue;
                derived.add(ValidationIssue.warn(AnatomyJson.FAMILY + JsonCodes.UNKNOWN_REFERENCE, spec.id(),
                        "/parts/" + i + "/shape/ref", "'" + ref + "' is not a limb_shape this server knows,"
                                + " so the limb falls back to derived geometry"));
            }
            String fallback = spec.fallback();
            if (fallback == null || fallback.isBlank()) continue;
            if (!anatomies.containsKey(fallback)) {
                derived.add(ValidationIssue.warn(AnatomyJson.FAMILY + JsonCodes.UNKNOWN_REFERENCE, spec.id(),
                        "/fallback", "'" + fallback + "' is not a loaded anatomy id, so nothing is inherited"));
            }
            if (cycles(spec)) {
                derived.add(ValidationIssue.error(AnatomyJson.FAMILY + JsonCodes.CYCLE, spec.id(), "/fallback",
                        "the fallback chain returns to this spec; resolution stops at the first repeat, so"
                                + " every ancestor past it is unreachable"));
            }
        }
        List<ValidationIssue> all = new ArrayList<>(shapeIssues);
        all.addAll(anatomyIssues);
        all.addAll(derived);
        issues = List.copyOf(all);
        digest = fingerprint();
    }

    private static boolean cycles(AnatomySpec spec) {
        Set<String> visited = new HashSet<>();
        visited.add(spec.id());
        AnatomySpec current = spec;
        while (current != null) {
            String fallback = current.fallback();
            if (fallback == null || fallback.isBlank()) return false;
            AnatomySpec next = anatomies.get(fallback);
            if (next == null) return false;
            if (!visited.add(next.id())) return true;
            current = next;
        }
        return false;
    }

    private static String fingerprint() {
        StringBuilder sb = new StringBuilder(128);
        sb.append('S');
        for (String id : new TreeSet<>(shapes.keySet())) {
            sb.append(id).append('@').append(shapes.get(id).digest()).append(';');
        }
        sb.append("|A");
        for (String id : new TreeSet<>(anatomies.keySet())) {
            AnatomySpec spec = anatomies.get(id);
            sb.append(id).append('#').append(spec.priority()).append('x').append(spec.parts().size())
                    .append('/').append(spec.cavityWidth()).append('x').append(spec.cavityHeight())
                    .append('x').append(spec.cavityDepth()).append(';');
        }
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < sb.length(); i++) {
            h ^= sb.charAt(i);
            h *= 0x100000001b3L;
        }
        return String.format(Locale.ROOT, "%016x", h);
    }

    /**
     * Multi-line block for {@code /corpunk anatomy dump}. The shape digest is printed because it is the
     * only number that proves a client bake and a committed JSON file agree, and because "why does this
     * limb look generic" is almost always answered by the {@code MISSING} on the shape line.
     */
    public static String describe(String anatomyId) {
        AnatomySpec spec = anatomy(anatomyId);
        if (spec == null) return "no corpunk anatomy for " + anatomyId;
        StringBuilder sb = new StringBuilder(256);
        sb.append("anatomy ").append(spec.id()).append('\n');
        sb.append("  priority   = ").append(spec.priority())
                .append("   target = ").append(spec.entityTypes())
                .append(spec.tag() == null ? "" : " tag=" + spec.tag()).append('\n');
        sb.append("  fallback   = ").append(spec.fallback() == null || spec.fallback().isBlank()
                ? "(none)" : spec.fallback()).append('\n');
        sb.append("  cavity     = ").append(spec.cavityWidth()).append('x').append(spec.cavityHeight())
                .append('x').append(spec.cavityDepth()).append('\n');
        List<AnatomySpec.LimbSpec> parts = spec.parts();
        sb.append("  parts      = ").append(parts.size()).append('\n');
        for (int i = 0; i < parts.size(); i++) {
            AnatomySpec.LimbSpec p = parts.get(i);
            LimbShape s = shape(p.shapeRef());
            sb.append("    ").append(i).append(' ').append(p.socket().id()).append(" <- ")
                    .append(p.limb().asString()).append("  shape=")
                    .append(p.shapeRef().isEmpty() ? "(derived " + p.derive() + ")"
                            : s == null ? "MISSING " + p.shapeRef() + " -> derived " + p.derive()
                            : s.id() + " " + s.width() + "x" + s.height() + "x" + s.depth()
                                    + " n=" + s.cellCount() + " digest=" + s.digest())
                    .append('\n');
        }
        return sb.toString().trim();
    }

    /** One line per table entry, for {@code /corpunk debug data}. */
    public static List<String> describe() {
        List<String> out = new ArrayList<>();
        for (LimbShape s : shapes.values()) {
            out.add("shape " + s.id() + " " + s.width() + "x" + s.height() + "x" + s.depth()
                    + " cells=" + s.cellCount() + " pins=" + s.connectors().size() + " " + s.digest());
        }
        for (AnatomySpec spec : anatomies.values()) {
            out.add("anatomy " + spec.id() + " priority=" + spec.priority()
                    + " parts=" + spec.parts().size() + " cavity=" + spec.cavityWidth() + "x"
                    + spec.cavityHeight() + "x" + spec.cavityDepth()
                    + (spec.fallback() == null || spec.fallback().isBlank() ? "" : " fallback=" + spec.fallback()));
        }
        return List.copyOf(out);
    }
}

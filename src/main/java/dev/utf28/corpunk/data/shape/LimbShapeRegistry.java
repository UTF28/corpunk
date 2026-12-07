package dev.utf28.corpunk.data.shape;

import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.data.ValidationIssue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The shape set one reload produced, frozen. Lookups are what
 * {@code IVolumeContainer.shapeOf(String)} and the renderer share, so a snapshot rather than a live
 * map: mid-reload the server must not see a shape list that half-updated.
 *
 * <p>Immutable and safe to hand to any thread. {@link #from(Collection)} is the only place precedence
 * is decided, and it decides it the same way every time: lowest provider priority, then source name.
 */
public final class LimbShapeRegistry {

    public static final LimbShapeRegistry EMPTY = new LimbShapeRegistry(Map.of(), Map.of(), List.of());

    /** One provider's output during a single reload. */
    public record Batch(String source, int priority, Map<String, LimbShape> shapes,
                        List<ValidationIssue> issues) {

        public Batch {
            shapes = shapes == null ? Map.of() : Map.copyOf(shapes);
            issues = issues == null ? List.of() : List.copyOf(issues);
        }
    }

    private final Map<String, LimbShape> byId;
    private final Map<String, String> originOf;
    private final List<ValidationIssue> issues;

    private LimbShapeRegistry(Map<String, LimbShape> byId, Map<String, String> originOf,
                              List<ValidationIssue> issues) {
        this.byId = byId;
        this.originOf = originOf;
        this.issues = issues;
    }

    /**
     * Merge provider output. A tie on priority is broken on the source name, never on iteration
     * order, because two installs with different mod sets must still agree on which shape won.
     */
    public static LimbShapeRegistry from(Collection<Batch> batches) {
        List<Batch> ordered = new ArrayList<>(batches);
        ordered.sort((a, b) -> {
            int byPriority = Integer.compare(a.priority(), b.priority());
            return byPriority != 0 ? byPriority : a.source().compareTo(b.source());
        });

        Map<String, LimbShape> byId = new TreeMap<>();
        Map<String, String> origin = new TreeMap<>();
        List<ValidationIssue> all = new ArrayList<>();
        for (Batch batch : ordered) {
            all.addAll(batch.issues());
            for (Map.Entry<String, LimbShape> e : batch.shapes().entrySet()) {
                if (byId.putIfAbsent(e.getKey(), e.getValue()) == null) {
                    origin.put(e.getKey(), batch.source());
                }
            }
        }
        return new LimbShapeRegistry(Map.copyOf(byId), Map.copyOf(origin), List.copyOf(all));
    }

    /** {@code null} when unknown; callers surface that as {@code UNKNOWN_SHAPE}, they must not guess. */
    public LimbShape get(String id) {
        return id == null ? null : byId.get(id);
    }

    public boolean contains(String id) {
        return byId.containsKey(id);
    }

    public int size() {
        return byId.size();
    }

    /** Sorted, so {@code /corpunk shape list} diffs cleanly between two runs. */
    public List<String> ids() {
        return List.copyOf(byId.keySet());
    }

    public Collection<LimbShape> shapes() {
        return byId.values();
    }

    /** Which provider won this id, for {@code /corpunk shape show}. */
    public String origin(String id) {
        return originOf.get(id);
    }

    public String digestOf(String id) {
        LimbShape shape = byId.get(id);
        return shape == null ? null : shape.digest();
    }

    /** Everything that went wrong across every provider, in provider order. */
    public List<ValidationIssue> issues() {
        return issues;
    }

    public List<ValidationIssue> blockingIssues() {
        List<ValidationIssue> blocking = new ArrayList<>();
        for (ValidationIssue issue : issues) {
            if (issue.blocks()) blocking.add(issue);
        }
        return blocking;
    }
}

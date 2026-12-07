package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.core.volume.LimbShape;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The live registry of {@link ShapeProvider}s, and the place that decides which contributed shape wins.
 *
 * <p>Registration is code, not data, so it happens during mod construction - before any reload. That is
 * also why nothing here is static-final-and-frozen: a datapack reload must see the providers that are
 * installed now, and a provider that arrives after the first reload still has to be able to speak up on
 * the next {@code /reload}.
 *
 * <p>Ordering is {@code (priority desc, source asc)} rather than registration order, because registration
 * order between two mods depends on Forge's load order, which no author can read from their own log.
 */
public final class ShapeProviders {

    private static final List<ShapeProvider> PROVIDERS = new ArrayList<>();

    private ShapeProviders() {
    }

    public static void register(ShapeProvider provider) {
        if (provider == null || provider.source() == null || provider.source().isBlank()) {
            CP.log().warn("ignoring a limb shape provider with no source name");
            return;
        }
        synchronized (PROVIDERS) {
            PROVIDERS.removeIf(existing -> existing.source().equals(provider.source()));
            PROVIDERS.add(provider);
        }
        CP.log().info("limb shape provider '{}' registered at priority {}", provider.source(),
                provider.priority());
    }

    public static List<ShapeProvider> all() {
        synchronized (PROVIDERS) {
            List<ShapeProvider> sorted = new ArrayList<>(PROVIDERS);
            sorted.sort(Comparator.comparingInt(ShapeProvider::priority).reversed()
                    .thenComparing(ShapeProvider::source));
            return sorted;
        }
    }

    public static int size() {
        synchronized (PROVIDERS) {
            return PROVIDERS.size();
        }
    }

    /** Test and datagen seam: a reload must not inherit shapes from a previous test's provider. */
    public static void clear() {
        synchronized (PROVIDERS) {
            PROVIDERS.clear();
        }
    }

    /**
     * What the providers want added, already filtered. A shape that the grid could never hold is dropped
     * here with a warning instead of reaching {@code CorpunkDataRegistry}, which is the same deal the file
     * loader makes with a malformed JSON - one bad contribution costs that contribution only.
     */
    public static Contribution collect(ShapeProvider.Context context) {
        Map<String, LimbShape> accepted = new TreeMap<>();
        Map<String, String> claimedBy = new HashMap<>();
        List<String> warnings = new ArrayList<>();
        for (ShapeProvider provider : all()) {
            Map<String, LimbShape> given;
            try {
                given = provider.provide(context);
            } catch (RuntimeException e) {
                warnings.add("provider '" + provider.source() + "' threw " + e.getClass().getSimpleName()
                        + ": " + e.getMessage());
                continue;
            }
            if (given == null) continue;
            for (Map.Entry<String, LimbShape> entry : new TreeMap<>(given).entrySet()) {
                LimbShape shape = entry.getValue();
                String problem = check(provider, entry.getKey(), shape, context);
                if (problem != null) {
                    warnings.add(problem);
                    continue;
                }
                String winner = claimedBy.get(shape.id());
                if (winner != null) {
                    // Providers arrive strongest first, so the one already in the map is the one that keeps
                    // the id; a later claim has to be reported by the winner's name, not the loser's.
                    warnings.add("shape '" + shape.id() + "' was also contributed by '"
                            + provider.source() + "'; '" + winner + "' wins on priority");
                    continue;
                }
                accepted.put(shape.id(), shape);
                claimedBy.put(shape.id(), provider.source());
            }
        }
        return new Contribution(accepted, warnings);
    }

    /** The checks a file goes through too, so an imported shape cannot be weaker than a written one. */
    private static String check(ShapeProvider provider, String key, LimbShape shape,
                                ShapeProvider.Context context) {
        String who = "provider '" + provider.source() + "'";
        if (shape == null) return who + " mapped '" + key + "' to no shape";
        if (key == null || !key.equals(shape.id())) {
            return who + " listed shape '" + shape.id() + "' under the key '" + key + "'";
        }
        if (shape.voxelsPerBlock() != CP.DEFAULT_VOXELS_PER_BLOCK) {
            return who + " bakes '" + shape.id() + "' at " + shape.voxelsPerBlock() + " voxels per block, "
                    + "but this build places at " + CP.DEFAULT_VOXELS_PER_BLOCK;
        }
        if (Math.max(shape.width(), Math.max(shape.height(), shape.depth())) > context.maxEdge()) {
            return who + " contributed '" + shape.id() + "' which is " + shape.width() + "x"
                    + shape.height() + "x" + shape.depth() + ", past the " + context.maxEdge()
                    + " cell grid limit";
        }
        if (!shape.isContiguous()) {
            return who + " contributed '" + shape.id() + "' in pieces, so it is not one limb";
        }
        return null;
    }

    /** @param shapes keyed by shape id, already the winner among providers */
    public record Contribution(Map<String, LimbShape> shapes, List<String> warnings) {

        public Contribution {
            shapes = shapes == null ? Map.of() : new TreeMap<>(shapes);
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
        }

        public boolean isEmpty() {
            return shapes.isEmpty() && warnings.isEmpty();
        }
    }
}

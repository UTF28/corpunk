package dev.utf28.corpunk.data.shape;

import dev.utf28.corpunk.core.volume.LimbShape;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Where the running game reads shapes from, and where outside mods add their own.
 *
 * <p>The snapshot is swapped whole. A reload happens while the server is still ticking on some
 * frames, and a partially cleared map would surface as {@code UNKNOWN_SHAPE} on a shape that
 * loaded fine one tick earlier.
 */
public final class CorpunkShapes {

    private static final List<ShapeProvider> PROVIDERS = new CopyOnWriteArrayList<>();
    private static final AtomicReference<LimbShapeRegistry> CURRENT =
            new AtomicReference<>(LimbShapeRegistry.EMPTY);

    static {
        // The datapack channel is always present; priorities below 0 let another provider override it.
        PROVIDERS.add(new JsonShapeProvider());
    }

    /**
     * Add a source of shapes. Call this from the mod bus during setup, before the first reload, or
     * the next {@code /reload} is when it takes effect.
     */
    public static void addProvider(ShapeProvider provider) {
        if (provider != null) PROVIDERS.add(provider);
    }

    /** Snapshot of the registered providers, in registration order. */
    public static List<ShapeProvider> providers() {
        return List.copyOf(PROVIDERS);
    }

    public static LimbShapeRegistry current() {
        return CURRENT.get();
    }

    /** {@code null} for an unknown id, which is the {@code UNKNOWN_SHAPE} signal. */
    public static LimbShape get(String shapeId) {
        return CURRENT.get().get(shapeId);
    }

    public static void publish(LimbShapeRegistry registry) {
        CURRENT.set(registry == null ? LimbShapeRegistry.EMPTY : registry);
    }

    /** Used by tests and by a data-driven reload that must not leave stale shapes behind. */
    public static void reset() {
        CURRENT.set(LimbShapeRegistry.EMPTY);
    }

    private CorpunkShapes() {
    }
}

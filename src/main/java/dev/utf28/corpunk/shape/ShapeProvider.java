package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.volume.LimbShape;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.Map;
import java.util.function.Consumer;

/**
 * A non-file route into {@link ShapeIndex}: another mod, or corpunk's own model bake, hands over shapes
 * at reload time instead of shipping JSON.
 *
 * <p>This exists because a bake is only half a story. The client is the place that can see a model, so
 * the volume of a foreign mob's arm has to be produced there and shipped to the server; writing it to a
 * pack file is the committed form, and a provider is the live form for shapes nobody wants to author.
 *
 * <p>A provider contributes shapes, never rules: placement, sizing and validation all run exactly as they
 * do for a file, which is what keeps "imported by code" from becoming a second set of semantics.
 */
public interface ShapeProvider {

    /**
     * Ordering when two providers name the same shape id; higher wins. Files are outside this contest -
     * a {@code limb_shape} JSON on disk always beats a contributed shape, so a pack can pin a volume
     * that a mod would otherwise guess.
     */
    int priority();

    /** Printed in the reload warning, so a bad shape points at whoever contributed it. */
    String source();

    /**
     * Called once per reload, on the server thread, after the pack files have been read.
     *
     * @param context pitch and edge limits the shapes must respect, plus the resource view to read from
     */
    Map<String, LimbShape> provide(ShapeProvider.Context context);

    /**
     * @param maxEdge    the same grid limit {@code ShapeLoader} enforces on files
     * @param resources  the pack view for this reload, for a provider that reads its own assets
     * @param warn       append-only human-readable notes; the loader turns them into validation issues
     */
    record Context(int maxEdge, ResourceManager resources, Consumer<String> warn) {

        public Context {
            if (maxEdge < 1) throw new IllegalArgumentException("maxEdge must be >= 1");
        }

        public void warn(String message) {
            if (warn != null && message != null) warn.accept(message);
        }

        /** Providers that build geometry from code have nothing to read, and nothing to warn about. */
        public static Context offline(int maxEdge) {
            return new Context(maxEdge, null, message -> {
            });
        }
    }
}

package dev.utf28.corpunk.data.shape;

import dev.utf28.corpunk.core.volume.LimbShape;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.Map;

/**
 * Somewhere limb shapes come from. Datapack JSON, the {@code /corpunk shape bake} output and other
 * mods' models all arrive through this one door, so content can be authored without touching code.
 *
 * <p>Lower {@link #priority()} wins when two providers offer the same shape id, which matches how
 * {@code AnatomySpec.comparePriority} lets a pack override vanilla with {@code -10}.
 */
public interface ShapeProvider {

    int priority();

    /** Label used in validation issues and {@code /corpunk shape show}, e.g. {@code corpunk:datapack}. */
    String source();

    /** Shape id to shape. Report anything that went wrong into {@code ctx} instead of throwing. */
    Map<String, LimbShape> provide(ResourceManager rm, LoadContext ctx);
}

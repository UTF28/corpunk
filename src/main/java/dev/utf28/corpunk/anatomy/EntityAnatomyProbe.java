package dev.utf28.corpunk.anatomy;

import dev.utf28.corpunk.core.anatomy.FallbackFactory;
import dev.utf28.corpunk.data.CorpunkDataRegistry;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Reads a live entity and hands {@link AnatomyIndex} the three facts it needs: which type, which tags,
 * how big.
 *
 * <p>The level is deliberately not a parameter, even though plan §6.4 sketches
 * {@code detect(ServerLevel, Entity)}: entity type tags live on the built-in registry holder, so there is
 * no per-level state to read. Adding the parameter would only invite callers to assume the answer depends
 * on the dimension, which it does not.
 *
 * <p>Dimensions come from {@link EntityType#getDimensions()}, not {@code entity.getBoundingBox()}. A
 * crouching player, a slime mid-squish and a mob standing in powder snow all have a shorter box, and
 * their legs do not get shorter - the anatomy of a body must not change when it bends.
 */
public final class EntityAnatomyProbe {

    private EntityAnatomyProbe() {
    }

    public static AnatomyIndex.Result detect(Entity entity) {
        if (entity == null) throw new IllegalArgumentException("no entity to identify");
        return detect(entity.getType());
    }

    /** Split out so {@code /corpunk identify} and a spawn-time hook can share one path. */
    public static AnatomyIndex.Result detect(EntityType<?> type) {
        return AnatomyIndex.resolve(idOf(type),
                EntityTypeTags.matching(type, EntityTypeTags.referenced(
                        CorpunkDataRegistry.anatomies().values())), boxOf(type));
    }

    /** {@code minecraft:cow} - the exact spelling {@code target.entity_types} uses. */
    public static String idOf(EntityType<?> type) {
        // ForgeRegistries rather than BuiltInRegistries: the built-in fields are @Deprecated in 1.20.1.
        return ForgeRegistries.ENTITY_TYPES.getKey(type).toString();
    }

    /** Minecraft hitboxes are square in X/Z, so depth follows width until a model says otherwise. */
    public static FallbackFactory.Box boxOf(EntityType<?> type) {
        EntityDimensions dimensions = type.getDimensions();
        return FallbackFactory.Box.of(dimensions.width, dimensions.height, dimensions.width);
    }
}

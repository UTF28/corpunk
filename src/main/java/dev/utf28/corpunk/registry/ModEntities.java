package dev.utf28.corpunk.registry;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.corpse.CorpseEntity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import javax.annotation.Nullable;

/**
 * The one entity corpunk owns: a body left behind by a death.
 *
 * <p>{@link MobCategory#MISC} rather than {@code CREATURE} because the category is what the despawn
 * machinery and the per-category spawn cap key off, and a corpse is neither alive nor capped - an undead
 * horde must not be able to delete the evidence by pushing a body past the cull. MISC is also what item
 * frames and boats use, which is the right company for a prop.
 *
 * <p>The builder deliberately omits {@code noSummon()}. Vanilla treats a summonable type as content, but
 * here {@code /summon corpunk:corpse} is how an operator reproduces a decay report without finding a zombie,
 * and a corpse that refuses to be summoned makes {@code millisLastBatch} untestable in a live world.
 *
 * <p>{@code sized(0.9, 0.5)} is the footprint of a body lying flat: wider than a standing player because a
 * torso spreads, short because it no longer stands. That box is what the M1 placeholder renderer draws and
 * what the改装 GUI will later derive its 占位 volume from, so it is a gameplay number, not cosmetics.
 * 1.20.1 has no {@code eyeHeight} builder method, so nothing here tries to set one.
 *
 * <p>{@code fireImmune()} keeps a body out of the reach of lava and arrows; combined with
 * {@code CorpseEntity#hurt} declining damage, the only ways a corpse leaves the world are {@code /kill}, an
 * operator's tool, and the void - which is the set {@code CorpseEntity#remove} is allowed to react to.
 */
public final class ModEntities {

    /** Registry path for the corpse; also the lang key suffix. */
    public static final String CORPSE = "corpse";

    /** {@code corpunk:corpse} - the spelling logs, reports and datapacks use. */
    public static final String CORPSE_ID = CP.MODID + ":" + CORPSE;

    private ModEntities() {
    }

    public static void register(IEventBus modBus) {
        Holder.TYPES.register(modBus);
    }

    /** Null before {@code RegisterEvent} has run: a death that early has nothing to spawn, and says so. */
    @Nullable
    public static EntityType<CorpseEntity> corpseType() {
        return Holder.CORPSE.isPresent() ? Holder.CORPSE.get() : null;
    }

    /** Built on first use so a plain {@code ./gradlew test} can ask for the id without a mod environment. */
    private static final class Holder {

        private static final DeferredRegister<EntityType<?>> TYPES =
                DeferredRegister.create(ForgeRegistries.Keys.ENTITY_TYPES, CP.MODID);

        private static final RegistryObject<EntityType<CorpseEntity>> CORPSE =
                TYPES.register(ModEntities.CORPSE, () -> EntityType.Builder
                        .<CorpseEntity>of(CorpseEntity::new, MobCategory.MISC)
                        .sized(0.9f, 0.5f)
                        .clientTrackingRange(4)
                        .updateInterval(20)
                        .fireImmune()
                        .build(ModEntities.CORPSE));

        private Holder() {
        }
    }
}

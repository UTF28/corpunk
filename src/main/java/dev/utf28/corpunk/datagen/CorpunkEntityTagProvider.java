package dev.utf28.corpunk.datagen;

import dev.utf28.corpunk.CP;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.PackOutput;
import net.minecraft.data.tags.EntityTypeTagsProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraftforge.common.data.ExistingFileHelper;

import java.util.concurrent.CompletableFuture;

/**
 * Emits {@code data/corpunk/tags/entity_types/**}. These are the tags {@code AnatomyJson}'s
 * {@code target.tag} field points at, so a misspelt tag name here is not a cosmetic problem - an anatomy
 * spec whose tag never resolves simply stops matching entities and the mod reports nothing.
 *
 * <p>Authoring the tags next to the specs is the reason this exists. A pack that adds a humanoid mob only
 * needs to extend the tag, and {@code /corpunk identify} picks it up without a mod update.
 */
public final class CorpunkEntityTagProvider extends EntityTypeTagsProvider {

    /** {@code #corpunk:humanoid} - anything the generic anatomy should be able to wear or lose limbs from. */
    public static final TagKey<EntityType<?>> HUMANOID = key("humanoid");

    /** {@code #corpunk:undead_humanoid} - the corpse-farm population. */
    public static final TagKey<EntityType<?>> UNDEAD_HUMANOID = key("undead_humanoid");

    /** {@code fromNamespaceAndPath}, because 1.20.1 deprecates both {@code ResourceLocation} ctors. */
    private static TagKey<EntityType<?>> key(String path) {
        return TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath(CP.MODID, path));
    }

    public CorpunkEntityTagProvider(PackOutput output,
                                    CompletableFuture<HolderLookup.Provider> lookup,
                                    ExistingFileHelper files) {
        super(output, lookup, CP.MODID, files);
    }

    @Override
    protected void addTags(HolderLookup.Provider lookup) {
        tag(HUMANOID).add(EntityType.PLAYER, EntityType.VILLAGER, EntityType.WANDERING_TRADER);
        tag(UNDEAD_HUMANOID).add(EntityType.ZOMBIE, EntityType.HUSK, EntityType.DROWNED,
                EntityType.ZOMBIE_VILLAGER);
    }

    @Override
    public String getName() {
        return "Corpunk Entity Tags";
    }
}

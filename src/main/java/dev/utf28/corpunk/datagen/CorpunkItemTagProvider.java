package dev.utf28.corpunk.datagen;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.menu.ToolSlots;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.PackOutput;
import net.minecraft.data.tags.TagsProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.data.ExistingFileHelper;

import java.util.concurrent.CompletableFuture;

/**
 * Emits {@code data/corpunk/tags/items/**}, of which M1 has exactly one entry: the specimen bag's tool
 * whitelist.
 *
 * <p><b>It is empty on purpose.</b> M1 ships no tool item at all, so nothing this mod makes can enter the
 * bar; what the tag exists for is the pack that wants its own scalpel in there. Shipping the file with an
 * empty {@code values} array is the difference between "a pack can add tools" and "a pack would have to
 * replace a tag it cannot see" - and an absent tag is silently empty anyway, which would make the whole
 * whitelist indistinguishable from a mistake.
 *
 * <p>The path comes from {@link ToolSlots#BAG_TOOLS_PATH} rather than being spelled again here: a tag
 * whose file and runtime key disagree is empty in the game and nobody finds out until a player tries to
 * store a tool.
 *
 * <p>Extends {@code TagsProvider<Item>} rather than {@code ItemTagsProvider} because the latter copies
 * every block tag into the item namespace and would need a block-tag provider that does not exist here.
 */
public final class CorpunkItemTagProvider extends TagsProvider<Item> {

    public CorpunkItemTagProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> lookup,
                                  ExistingFileHelper files) {
        super(output, Registries.ITEM, lookup, CP.MODID, files);
    }

    @Override
    protected void addTags(HolderLookup.Provider lookup) {
        tag(TagKey.create(Registries.ITEM,
                ResourceLocation.fromNamespaceAndPath(CP.MODID, ToolSlots.BAG_TOOLS_PATH)));
    }

    @Override
    public String getName() {
        return "Corpunk Item Tags";
    }
}

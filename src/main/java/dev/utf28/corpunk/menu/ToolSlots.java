package dev.utf28.corpunk.menu;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.volume.VolumeNbt;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The tool bar: nine slots that take up no volume at all.
 *
 * <p><b>Zero volume is the whole point.</b> A scalpel or a manual is not a limb, so it has no
 * {@code LimbInstance}, no shape and no cell; forcing it into the grid would either invent a geometry for
 * it or eat the space a limb needs. The bar is therefore a plain {@code SimpleContainer} next to the
 * pile, and membership is a datapack whitelist rather than an item class - a pack can decide what counts
 * as a tool without this mod shipping a tool.
 *
 * <p><b>It lives under {@code corpunk_volume} and is not owned by the volume codec.</b> One bag stays one
 * document, but {@code VolumeNbt} neither reads nor writes this key, and {@code StackVolumeStore} carries
 * it across a container write so an accepted grid edit cannot empty the bar.
 */
public final class ToolSlots extends SimpleContainer {

    /** One row of nine: enough for a kit, and it fits the chest texture the screen already draws. */
    public static final int SLOT_COUNT = 9;

    /** {@code corpunk_volume.Tools}; the menu owns it, the volume codec only preserves it. */
    public static final String KEY_TOOLS = VolumeNbt.F_TOOLS;

    /** The whitelist's path under {@code #corpunk}; datagen writes the file from this constant. */
    public static final String BAG_TOOLS_PATH = "bag_tools";

    /**
     * The whitelist: an item not in this tag is refused, whatever it is.
     *
     * <p>{@code TagKey.create} rather than {@code ItemTags.create}, which would initialise every vanilla
     * item tag just to build one key of ours.
     */
    public static final TagKey<Item> TOOLS = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(CP.MODID, BAG_TOOLS_PATH));

    private static final String F_SLOT = "Slot";

    public ToolSlots() {
        super(SLOT_COUNT);
    }

    public static boolean isTool(ItemStack stack) {
        return !stack.isEmpty() && stack.is(TOOLS);
    }

    /**
     * Replaces the bar with what the document holds. An entry naming a slot outside the bar is dropped
     * rather than clamped: a hand-edited or older document must not be able to smuggle a stack into a
     * slot that does not exist.
     */
    public void loadFrom(CompoundTag volumeTag) {
        clearContent();
        if (volumeTag == null || !volumeTag.contains(KEY_TOOLS, Tag.TAG_LIST)) return;
        ListTag entries = volumeTag.getList(KEY_TOOLS, Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            int slot = entry.getInt(F_SLOT);
            if (slot < 0 || slot >= SLOT_COUNT) continue;
            ItemStack stack = ItemStack.of(entry);
            // A tag can be withdrawn by a datapack between saves, so membership is re-checked on load.
            if (isTool(stack)) setItem(slot, stack);
        }
    }

    /** An empty bar removes the key rather than writing an empty list, so an untouched bag stays clean. */
    public void saveTo(CompoundTag volumeTag) {
        if (volumeTag == null) return;
        ListTag entries = new ListTag();
        for (int i = 0; i < SLOT_COUNT; i++) {
            ItemStack stack = getItem(i);
            if (stack.isEmpty()) continue;
            CompoundTag entry = new CompoundTag();
            entry.putInt(F_SLOT, i);
            stack.save(entry);
            entries.add(entry);
        }
        if (entries.isEmpty()) volumeTag.remove(KEY_TOOLS);
        else volumeTag.put(KEY_TOOLS, entries);
    }
}

package dev.utf28.corpunk.registry;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.item.LimbItem;
import dev.utf28.corpunk.item.SpecimenBagItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * The only place corpunk items are constructed and named. Keeping registration here rather than in
 * {@code Corpunk} is what lets the item, block-entity and attribute lines add entries without the
 * mod entry point growing, which plan §9 freezes at six lines.
 *
 * <p>Field names are the registry ids ({@code SPECIMEN_BAG} -&gt; {@code corpunk:specimen_bag}), which
 * is the convention the datagen models, lang keys and loot tables are all generated against.
 */
public final class ModItems {

    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.Keys.ITEMS, CP.MODID);

    public static final RegistryObject<Item> SPECIMEN_BAG =
            ITEMS.register("specimen_bag", SpecimenBagItem::new);

    /** One entry for every limb: which limb a stack is comes from its {@code corpunk_limb} tag. */
    public static final RegistryObject<Item> LIMB = ITEMS.register("limb", LimbItem::new);

    private ModItems() {
    }

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
    }
}

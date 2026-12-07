package dev.utf28.corpunk.registry;

import dev.utf28.corpunk.CP;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * The only place mod items are created. Items stay plain {@link Item}s until a behaviour needs a
 * subclass — an item that only carries NBT does not need a class, and every subclass is a future
 * registry-contract change.
 */
public final class CorpunkItems {

    private static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.Keys.ITEMS, CP.MODID);

    /** The volume container of the core loop (`docs/design/玩法总纲.md` §2): limbs go in, nothing spawns. */
    public static final RegistryObject<Item> SPECIMEN_BAG =
            ITEMS.register("specimen_bag",
                    () -> new Item(new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.UNCOMMON)));

    /** A limb that has been cut out of a corpse but not yet placed in a container. */
    public static final RegistryObject<Item> HARVESTED_LIMB =
            ITEMS.register("harvested_limb",
                    () -> new Item(new Item.Properties().stacksTo(16)));

    private CorpunkItems() {
    }

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
    }
}

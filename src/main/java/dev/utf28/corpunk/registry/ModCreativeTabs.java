package dev.utf28.corpunk.registry;

import dev.utf28.corpunk.CP;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/**
 * The creative page for corpunk items. Forge 1.20.1 has no {@code ForgeRegistries.Keys} entry for
 * tabs, so this registers into the vanilla {@link Registries#CREATIVE_MODE_TAB} key.
 *
 * <p>The page lists the two items the tester needs by hand: the bag that carries an unplaced volume, and
 * one empty limb. Limbs with data are not listed - {@code /corpunk limb give} is the supported way to get
 * one, because a creative-stack limb has no {@code Origin} and no anatomy to be read against.
 */
public final class ModCreativeTabs {

    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, CP.MODID);

    public static final RegistryObject<CreativeModeTab> MAIN = TABS.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.corpunk"))
                    .icon(() -> new ItemStack(ModItems.SPECIMEN_BAG.get()))
                    .displayItems((params, output) -> {
                        output.accept(ModItems.SPECIMEN_BAG.get());
                        output.accept(ModItems.LIMB.get());
                    })
                    .withSearchBar()
                    .build());

    private ModCreativeTabs() {
    }

    public static void register(IEventBus modBus) {
        TABS.register(modBus);
    }
}

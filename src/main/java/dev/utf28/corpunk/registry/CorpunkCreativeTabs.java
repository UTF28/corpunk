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
 */
public final class CorpunkCreativeTabs {

    private static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, CP.MODID);

    public static final RegistryObject<CreativeModeTab> MAIN = TABS.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.corpunk"))
                    .icon(() -> new ItemStack(CorpunkItems.SPECIMEN_BAG.get()))
                    .displayItems((params, output) -> {
                        output.accept(CorpunkItems.SPECIMEN_BAG.get());
                        output.accept(CorpunkItems.HARVESTED_LIMB.get());
                    })
                    .withSearchBar()
                    .build());

    private CorpunkCreativeTabs() {
    }

    public static void register(IEventBus modBus) {
        TABS.register(modBus);
    }
}

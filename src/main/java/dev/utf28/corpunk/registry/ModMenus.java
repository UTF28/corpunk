package dev.utf28.corpunk.registry;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.menu.VolumeMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * One menu type, registered the Forge way.
 *
 * <p>{@code IForgeMenuType.create} is what lets a {@code MenuType} be built from a plain lambda: vanilla's own
 * constructor is private and registers through a static table, so going around Forge means either reflection or
 * a mixin for something the loader already exposes.
 *
 * <p>The client-side factory ignores its {@code FriendlyByteBuf} on purpose. The menu's only mutable state is
 * the loose pile of the bag the opener is holding, and both sides can resolve that from the player - so there is
 * nothing worth serialising at open time, and no chance of the client showing a snapshot the server has moved on
 * from. Edits arrive later through {@code VolumeEditCoordinator}, with its revision guard intact.
 */
public final class ModMenus {

    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(ForgeRegistries.Keys.MENU_TYPES, CP.MODID);

    public static final RegistryObject<MenuType<VolumeMenu>> SPECIMEN_BAG = MENUS.register("specimen_bag",
            () -> IForgeMenuType.create((windowId, inv, buf) -> new VolumeMenu(windowId, inv)));

    private ModMenus() {
    }

    public static void register(IEventBus modBus) {
        MENUS.register(modBus);
    }
}

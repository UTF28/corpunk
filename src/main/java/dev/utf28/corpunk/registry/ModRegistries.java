package dev.utf28.corpunk.registry;

import net.minecraftforge.eventbus.api.IEventBus;

/**
 * Every corpunk registry, registered from one line in {@code Corpunk}.
 *
 * <p>The entry point is frozen at six constructor lines (plan §9's parallel-work rule: nobody edits the
 * shared bootstrap to add a feature). That freeze is only durable if adding a registry does not cost a line,
 * so the fan-out lives here: a new {@code registry/ModXxx} adds a call to this file, which is a single-owner
 * package, instead of touching the class both collaborators build on.
 *
 * <p>Order is the order the loader will fire {@code RegisterEvent}s in, which matters for nothing today
 * (Forge drains registries independently) and for readability always: menus, items, attributes, tabs,
 * entities - the same order the packages are documented in {@code docs/dev/接口契约.md}.
 */
public final class ModRegistries {

    private ModRegistries() {
    }

    public static void register(IEventBus modBus) {
        ModMenus.register(modBus);
        ModItems.register(modBus);
        ModAttributes.register(modBus);
        ModCreativeTabs.register(modBus);
        ModEntities.register(modBus);
    }
}

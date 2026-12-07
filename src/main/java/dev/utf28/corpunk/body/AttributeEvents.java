package dev.utf28.corpunk.body;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.registry.ModAttributes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.EntityType;
import net.minecraftforge.event.entity.EntityAttributeModificationEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.RegistryObject;

/**
 * Gives every living entity type the four corpunk attributes.
 *
 * <p>The list is "everything" rather than a curated set of mobs because {@link ModAttributes} explains the
 * other half of that choice: a hardcoded mob list is wrong the day an addon registers a creature, and a
 * corpse system that cannot read an addon's zombie variant is worse than four extra rows of sync data on
 * mobs that never get limbs. Attributes at their default of 0 change nothing until
 * {@link HostAttributeSink} writes a modifier.
 *
 * <p>This runs on the mod bus, before any datapack is loaded, so it cannot be data-driven - which is also
 * why {@code HostAttributeSink} treats a missing attribute as "not attached" instead of an error: a
 * second mod that strips an entity type's supplier would otherwise crash grafting.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class AttributeEvents {

    private AttributeEvents() {
    }

    @SubscribeEvent
    public static void onEntityAttributes(EntityAttributeModificationEvent event) {
        for (EntityType<? extends LivingEntity> type : event.getTypes()) {
            for (RegistryObject<Attribute> attribute : ModAttributes.all()) {
                if (!event.has(type, attribute.get())) {
                    event.add(type, attribute.get());
                }
            }
        }
    }
}

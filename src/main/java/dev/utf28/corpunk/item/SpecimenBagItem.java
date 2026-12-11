package dev.utf28.corpunk.item;

import dev.utf28.corpunk.data.ValidationIssue;
import dev.utf28.corpunk.volume.IVolumeContainer;
import dev.utf28.corpunk.volume.VolumeCaps;
import dev.utf28.corpunk.volume.VolumeContainer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.capabilities.ICapabilityProvider;

import javax.annotation.Nullable;
import java.util.List;

/**
 * A 4x6x4 specimen bag: the first host for {@link IVolumeContainer}, and the thing that makes the
 * volume system reachable before any corpse entity exists.
 *
 * <p>Two facts a reader should not have to rediscover. The bag stores its contents in <b>stack NBT</b>
 * ({@code corpunk_volume}); the capability is only the typed view of that tag, so a bag dropped,
 * picked up, moved between inventories or created by {@code /give ...{corpunk_volume:{...}}} carries
 * its limbs without any persistence code of ours running. And {@code stacksTo(1)} is load-bearing
 * rather than flavour: two bags in one stack would share one tag, so two bags would be one bag with
 * two views.
 *
 * <p>{@code use()} opens {@code VolumeMenu} server-side, so the bag is storage plus a viewer. Editing
 * is deliberately not here: the operating table owns 3D editing, and this item stays a plain limb
 * container. Contents are still readable with
 * {@code /data get entity @s SelectedItem.tag.corpunk_volume}, which works precisely because the
 * storage <em>is</em> the tag.
 */
public final class SpecimenBagItem extends Item {
    @Override
    public net.minecraft.world.InteractionResultHolder<net.minecraft.world.item.ItemStack> use(
            net.minecraft.world.level.Level level, net.minecraft.world.entity.player.Player player,
            net.minecraft.world.InteractionHand hand) {
        net.minecraft.world.item.ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            return net.minecraft.world.InteractionResultHolder.success(stack);
        }
        // openMenu is server-only; a client-side call would race the menu id the server is about to assign.
        if (player instanceof net.minecraft.server.level.ServerPlayer server) {
            server.openMenu(new dev.utf28.corpunk.menu.VolumeMenu.Open(server));
        }
        return net.minecraft.world.InteractionResultHolder.success(stack);
    }


    public SpecimenBagItem() {
        super(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON));
    }

    @Override
    public @Nullable ICapabilityProvider initCapabilities(ItemStack stack, @Nullable CompoundTag nbt) {
        // The serialized-capabilities half stays unused on purpose: the grid lives in stack.getTag().
        return VolumeCaps.forStack(stack);
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip,
                                TooltipFlag flag) {
        // Through the capability rather than a fresh parse: this runs on every frame the cursor rests
        // on the bag, and the provider already holds the container for the stack's current tag.
        stack.getCapability(VolumeCaps.VOLUME).ifPresent(holder -> {
            if (!(holder instanceof VolumeContainer container)) return;
            if (container.isReadOnly()) {
                ValidationIssue why = container.rejectReason();
                tooltip.add(Component.translatable("item.corpunk.specimen_bag.corrupt")
                        .append(Component.literal(" " + why.code() + " " + why.pointer())));
                return;
            }
            tooltip.add(Component.translatable("item.corpunk.specimen_bag.grid",
                    container.grid().width(), container.grid().height(), container.grid().depth()));
            tooltip.add(Component.translatable("item.corpunk.specimen_bag.contents",
                    container.placed().size(), container.loose().size()));
        });
        // The lang keys come from the same datagen provider as the item name (B5), so zh_cn and en_us
        // cannot drift from the code that asks for them.
    }
}

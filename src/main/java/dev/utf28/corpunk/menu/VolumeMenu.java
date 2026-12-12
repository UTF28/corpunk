package dev.utf28.corpunk.menu;

import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.item.LimbItem;
import dev.utf28.corpunk.item.SpecimenBagItem;
import dev.utf28.corpunk.net.CorpunkChannel;
import dev.utf28.corpunk.net.S2CVolumeError;
import dev.utf28.corpunk.net.S2CVolumeSnapshot;
import dev.utf28.corpunk.net.SnapshotOrder;
import dev.utf28.corpunk.registry.ModMenus;
import dev.utf28.corpunk.volume.IVolumeContainer;
import dev.utf28.corpunk.volume.StackVolumeStore;
import dev.utf28.corpunk.volume.VolumeAutoPack;
import dev.utf28.corpunk.volume.VolumeCaps;
import dev.utf28.corpunk.volume.VolumeNbt;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * The specimen-bag screen: the loose pile on top, the player's own 36 slots below.
 *
 * <p><b>The grid is not a slot view, and that is the whole design.</b> Occupancy is a {@code VolumeGrid} fact -
 * a limb placed at an origin with an orientation - which no {@code Slot} can represent without inventing a
 * second order for it. So this menu owns exactly one thing: {@link VolumeDataSlots}, the loose pile. Placing a
 * limb into the grid stays a {@code C2S_PLACE} edit through {@code VolumeEditCoordinator}, whose revision check
 * and queue are what keep two players looking at one bag in agreement. The shift-click path here is the one
 * exception, because packing a pile is a container-wide operation rather than a single cell.
 *
 * <p><b>Every mutation is followed by a snapshot push.</b> The slots sync themselves (vanilla sends them), but
 * the grid does not - so after an accepted auto-pack this menu sends the same {@link S2CVolumeSnapshot} the
 * coordinator does. Otherwise the player would see the pile empty and the 3D preview unchanged.
 *
 * <p><b>{@link #removed(Player)} is what stops ghost stacks.</b> The client can drop an item into a data slot
 * while the server-side container is mid-edit; writing the slots back on close (and only there) means the
 * pile that survives is the pile that was displayed, and never a copy of it.
 */
public final class VolumeMenu extends AbstractContainerMenu implements MenuProvider {

    /** Where the loose pile starts in {@link #slots}; everything before it is data, everything after is inventory. */
    public static final int DATA_COUNT = VolumeDataSlots.SLOT_COUNT;
    /** The tool bar sits between the pile and the player's inventory. */
    public static final int TOOL_COUNT = ToolSlots.SLOT_COUNT;
    public static final int TOOL_START = DATA_COUNT;
    public static final int INVENTORY_START = TOOL_START + TOOL_COUNT;
    public static final int SLOT_END = INVENTORY_START + 36;
    /** Rows the screen draws above the player inventory: the pile plus the tool bar. */
    public static final int ROW_COUNT = (DATA_COUNT + TOOL_COUNT) / 9;

    public static final int DATA_X = 8;
    public static final int DATA_Y = 18;
    public static final int TOOL_Y = DATA_Y + (DATA_COUNT / 9) * 18;
    public static final int INV_X = 8;
    /** Vanilla's own gap between the last container row and the player inventory. */
    public static final int INV_Y = TOOL_Y + 18 + 13;
    public static final int HOTBAR_Y = INV_Y + 3 * 18 + 4;

    private final Player editor;
    private final ItemStack bag;
    private final IVolumeContainer container;
    private final VolumeDataSlots data = new VolumeDataSlots();
    private final ToolSlots tools = new ToolSlots();

    public VolumeMenu(int windowId, Inventory inv, @Nullable IVolumeContainer container, ItemStack bag) {
        this(ModMenus.SPECIMEN_BAG.get(), windowId, inv, container, bag);
    }

    private VolumeMenu(MenuType<?> type, int windowId, Inventory inv,
                       @Nullable IVolumeContainer container, ItemStack bag) {
        super(type, windowId);
        this.editor = inv.player;
        this.bag = bag;
        this.container = container;
        this.data.load(container);
        this.tools.loadFrom(StackVolumeStore.rawVolumeTag(bag));
        for (int row = 0; row < DATA_COUNT / 9; row++) {
            for (int col = 0; col < 9; col++) {
                int index = row * 9 + col;
                addSlot(new PileSlot(data, index, DATA_X + col * 18, DATA_Y + row * 18));
            }
        }
        for (int col = 0; col < TOOL_COUNT; col++) {
            addSlot(new ToolSlot(tools, col, DATA_X + col * 18, TOOL_Y));
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inv, row * 9 + col + 9, INV_X + col * 18, INV_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inv, col, INV_X + col * 18, HOTBAR_Y));
        }
    }

    /** Client-side factory entry: the bag is whatever the opener is holding, so no extra data is needed. */
    public VolumeMenu(int windowId, Inventory inv) {
        this(windowId, inv, containerOf(bagOf(inv.player)), bagOf(inv.player));
    }

    @Override
    public AbstractContainerMenu createMenu(int windowId, Inventory inv, Player player) {
        ItemStack held = bagOf(player);
        return new VolumeMenu(windowId, inv, containerOf(held), held);
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("container.corpunk.specimen_bag");
    }

    /** Main hand first, off hand second - the same rule on both sides of the connection. */
    public static ItemStack bagOf(Player player) {
        ItemStack main = player.getMainHandItem();
        if (isBag(main)) return main;
        ItemStack off = player.getOffhandItem();
        return isBag(off) ? off : ItemStack.EMPTY;
    }

    private static boolean isLimb(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof LimbItem;
    }

    @Nullable
    private static IVolumeContainer containerOf(ItemStack stack) {
        return isBag(stack) ? VolumeCaps.containerOf(stack) : null;
    }

    private static boolean isBag(ItemStack stack) {
        return !stack.isEmpty() && stack.getItem() instanceof SpecimenBagItem;
    }

    /**
     * True only on the server, and only with a real container behind it.
     *
     * <p>Vanilla runs {@code clicked} - including {@code quickMoveStack} and {@code Slot.set} - on the client
     * too, then mirrors the result with a packet. So this gate is not decoration: a client-side write would
     * mutate a container the server owns and push a snapshot nobody asked for. The client still moves stacks
     * between slots, because that is pure bookkeeping and keeps the screen honest until the server's sync lands.
     */
    /**
     * Whether a bag with a container is behind this screen. Both sides need this one: the client asks
     * {@code Slot.mayPlace} before it lets a stack be dropped, so gating that on a server-only predicate
     * silently refuses every drop and the screen simply does nothing.
     */
    public boolean hasContainer() {
        return container != null;
    }

    public boolean canEdit() {
        return container != null && editor instanceof net.minecraft.server.level.ServerPlayer;
    }

    @Override
    public boolean stillValid(Player player) {
        if (player.isRemoved() || bag.isEmpty()) return false;
        ItemStack held = bagOf(player);
        return held == bag || (held.getCount() == bag.getCount() && ItemStack.isSameItem(held, bag));
    }

    /**
     * Shift-click: pile slot → inventory, inventory slot → pile and then straight into the grid, and
     * anything the tool bar's whitelist accepts → tool bar.
     *
     * <p>The pack is what the plan's "shift 点击自动装箱" means in practice: the limb never rests in the pile,
     * so a player does not have to press a second button to fill the bag. A pile that cannot take the limb
     * stays visible instead of vanishing, and the reason goes back as an error code.
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        ItemStack remaining = ItemStack.EMPTY;
        if (index < 0 || index >= slots.size()) return remaining;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return remaining;
        ItemStack stack = slot.getItem();
        remaining = stack.copy();
        if (index < DATA_COUNT) {
            if (!moveItemStackTo(stack, INVENTORY_START, SLOT_END, true)) {
                return ItemStack.EMPTY;
            }
            slot.onQuickCraft(stack, remaining);
            if (canEdit()) data.writeBackTo(container);
            return stack.isEmpty() ? ItemStack.EMPTY : remaining;
        }
        if (index < INVENTORY_START) {
            if (!moveItemStackTo(stack, INVENTORY_START, SLOT_END, true)) {
                return ItemStack.EMPTY;
            }
            slot.onQuickCraft(stack, remaining);
            saveTools();
            return stack.isEmpty() ? ItemStack.EMPTY : remaining;
        }

        // A tool is checked before a limb on purpose: the two are disjoint, and a non-limb that the bar
        // does not accept must still answer "nothing moved" rather than fall into the pile path.
        if (ToolSlots.isTool(stack)) {
            if (!moveItemStackTo(stack, TOOL_START, INVENTORY_START, false)) return ItemStack.EMPTY;
            saveTools();
            return remaining;
        }

        if (!isLimb(stack) || LimbItem.hasBrokenLimb(stack)) return ItemStack.EMPTY;
        if (!moveItemStackTo(stack, 0, DATA_COUNT, false)) return ItemStack.EMPTY;
        if (canEdit()) {
            data.writeBackTo(container);
            VolumeAutoPack.Result packed = VolumeAutoPack.pack(container);
            data.reload();
            if (!packed.complete() && !packed.nothingHappened()) {
                pushError(packed.incomplete().isEmpty() ? "PACK_INCOMPLETE" : packed.incomplete().get(0));
            }
            pushSnapshot();
        }
        return remaining;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!canEdit()) return;
        saveTools();
        if (data.writeBackTo(container)) {
            container.onVolumeChanged();
            pushSnapshot();
        }
    }

    /**
     * Writes the bar into the bag's volume document, creating that document first when the bag has never
     * been opened.
     *
     * <p>Creating it is not optional: a {@code corpunk_volume} holding only {@code Tools} has no version
     * and no slot list, so the strict reader would refuse the whole bag and freeze it. Storing a tool is a
     * real change to the item, so an untouched bag becoming touched here is the honest outcome.
     */
    private void saveTools() {
        if (!canEdit()) return;
        CompoundTag root = bag.getOrCreateTag();
        if (!root.contains(VolumeNbt.KEY, Tag.TAG_COMPOUND)) {
            if (!(container instanceof dev.utf28.corpunk.volume.VolumeContainer writable)
                    || writable.isReadOnly()) return;
            StackVolumeStore.writeRoot(root, writable);
        }
        tools.saveTo(root.getCompound(VolumeNbt.KEY));
    }

    private void pushSnapshot() {
        if (!(container instanceof dev.utf28.corpunk.volume.VolumeContainer stored)
                || !(editor instanceof net.minecraft.server.level.ServerPlayer server)) return;
        CorpunkChannel.sendToPlayer(
                new S2CVolumeSnapshot(server.getUUID(), stored.grid().revision(), SnapshotOrder.next(),
                        stored.toTag()), server);
    }

    private void pushError(String subject) {
        if (!(editor instanceof net.minecraft.server.level.ServerPlayer server) || container == null) return;
        CorpunkChannel.sendToPlayer(new S2CVolumeError("PACK_INCOMPLETE", subject,
                container.grid().revision()), server);
    }

    /** @return the stored container only when it is the real one; a read-only view pushes nothing.
     */
    /** The pile only accepts limbs: a cobblestone stack has no {@code LimbInstance} to write back. */
    private final class PileSlot extends Slot {
        PileSlot(VolumeDataSlots holder, int index, int x, int y) {
            super(holder, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            // A limb this build cannot parse would be dropped on write-back, so it is refused up front.
            return hasContainer() && isLimb(stack) && !LimbItem.hasBrokenLimb(stack);
        }

        @Override
        public void set(ItemStack stack) {
            super.set(stack);
            if (canEdit()) {
                data.writeBackTo(VolumeMenu.this.container);
                pushSnapshot();
            }
        }
    }

    /** The tool bar accepts exactly what the whitelist tag says, and nothing about the grid changes. */
    private final class ToolSlot extends Slot {
        ToolSlot(ToolSlots holder, int index, int x, int y) {
            super(holder, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return hasContainer() && ToolSlots.isTool(stack);
        }

        @Override
        public void set(ItemStack stack) {
            super.set(stack);
            saveTools();
        }
    }

    /** Named provider so {@code openMenu} can build the menu on both sides from the player alone. */
    public record Open(Player opener) implements MenuProvider {
        @Override
        public AbstractContainerMenu createMenu(int windowId, Inventory inv, Player player) {
            ItemStack held = bagOf(player);
            return new VolumeMenu(windowId, inv, containerOf(held), held);
        }

        @Override
        public Component getDisplayName() {
            return Component.translatable("container.corpunk.specimen_bag");
        }
    }

    /** Kept for the tests that assert a limb round-trips through a slot without losing identity. */
    public static LimbInstance limbAt(ItemStack stack) {
        return LimbItem.read(stack.getTag());
    }
}

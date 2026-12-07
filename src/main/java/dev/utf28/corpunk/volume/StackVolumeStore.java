package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.VolumeGrid;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

import java.util.function.Function;

/**
 * The item-stack binding for {@link VolumeContainer}: the stack's NBT is the storage, the container
 * is a working copy. Plan §7.3 calls the item the authoritative store and the capability a view, and
 * this class is where that distinction is enforced &mdash; nothing here holds a container in a
 * static map, so there is no shadow state that could disagree with the save.
 *
 * <p>The read/write halves are split deliberately. {@link #readRoot} and {@link #writeRoot} work on a
 * plain {@link CompoundTag} and are what the unit tests exercise; {@link #load} and {@link #save} add
 * only the {@code ItemStack} plumbing, which needs a bootstrapped registry and therefore belongs to
 * {@code runClient}/{@code runGameTestServer} (see docs/test/测试规范.md, layer L3).
 */
public final class StackVolumeStore {

    /** Plan §3 decision 3: a specimen bag is 4x6x4 at 1/8-block voxels. */
    public static final int BAG_WIDTH = 4;
    public static final int BAG_HEIGHT = 6;
    public static final int BAG_DEPTH = 4;

    private StackVolumeStore() {
    }

    /**
     * The container for a stack tag, never null.
     *
     * <p>No {@code corpunk_volume} key means a bag that has never been opened, which is an ordinary
     * empty bag rather than a broken one; a key of the wrong type, or one that cannot be rebuilt,
     * comes back as a read-only container carrying the finding. The empty-bag path does not write, so
     * merely looking at an inventory does not dirty every bag in it.
     */
    public static VolumeContainer readRoot(CompoundTag root, Function<String, LimbShape> shapes,
                                           int width, int height, int depth, int maxEdge) {
        if (root == null || !root.contains(VolumeNbt.KEY)) {
            return VolumeContainer.fresh(width, height, depth, shapes);
        }
        // getCompound yields an empty tag for a non-compound value; read() then rejects the document
        // and the container arrives read-only with the pointer that explains why.
        return VolumeContainer.fromTag(root.getCompound(VolumeNbt.KEY), shapes, maxEdge);
    }

    /**
     * Replaces the stored document.
     *
     * <p>A read-only container is never written: it was built from a grid the codec refused, so its own
     * {@code toTag()} would describe an empty 1x1x1 bag. Overwriting then turns "this bag has a field a
     * newer build wrote" into "this bag is empty", which is the silent data loss 数据格式.md §4 forbids.
     */
    public static void writeRoot(CompoundTag root, VolumeContainer container) {
        if (root == null || container == null || container.isReadOnly()) return;
        root.put(VolumeNbt.KEY, container.toTag());
        container.markClean();
    }

    public static VolumeContainer load(ItemStack stack, Function<String, LimbShape> shapes,
                                       int width, int height, int depth, int maxEdge) {
        if (stack == null || stack.isEmpty()) {
            return VolumeContainer.fresh(width, height, depth, shapes);
        }
        return readRoot(stack.getOrCreateTag(), shapes, width, height, depth, maxEdge);
    }

    public static VolumeContainer loadBag(ItemStack stack, Function<String, LimbShape> shapes) {
        return load(stack, shapes, BAG_WIDTH, BAG_HEIGHT, BAG_DEPTH, VolumeGrid.MAX_EDGE_DEFAULT);
    }

    /** Writes the whole document, so a rejected edit never appears here; {@code toTag()} is all-or-nothing. */
    public static void save(ItemStack stack, VolumeContainer container) {
        if (stack == null || stack.isEmpty() || container == null) return;
        writeRoot(stack.getOrCreateTag(), container);
    }

    public static boolean hasStoredVolume(ItemStack stack) {
        return stack != null && stack.hasTag() && stack.getTag().contains(VolumeNbt.KEY);
    }

    /** The raw document, for {@code /data get} and for the debug command; never synthesised. */
    public static CompoundTag rawVolumeTag(ItemStack stack) {
        if (stack == null || !stack.hasTag()) return null;
        CompoundTag tag = stack.getTag();
        return tag.contains(VolumeNbt.KEY) ? tag.getCompound(VolumeNbt.KEY) : null;
    }
}

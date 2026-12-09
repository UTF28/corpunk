package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.volume.CellTraitMap;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.VolumeGrid;
import dev.utf28.corpunk.shape.GeneratedShapeIndex;
import dev.utf28.corpunk.shape.LimbTemplates;
import dev.utf28.corpunk.shape.ShapeIndex;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityManager;
import net.minecraftforge.common.capabilities.CapabilityToken;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;

import javax.annotation.Nullable;
import java.util.function.Function;

/**
 * The capability handle for "this thing holds a volume", plus the item-stack view of it.
 *
 * <p>Keeping the {@code Capability} static here means every class that only needs to <em>ask</em> for
 * a container imports {@code VolumeCaps} instead of learning Forge's capability plumbing, and it puts
 * the one construct that must not run under a plain JVM (the {@code CapabilityToken} subclass is
 * rewritten by FML's class transformer) behind a class no unit test loads.
 *
 * <p>The provider is a view in the strict sense: it parses the stack tag on demand and writes back on
 * every accepted edit, so the {@link LazyOptional} Forge caches on the stack instance cannot go stale
 * relative to the save. It is also why {@code initCapabilities} needs no {@code ICapableSerializable}
 * &mdash; {@code stack.getTag()} is already the persistence, and having two copies of the truth in one
 * item would be the bug.
 */
public final class VolumeCaps {

    public static final Capability<IVolumeContainer> VOLUME =
            CapabilityManager.get(new CapabilityToken<>() {
            });

    private VolumeCaps() {
    }

    /** Attach to a stack from {@code IForgeItem.initCapabilities}. */
    public static ICapabilityProvider forStack(ItemStack stack) {
        return new StackVolumeProvider(stack, ShapeIndex.lookup(), instanceResolver(ShapeIndex.lookup()),
                BAG, VolumeGrid.MAX_EDGE_DEFAULT, TraitMaps.specimenBag());
    }

    /**
     * A host of another shape and size, with no trait map: every cell keeps {@code CellTrait.DEFAULT},
     * which is the behaviour a container had before traits existed.
     */
    public static ICapabilityProvider forStack(ItemStack stack, Function<String, LimbShape> shapes,
                                               int width, int height, int depth, int maxEdge) {
        return new StackVolumeProvider(stack, shapes, instanceResolver(shapes),
                new int[]{width, height, depth}, maxEdge, null);
    }

    /**
     * The shape a limb really occupies: the preset its anatomy names, composed with whatever was done to
     * this particular instance.
     *
     * <p>Both halves matter. The preset is not always the id the instance carries - an anatomy file may
     * point a limb at a shape of another name - and the volume is not always the preset, because an
     * identified limb has had cells taken out of it. Resolving through the instance is what stops a
     * player from seeing an arm occupy the space of a whole arm after it has been cut in half.
     */
    private static Function<LimbInstance, LimbShape> instanceResolver(Function<String, LimbShape> shapes) {
        return limb -> {
            if (limb == null) return null;
            LimbShape preset = shapes.apply(LimbTemplates.presetShapeId(limb.limbId().asString(),
                    limb.shapeId()));
            return GeneratedShapeIndex.compose(preset, limb.generation());
        };
    }

    /** The container a stack exposes; throws when the stack carries no volume at all. */
    public static IVolumeContainer containerOf(ItemStack stack) {
        return stack.getCapability(VOLUME).orElseThrow(
                () -> new IllegalStateException("stack " + stack + " has no volume capability"));
    }

    /**
     * The grid a bag with no stored volume gets: applied on the first read rather than when the stack
     * is crafted, so an untouched bag keeps an empty tag and never shows up dirty in a save.
     */
    private static final int[] BAG = {StackVolumeStore.BAG_WIDTH, StackVolumeStore.BAG_HEIGHT,
            StackVolumeStore.BAG_DEPTH};

    /**
     * One provider per {@link ItemStack} instance. {@link #container()} re-parses whenever the tag
     * object it read is no longer the stack's tag, which is precisely what {@code ItemStack.copy()},
     * {@code setTag} and a {@code /data} merge change &mdash; identity, not content, is the invalidation
     * signal, and a copy of a bag must not inherit the live container of its original.
     */
    static final class StackVolumeProvider implements ICapabilityProvider {

        private final ItemStack stack;
        private final Function<String, LimbShape> shapes;
        private final Function<LimbInstance, LimbShape> instanceShapes;
        private final int[] dims;
        private final int maxEdge;
        @Nullable
        private final CellTraitMap traits;

        @Nullable
        private CompoundTag boundRoot;
        @Nullable
        private VolumeContainer container;

        StackVolumeProvider(ItemStack stack, Function<String, LimbShape> shapes,
                            Function<LimbInstance, LimbShape> instanceShapes, int[] dims, int maxEdge,
                            @Nullable CellTraitMap traits) {
            this.stack = stack;
            this.shapes = shapes;
            this.instanceShapes = instanceShapes;
            this.dims = dims;
            this.maxEdge = maxEdge;
            this.traits = traits;
        }

        @Override
        public <T> LazyOptional<T> getCapability(Capability<T> cap, @Nullable Direction side) {
            if (cap == VOLUME) {
                return LazyOptional.of(this::container).cast();
            }
            return LazyOptional.empty();
        }

        IVolumeContainer container() {
            if (stack.isEmpty()) {
                // EMPTY has no tag of its own; answering with a fresh container would invite edits
                // that vanish, which is worse than an empty capability.
                VolumeContainer empty = VolumeContainer.fresh(dims[0], dims[1], dims[2], shapes,
                        instanceShapes);
                if (traits != null) traits.applyTo(empty.grid());
                return empty;
            }
            CompoundTag root = stack.getTag();
            if (container != null && boundRoot == root) {
                return container;
            }
            VolumeContainer next = StackVolumeStore.readRoot(root == null ? new CompoundTag() : root,
                    shapes, instanceShapes, dims[0], dims[1], dims[2], maxEdge, traits);
            next.onChanged(() -> writeBack(next));
            container = next;
            boundRoot = root;
            return next;
        }

        private void writeBack(VolumeContainer source) {
            if (stack.isEmpty()) return;
            CompoundTag root = stack.getOrCreateTag();
            StackVolumeStore.writeRoot(root, source);
            // Writing creates the tag the container was read without, so re-bind instead of forcing a
            // caller's very next edit through a full re-parse.
            boundRoot = root;
        }
    }
}

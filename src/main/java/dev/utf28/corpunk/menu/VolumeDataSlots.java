package dev.utf28.corpunk.menu;

import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.identify.LimbDataStore;
import dev.utf28.corpunk.item.LimbItem;
import dev.utf28.corpunk.volume.IVolumeContainer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * The loose pile, seen as {@code ItemStack}s so the vanilla slot machinery can move it around.
 *
 * <p><b>The pile is unbounded; the screen is not.</b> {@code IVolumeContainer.loose()} is a list with no
 * ceiling, and a menu has a fixed number of slots. Rather than truncate the list at the slot count - which would
 * delete limbs the moment the bag overflowed the visible rows - the overflow is held here in
 * {@link #hidden()} and re-appended on the way back. A bag with 40 loose arms and 27 rows shows 27 and keeps 13.
 *
 * <p><b>{@link #writeBackTo} replaces the whole list instead of diffing it.</b> Limb identity lives in the
 * {@code LimbInstance} (and its {@code UUID}), and {@code LimbItem.stackFor} / {@code LimbItem.read} round-trip
 * it through NBT. Rebuilding from the slots means the pile after the menu closes is exactly what the player
 * saw, so a dragged-out stack cannot leave a phantom entry behind - that is the "no ghost stack" rule.
 *
 * <p>Extending {@code SimpleContainer} is deliberate: {@code Slot} needs a {@code Container}, and rolling the
 * interface by hand means implementing ten methods whose contract is "behave like a chest".
 */
public final class VolumeDataSlots extends SimpleContainer {

    /** Three rows of nine: enough for a specimen bag, small enough to fit above a player inventory. */
    public static final int SLOT_COUNT = 27;

    private IVolumeContainer source;
    private final List<LimbInstance> hidden = new ArrayList<>();
    private boolean dirty;

    public VolumeDataSlots() {
        super(SLOT_COUNT);
    }

    /** Loads the pile into the slots and remembers what did not fit. */
    public VolumeDataSlots load(IVolumeContainer container) {
        this.source = container;
        hidden.clear();
        List<LimbInstance> pile = container == null ? List.of() : container.loose();
        for (int i = 0; i < SLOT_COUNT; i++) {
            setItem(i, i < pile.size() ? LimbItem.stackFor(pile.get(i)) : ItemStack.EMPTY);
        }
        for (int i = SLOT_COUNT; i < pile.size(); i++) {
            hidden.add(pile.get(i));
        }
        dirty = false;
        return this;
    }

    /**
     * Replaces the container's pile with what is in the slots, then the overflow.
     *
     * <p>Every stack that carries an inline snapshot is handed to {@code LimbDataStore.absorb} first: the pile
     * holds instances, an instance cannot carry the blob, and the next {@link #load} rebuilds the slots from
     * the container - so without that hand-off the snapshot would stop existing the moment a limb entered
     * the bag.
     *
     * @return whether anything actually moved, so callers can skip a snapshot nobody asked for
     */
    public boolean writeBackTo(IVolumeContainer container) {
        if (container == null) return false;
        for (int i = 0; i < SLOT_COUNT; i++) {
            LimbDataStore.absorb(getItem(i).getTag());
        }
        List<LimbInstance> rebuilt = new ArrayList<>();
        for (int i = 0; i < SLOT_COUNT; i++) {
            ItemStack stack = getItem(i);
            if (stack.isEmpty()) continue;
            LimbInstance limb = LimbItem.read(stack.getTag());
            if (limb != null) rebuilt.add(limb);
        }
        rebuilt.addAll(hidden);
        List<LimbInstance> current = List.copyOf(container.loose());
        if (samePile(current, rebuilt)) return false;
        // loose() hands out an unmodifiable view on purpose, so the pile is only ever rewritten through
        // takeLoose/addLoose. Calling clear() on the view throws UnsupportedOperationException, and it threw
        // from inside a container click - which is what froze the client on the first limb ever stored.
        for (LimbInstance limb : current) {
            container.takeLoose(limb.id());
        }
        hidden.clear();
        for (LimbInstance limb : rebuilt) {
            if (!container.addLoose(limb)) hidden.add(limb);
        }
        dirty = false;
        return true;
    }

    /** Reloads from the container after the grid ate part of the pile (an accepted auto-pack). */
    public VolumeDataSlots reload() {
        if (source != null) load(source);
        return this;
    }

    public List<LimbInstance> hidden() {
        return hidden;
    }

    public boolean isDirty() {
        return dirty;
    }

    @Override
    public void setChanged() {
        dirty = true;
    }

    private static boolean samePile(List<LimbInstance> a, List<LimbInstance> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            if (!a.get(i).id().equals(b.get(i).id())) return false;
        }
        return true;
    }
}

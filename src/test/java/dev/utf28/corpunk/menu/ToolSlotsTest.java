package dev.utf28.corpunk.menu;

import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Orientation;
import dev.utf28.corpunk.core.volume.Voxel;
import dev.utf28.corpunk.volume.StackVolumeStore;
import dev.utf28.corpunk.volume.VolumeContainer;
import dev.utf28.corpunk.volume.VolumeNbt;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static dev.utf28.corpunk.util.NbtAssert.assertSameDocument;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The tool bar's half of the bag document, as far as a plain JUnit JVM can see it.
 *
 * <p><b>Nothing here instantiates the bar.</b> {@code ToolSlots} is a {@code SimpleContainer}, so even an
 * empty one names {@code Items.AIR}, and its whitelist is a {@code TagKey}; both need a bootstrapped game,
 * and {@code Bootstrap.bootStrap()} cannot run here because Forge's event bus wants ModLauncher's class
 * transformer. The bar's own read and write are therefore exercised in game (L3) rather than here.
 *
 * <p>What is left is the part that does not need vanilla objects and is the easiest thing in A8 to get
 * wrong: {@code toTag()} builds a fresh compound on every write, so without {@code carryTools} the first
 * accepted grid edit silently empties the bar.
 */
class ToolSlotsTest {

    private static final LimbShape BAR = LimbShape.of("corpunk:bar",
            Set.of(new Voxel(0, 0, 0), new Voxel(1, 0, 0), new Voxel(2, 0, 0)), Voxel.ZERO, List.of());
    private static final Map<String, LimbShape> SHAPES = Map.of("corpunk:bar", BAR);

    private static LimbInstance limb() {
        return new LimbInstance(LimbInstance.deterministicId("tools", List.of("corpunk:bar")),
                LimbId.parse("corpunk:bar"), "corpunk:bar",
                LimbAttributes.of(Map.of("corpunk:mass", 1.5)), 0.9, Origin.unknown(), 42L,
                Set.of("corpunk:limb"));
    }

    /** One entry shaped like a real one, without needing a real item behind it. */
    private static CompoundTag entry(int slot) {
        CompoundTag entry = new CompoundTag();
        entry.putInt("Slot", slot);
        entry.putString("id", "minecraft:stone");
        entry.putInt("Count", 1);
        return entry;
    }

    private static ListTag tools(int... slots) {
        ListTag entries = new ListTag();
        for (int slot : slots) {
            entries.add(entry(slot));
        }
        return entries;
    }

    @Test
    void aContainerWriteCarriesTheBarAcross() {
        VolumeContainer container = VolumeContainer.fresh(4, 6, 4, SHAPES::get);
        CompoundTag root = new CompoundTag();
        StackVolumeStore.writeRoot(root, container);
        root.getCompound(VolumeNbt.KEY).put(ToolSlots.KEY_TOOLS, tools(3));

        assertTrue(container.place(limb(), new Voxel(0, 3, 0), Orientation.IDENTITY));
        StackVolumeStore.writeRoot(root, container);

        CompoundTag written = root.getCompound(VolumeNbt.KEY);
        assertTrue(written.contains(ToolSlots.KEY_TOOLS, Tag.TAG_LIST), "the bar was dropped by a grid edit");
        assertSameDocument(entry(3),
                written.getList(ToolSlots.KEY_TOOLS, Tag.TAG_COMPOUND).getCompound(0),
                "the carried entry must not be rewritten");
        assertEquals(1, written.getList(VolumeNbt.F_SLOTS, Tag.TAG_COMPOUND).size(),
                "carrying the bar must not cost the placement that was just accepted");
    }

    @Test
    void aContainerWriteAddsNoBarToABagThatNeverHadOne() {
        VolumeContainer container = VolumeContainer.fresh(4, 6, 4, SHAPES::get);
        CompoundTag root = new CompoundTag();
        StackVolumeStore.writeRoot(root, container);

        StackVolumeStore.writeRoot(root, container);

        assertFalse(root.getCompound(VolumeNbt.KEY).contains(ToolSlots.KEY_TOOLS),
                "a bag with no tools must not grow an empty list on every save");
    }

    /** A read-only container is never written, so the document it was loaded from stays exactly as it was. */
    @Test
    void aReadOnlyContainerLeavesTheDocumentAlone() {
        CompoundTag root = new CompoundTag();
        root.putString(VolumeNbt.KEY, "someone wrote this by hand");
        VolumeContainer rejected = StackVolumeStore.readRoot(root, SHAPES::get, 4, 6, 4, 16);
        assertTrue(rejected.isReadOnly());

        StackVolumeStore.writeRoot(root, rejected);

        assertEquals("someone wrote this by hand", root.getString(VolumeNbt.KEY),
                "overwriting a refused document would turn a newer build's field into an empty bag");
    }

    @Test
    void theBarAndTheMenuAgreeOnHowManySlotsThereAre() {
        assertEquals(ToolSlots.SLOT_COUNT, VolumeMenu.TOOL_COUNT);
        assertEquals(VolumeMenu.DATA_COUNT, VolumeMenu.TOOL_START);
        assertEquals(VolumeMenu.TOOL_START + ToolSlots.SLOT_COUNT, VolumeMenu.INVENTORY_START);
        assertEquals(VolumeMenu.INVENTORY_START + 36, VolumeMenu.SLOT_END);
        assertEquals(0, (VolumeMenu.DATA_COUNT + VolumeMenu.TOOL_COUNT) % 9,
                "the screen draws whole rows, so both regions have to add up to a multiple of nine");
    }
}

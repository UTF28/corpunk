package dev.utf28.corpunk.identify;

import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbGeneration;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.core.volume.LimbModification;
import dev.utf28.corpunk.core.volume.Precision;
import dev.utf28.corpunk.util.LimbNbt;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The invariant R4 is about: an inline snapshot has to stay reachable by key after the stack it lived on
 * becomes a {@code LimbInstance}.
 *
 * <p>{@code LimbNbt.wrap} writes the limb document and nothing else, so a stack rebuilt from an instance
 * carries no blob - that is the whole defect, and the first test here pins it so nobody "fixes" it by
 * quietly teaching the limb document about a field it deliberately does not have. {@code absorb} is the
 * hand-off that keeps the blob alive instead.
 *
 * <p>No {@code ItemStack} anywhere: {@code VolumeDataSlots} is a {@code SimpleContainer}, which names
 * {@code Items.AIR} and therefore needs a bootstrapped game (see {@code ToolSlotsTest}). The seam under test
 * is the stack <em>tag</em>, which is all {@code writeBackTo} hands over anyway.
 */
class LimbDataStoreSnapshotTest {

    private static final byte[] BLOB = {1, 2, 3, 4, 5};

    private static LimbInstance limbWith(LimbGeneration generation) {
        return new LimbInstance(LimbInstance.deterministicId("snapshot-test", List.of("corpunk:left_arm")),
                LimbId.parse("corpunk:left_arm"), "corpunk:arm_left",
                LimbAttributes.of(Map.of("corpunk:mass", 3.1)), 0.85,
                new Origin("minecraft:zombie", null, "minecraft:overworld", 12345L),
                987_654_321L, Set.of("corpunk:arm"), generation);
    }

    private static LimbGeneration level1(UUID key) {
        return LimbGeneration.level1(List.of(
                new LimbModification(LimbModification.Kind.CUT, Precision.CUBE, new int[]{5}, 1L)), key);
    }

    @Test
    void aWrappedLimbAloneCarriesNoSnapshot() {
        CompoundTag wrapped = LimbNbt.wrap(limbWith(level1(UUID.randomUUID())));

        assertNotNull(LimbNbt.unwrap(wrapped), "the limb itself has to survive the wrap");
        assertNull(LimbNbt.readSnapshot(wrapped),
                "the blob is a side-car on the stack, not a field of the limb document");
    }

    @Test
    void anInlineSnapshotStaysReachableAfterTheStackBecomesAnInstance() {
        UUID key = UUID.randomUUID();
        CompoundTag stackTag = LimbNbt.wrap(limbWith(level1(key)));
        LimbNbt.writeSnapshot(stackTag, BLOB);

        LimbDataStore.absorb(stackTag);

        assertArrayEquals(BLOB, LimbDataStore.find(null, key),
                "a limb that entered a bag must still be able to read the volume it was identified at");
        assertArrayEquals(BLOB, LimbNbt.readSnapshot(stackTag), "the stack keeps its own copy");
    }

    @Test
    void aStackWithoutAnInlineSnapshotFilesNothing() {
        UUID key = UUID.randomUUID();

        LimbDataStore.absorb(LimbNbt.wrap(limbWith(level1(key))));

        assertNull(LimbDataStore.find(null, key));
    }

    @Test
    void anUnidentifiedLimbWithAStrayBlobFilesNothing() {
        int resident = LimbDataStore.residentCount();
        CompoundTag stackTag = LimbNbt.wrap(limbWith(LimbGeneration.UNIDENTIFIED));
        LimbNbt.writeSnapshot(stackTag, BLOB);

        LimbDataStore.absorb(stackTag);

        assertEquals(resident, LimbDataStore.residentCount(),
                "there is no snapshot key to file a blob under, so nothing may be kept");
    }

    @Test
    void aTagThatIsNoLimbAtAllIsIgnored() {
        int resident = LimbDataStore.residentCount();
        CompoundTag stackTag = new CompoundTag();
        LimbNbt.writeSnapshot(stackTag, BLOB);

        LimbDataStore.absorb(stackTag);

        assertEquals(resident, LimbDataStore.residentCount());
    }
}

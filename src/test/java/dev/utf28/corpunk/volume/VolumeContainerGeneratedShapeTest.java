package dev.utf28.corpunk.volume;

import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbGeneration;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.core.volume.LimbModification;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Orientation;
import dev.utf28.corpunk.core.volume.Precision;
import dev.utf28.corpunk.core.volume.Voxel;
import dev.utf28.corpunk.shape.GeneratedShapeIndex;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A container that resolves shapes per instance: the half of the generated-limb model that has to survive
 * a save.
 *
 * <p>The failure this guards is the one the instance-aware reader exists for. {@code VolumeNbt.read}
 * rebuilds every slot and then compares the rebuilt occupancy against the bitset the file carries; a
 * container that resolved an identified limb to its preset would rebuild the wrong number of cells, fail
 * that comparison, and hand the player a read-only bag with a limb in it.
 */
class VolumeContainerGeneratedShapeTest {

    private static final UUID SNAPSHOT = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

    private static final LimbShape POST = LimbShape.of("corpunk:post",
            Set.of(new Voxel(0, 0, 0), new Voxel(0, 1, 0), new Voxel(0, 2, 0), new Voxel(0, 3, 0)),
            Voxel.ZERO, List.of());
    private static final Map<String, LimbShape> SHAPES = Map.of("corpunk:post", POST);

    private static final Function<LimbInstance, LimbShape> RESOLVER =
            limb -> limb == null ? null
                    : GeneratedShapeIndex.compose(SHAPES.get(limb.shapeId()), limb.generation());

    @BeforeEach
    void reset() {
        GeneratedShapeIndex.clear();
    }

    private static LimbInstance identified() {
        LimbGeneration generation = LimbGeneration.level1(List.of(
                new LimbModification(LimbModification.Kind.MISSING, Precision.CUBE,
                        new int[]{LimbModification.pack(0, 3, 0)}, 0L)), SNAPSHOT);
        return new LimbInstance(LimbInstance.deterministicId("generated", List.of("corpunk:post")),
                LimbId.parse("corpunk:post"), "corpunk:post",
                LimbAttributes.of(Map.of("corpunk:mass", 1.5)), 0.9, Origin.unknown(), 42L,
                Set.of("corpunk:limb"), generation);
    }

    @Test
    void anIdentifiedLimbOccupiesItsDerivedVolumeNotThePreset() {
        VolumeContainer container = VolumeContainer.fresh(4, 6, 4, SHAPES::get, RESOLVER);
        LimbInstance limb = identified();
        assertTrue(container.addLoose(limb));

        assertTrue(container.place(limb, Voxel.ZERO, Orientation.IDENTITY));

        assertEquals(3, container.grid().occupiedCells(),
                "the preset has four cells and the modification removed one");
    }

    @Test
    void aSaveHoldingAnIdentifiedLimbLoadsAgainstItsDerivedGeometry() {
        VolumeContainer container = VolumeContainer.fresh(4, 6, 4, SHAPES::get, RESOLVER);
        LimbInstance limb = identified();
        assertTrue(container.addLoose(limb));
        assertTrue(container.place(limb, Voxel.ZERO, Orientation.IDENTITY));
        CompoundTag root = new CompoundTag();
        StackVolumeStore.writeRoot(root, container);

        VolumeContainer restored = StackVolumeStore.readRoot(root, SHAPES::get, RESOLVER, 4, 6, 4, 16,
                null);

        assertFalse(restored.isReadOnly(),
                "rebuilding against the preset would mismatch the stored bitset and freeze the bag");
        assertEquals(container.grid().occupiedCells(), restored.grid().occupiedCells());
        assertEquals(1, restored.placed().size());
    }

    @Test
    void aSaveStillLoadsWithThePlainIdResolverWhenTheLimbIsUnidentified() {
        VolumeContainer container = VolumeContainer.fresh(4, 6, 4, SHAPES::get);
        LimbInstance limb = new LimbInstance(LimbInstance.deterministicId("generated", List.of("plain")),
                LimbId.parse("corpunk:post"), "corpunk:post",
                LimbAttributes.of(Map.of("corpunk:mass", 1.5)), 0.9, Origin.unknown(), 42L,
                Set.of("corpunk:limb"));
        assertTrue(container.addLoose(limb));
        assertTrue(container.place(limb, Voxel.ZERO, Orientation.IDENTITY));
        CompoundTag root = new CompoundTag();
        StackVolumeStore.writeRoot(root, container);

        VolumeContainer restored = StackVolumeStore.readRoot(root, SHAPES::get, null, 4, 6, 4, 16, null);

        assertFalse(restored.isReadOnly());
        assertEquals(4, restored.grid().occupiedCells());
    }
}

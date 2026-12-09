package dev.utf28.corpunk.core.limb;

import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Voxel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The filed copy of a limb's volume, which is what lets the second identification pass survive the limb
 * being cut up afterwards.
 *
 * <p>A truncated or foreign blob has to fail loudly: rebuilding a smaller limb from half a snapshot would
 * make a second pass describe a third of a limb and call it the limb.
 */
class LimbSnapshotTest {

    private static final LimbShape POST = LimbShape.of("corpunk:post",
            Set.of(new Voxel(0, 0, 0), new Voxel(0, 1, 0), new Voxel(0, 2, 0), new Voxel(1, 1, 0)),
            new Voxel(0, 2, 0), List.of());

    @Test
    void aSnapshotReadsBackTheSameVolume() {
        LimbShape read = LimbSnapshot.read(LimbSnapshot.write(POST), "corpunk:post#abc");

        assertEquals(POST.cells(), read.cells());
        assertEquals(POST.anchor(), read.anchor());
        assertEquals(POST.voxelsPerBlock(), read.voxelsPerBlock());
        assertEquals(POST.digest(), read.digest(), "geometry identity has to survive the trip");
    }

    @Test
    void theIdIsTheReadersChoiceNotTheSnapshots() {
        byte[] bytes = LimbSnapshot.write(POST);

        assertEquals("corpunk:a", LimbSnapshot.read(bytes, "corpunk:a").id());
        assertNotEquals("corpunk:a", LimbSnapshot.read(bytes, "corpunk:b").id());
    }

    @Test
    void writingTwiceGivesTheSameBytes() {
        assertEquals(java.util.Arrays.toString(LimbSnapshot.write(POST)),
                java.util.Arrays.toString(LimbSnapshot.write(POST)));
    }

    @Test
    void aTruncatedSnapshotIsRefusedRatherThanRebuiltSmaller() {
        byte[] bytes = LimbSnapshot.write(POST);
        byte[] cut = new byte[bytes.length - 12];
        System.arraycopy(bytes, 0, cut, 0, cut.length);

        assertThrows(IllegalArgumentException.class, () -> LimbSnapshot.read(cut, "corpunk:post"));
    }

    @Test
    void aForeignBlobIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> LimbSnapshot.read(new byte[64], "corpunk:post"));
        assertThrows(IllegalArgumentException.class, () -> LimbSnapshot.read(null, "corpunk:post"));
        assertThrows(IllegalArgumentException.class, () -> LimbSnapshot.read(new byte[4], "corpunk:post"));
    }

    @Test
    void aSnapshotWithNoCellsIsRefused() {
        LimbShape empty = LimbShape.of("corpunk:one", Set.of(Voxel.ZERO), Voxel.ZERO, List.of());
        byte[] bytes = LimbSnapshot.write(empty);
        // Overwrite the cell count with zero, leaving the payload length intact.
        java.nio.ByteBuffer.wrap(bytes).putInt(24, 0);

        assertThrows(IllegalArgumentException.class, () -> LimbSnapshot.read(bytes, "corpunk:one"));
    }

    @Test
    void aLimbWithNoShapeCannotBeSnapshotted() {
        assertThrows(IllegalArgumentException.class, () -> LimbSnapshot.write(null));
    }
}

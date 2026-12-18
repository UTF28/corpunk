package dev.utf28.corpunk.body;

import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbAttributes;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Voxel;
import dev.utf28.corpunk.data.CorpunkDataRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 插槽只管空间：肢体必须装得进插槽给出的空间，装不进就拒绝；任何一边量不出来就不设限。
 *
 * <p>"量不出来就不设限"是这一层的关键——缺一个 datapack、或客户端没拿到形状表，都不该让手术台变成
 * 一块拒绝一切的砖。身份（这个肢体是不是这个类型）不在这里判断，Q1 已经把那条规则去掉了。
 */
class SocketFitTest {

    private static final List<dev.utf28.corpunk.data.ValidationIssue> NONE = List.of();

    @BeforeEach
    void startFromEmptyTables() {
        CorpunkDataRegistry.publishShapes(List.of(), NONE);
        CorpunkDataRegistry.publishAnatomies(List.of(), NONE);
    }

    @Test
    void aLimbThatFitsTheSocketSpaceIsAccepted() {
        CorpunkDataRegistry.publishShapes(List.of(box("corpunk:torso", 4, 6, 2, 8)), NONE);

        assertTrue(SocketFit.fits(part("corpunk:torso"), limb("corpunk:torso")));
    }

    @Test
    void aLimbTallerThanTheSocketIsRefused() {
        CorpunkDataRegistry.publishShapes(List.of(
                box("corpunk:torso", 4, 6, 2, 8),
                box("corpunk:torso_long", 4, 7, 2, 8)), NONE);

        assertFalse(SocketFit.fits(part("corpunk:torso"), limb("corpunk:torso_long")),
                "one cell too tall is still too tall");
    }

    @Test
    void anUnknownSocketSpacePlacesNoLimit() {
        CorpunkDataRegistry.publishShapes(List.of(box("corpunk:torso", 4, 6, 2, 8)), NONE);

        assertNull(SocketFit.spaceOf(part("corpunk:no_such_shape")));
        assertTrue(SocketFit.fits(part("corpunk:no_such_shape"), limb("corpunk:torso")),
                "a socket this build cannot measure must not refuse a mount");
    }

    @Test
    void anUnknownLimbShapePlacesNoLimit() {
        CorpunkDataRegistry.publishShapes(List.of(box("corpunk:torso", 4, 6, 2, 8)), NONE);

        assertNull(SocketFit.shapeOf(limb("corpunk:mystery")));
        assertTrue(SocketFit.fits(part("corpunk:torso"), limb("corpunk:mystery")));
    }

    @Test
    void aLimbWithNoSocketPartAtAllPlacesNoLimit() {
        CorpunkDataRegistry.publishShapes(List.of(box("corpunk:torso", 4, 6, 2, 8)), NONE);

        assertTrue(SocketFit.fits(null, limb("corpunk:torso")));
        assertTrue(SocketFit.fits(part("corpunk:torso"), null));
    }

    @Test
    void spaceIsComparedInBlocksSoTwoPitchesStillAgree() {
        // 2x3x1 cells at 4 voxels per block is exactly the 4x6x2 at 8 the socket offers.
        CorpunkDataRegistry.publishShapes(List.of(
                box("corpunk:torso", 4, 6, 2, 8),
                box("corpunk:torso_coarse", 2, 3, 1, 4)), NONE);

        assertNotNull(SocketFit.shapeOf(limb("corpunk:torso_coarse")));
        assertTrue(SocketFit.fits(part("corpunk:torso"), limb("corpunk:torso_coarse")));
    }

    private static LimbShape box(String id, int width, int height, int depth, int voxelsPerBlock) {
        List<Voxel> cells = new ArrayList<>();
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                for (int z = 0; z < depth; z++) cells.add(new Voxel(x, y, z));
            }
        }
        return LimbShape.of(id, cells, Voxel.ZERO, List.of(), voxelsPerBlock, Set.of());
    }

    private static AnatomySpec.LimbSpec part(String shapeRef) {
        return new AnatomySpec.LimbSpec(LimbId.parse("corpunk:torso"), BodySocket.of("torso"), shapeRef,
                List.of("collision"), 8, List.of("root.body"), null,
                List.of(0.0, 1.0, 0.0), List.of(0.3, 0.45, 0.2), Map.of(), Set.of(), null);
    }

    private static LimbInstance limb(String shapeId) {
        return new LimbInstance(UUID.randomUUID(), LimbId.parse("corpunk:torso"), shapeId,
                LimbAttributes.EMPTY, 1.0, Origin.unknown(), 0L, Set.of());
    }
}

package dev.utf28.corpunk.data;

import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Voxel;
import dev.utf28.corpunk.shape.ShapeProvider;
import dev.utf28.corpunk.shape.ShapeProviders;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The merge, not the parse: a reload has exactly one moment where files and code-provided shapes meet, and
 * {@code ShapeLoader.publish} is that moment. The order it decides there is the order an author can rely
 * on - write the JSON and it wins, contribute it from code and a pack can still pin it.
 */
class ShapeLoaderTest {

    private static final int MAX_EDGE = 16;

    private final ShapeLoader loader = new ShapeLoader(MAX_EDGE);

    @BeforeEach
    @AfterEach
    void startFromAnEmptyTable() {
        ShapeProviders.clear();
        CorpunkDataRegistry.publishShapes(List.of(), List.of());
    }

    private static LimbShape cube(String id, int edge) {
        Set<Voxel> cells = new TreeSet<>();
        for (int x = 0; x < edge; x++) {
            for (int y = 0; y < edge; y++) {
                for (int z = 0; z < edge; z++) cells.add(new Voxel(x, y, z));
            }
        }
        return LimbShape.of(id, Set.copyOf(cells), Voxel.ZERO, List.of(), 8, Set.of());
    }

    private static ShapeProvider provider(String source, LimbShape... given) {
        return new ShapeProvider() {
            @Override
            public int priority() {
                return 5;
            }

            @Override
            public String source() {
                return source;
            }

            @Override
            public Map<String, LimbShape> provide(ShapeProvider.Context context) {
                Map<String, LimbShape> out = new java.util.LinkedHashMap<>();
                for (LimbShape shape : given) out.put(shape.id(), shape);
                return out;
            }
        };
    }

    private List<ValidationIssue> publish(List<LimbShape> files) {
        List<ValidationIssue> issues = new ArrayList<>();
        loader.publish(files, issues, null);
        return issues;
    }

    private static boolean mentionsCode(List<ValidationIssue> issues, String code) {
        return issues.stream().anyMatch(issue -> issue.code().equals(code));
    }

    @Test
    void aContributedShapeReachesTheRegistry() {
        ShapeProviders.register(provider("corpunk_test", cube("corpunk:baked/creeper/head", 3)));
        publish(List.of());
        assertEquals(3, CorpunkDataRegistry.shape("corpunk:baked/creeper/head").width());
        assertEquals(1, CorpunkDataRegistry.shapeCount());
    }

    /** The direction an author can reason about: the file is the deliberate act, the mod is the guess. */
    @Test
    void aFileBeatsAProviderForTheSameIdAndSaysSo() {
        ShapeProviders.register(provider("corpunk_test", cube("corpunk:contested", 2)));
        List<ValidationIssue> issues = publish(List.of(cube("corpunk:contested", 5)));
        assertEquals(5, CorpunkDataRegistry.shape("corpunk:contested").width(), "the file must win");
        assertEquals(1, CorpunkDataRegistry.shapeCount(), "a contest must not create two shapes");
        assertTrue(mentionsCode(issues, ShapeJson.FAMILY + JsonCodes.CONTRIBUTION),
                issues.toString());
    }

    /** A provider is foreign code inside a reload, so its refusals become issues rather than a crash. */
    @Test
    void anUnusableContributionIsReportedInsteadOfBreakingTheReload() {
        ShapeProviders.register(provider("corpunk_test", cube("corpunk:good", 2),
                LimbShape.of("corpunk:pitch", Set.of(Voxel.ZERO), Voxel.ZERO, List.of(), 4, Set.of())));
        List<ValidationIssue> issues = publish(List.of(cube("corpunk:file", 1)));
        assertEquals(Set.of("corpunk:file", "corpunk:good"), CorpunkDataRegistry.shapes().keySet());
        assertTrue(mentionsCode(issues, ShapeJson.FAMILY + JsonCodes.CONTRIBUTION), issues.toString());
        assertTrue(issues.stream().anyMatch(issue -> issue.message().contains("voxels per block")),
                issues.toString());
    }

    /** Reloads replace: a shape that stops being contributed must stop being placeable. */
    @Test
    void theNextReloadDoesNotInheritThePreviousOne() {
        ShapeProviders.register(provider("corpunk_test", cube("corpunk:only_once", 2)));
        publish(List.of());
        assertEquals(1, CorpunkDataRegistry.shapeCount());
        ShapeProviders.clear();
        publish(List.of());
        assertEquals(0, CorpunkDataRegistry.shapeCount());
        assertNull(CorpunkDataRegistry.shape("corpunk:only_once"));
    }
}

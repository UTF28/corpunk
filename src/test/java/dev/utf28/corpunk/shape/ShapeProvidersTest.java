package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Voxel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Shapes imported from code rather than from a file. The rule these tests exist to protect is that the
 * imported route is not the easy route: it answers to the same pitch, size and contiguity checks a JSON
 * file does, and a bad contribution costs one shape instead of the reload.
 */
class ShapeProvidersTest {

    private static final int MAX_EDGE = 16;
    private static final ShapeProvider.Context CONTEXT = ShapeProvider.Context.offline(MAX_EDGE);

    @BeforeEach
    @AfterEach
    void startWithNoProviders() {
        ShapeProviders.clear();
    }

    private static LimbShape cube(String id, int edge, int voxelsPerBlock) {
        Set<Voxel> cells = new java.util.TreeSet<>();
        for (int x = 0; x < edge; x++) {
            for (int y = 0; y < edge; y++) {
                for (int z = 0; z < edge; z++) cells.add(new Voxel(x, y, z));
            }
        }
        return LimbShape.of(id, Set.copyOf(cells), Voxel.ZERO, List.of(), voxelsPerBlock, Set.of());
    }

    /** A tall thin column: over the edge limit without needing edge^3 cells to build. */
    private static Set<Voxel> column(int height) {
        Set<Voxel> out = new java.util.HashSet<>();
        for (int y = 0; y < height; y++) out.add(new Voxel(0, y, 0));
        return Set.copyOf(out);
    }

    private static ShapeProvider provider(String source, int priority, Map<String, LimbShape> given) {
        return new ShapeProvider() {
            @Override
            public int priority() {
                return priority;
            }

            @Override
            public String source() {
                return source;
            }

            @Override
            public Map<String, LimbShape> provide(ShapeProvider.Context context) {
                return given;
            }
        };
    }

    private static boolean mentions(List<String> warnings, String fragment) {
        return warnings.stream().anyMatch(w -> w.contains(fragment));
    }

    @Test
    void orderingIsPriorityThenSource() {
        ShapeProviders.register(provider("low", 1, Map.of()));
        ShapeProviders.register(provider("bravo", 10, Map.of()));
        ShapeProviders.register(provider("alpha", 10, Map.of()));
        assertEquals(List.of("alpha", "bravo", "low"),
                ShapeProviders.all().stream().map(ShapeProvider::source).toList());
        assertEquals(3, ShapeProviders.size());
    }

    /** Re-registering a source replaces it, so a double-registered mod cannot contribute a shape twice. */
    @Test
    void sameSourceReplacesRatherThanDuplicates() {
        ShapeProviders.register(provider("dup", 1, Map.of("corpunk:a", cube("corpunk:a", 2, 8))));
        ShapeProviders.register(provider("dup", 5, Map.of("corpunk:b", cube("corpunk:b", 2, 8))));
        assertEquals(1, ShapeProviders.size());
        assertEquals(Set.of("corpunk:b"), ShapeProviders.collect(CONTEXT).shapes().keySet());
    }

    @Test
    void higherPriorityProviderWinsAndSaysSo() {
        LimbShape weaker = cube("corpunk:shared", 2, 8);
        LimbShape stronger = cube("corpunk:shared", 3, 8);
        ShapeProviders.register(provider("weak", 1, Map.of("corpunk:shared", weaker)));
        ShapeProviders.register(provider("strong", 9, Map.of("corpunk:shared", stronger)));
        ShapeProviders.Contribution out = ShapeProviders.collect(CONTEXT);
        assertEquals(3, out.shapes().get("corpunk:shared").width());
        assertTrue(mentions(out.warnings(), "wins"), out.warnings().toString());
        assertTrue(mentions(out.warnings(), "strong"), out.warnings().toString());
    }

    /** Every refusal a file gets, minus the file. */
    @Test
    void badContributionsAreRefusedOneAtATime() {
        Map<String, LimbShape> given = new LinkedHashMap<>();
        given.put("corpunk:good", cube("corpunk:good", 2, 8));
        given.put("corpunk:mismatch", cube("corpunk:real", 2, 8));
        given.put("corpunk:pitch", cube("corpunk:pitch", 2, 4));
        given.put("corpunk:big", LimbShape.of("corpunk:big", column(MAX_EDGE + 4), Voxel.ZERO,
                List.of(), 8, Set.of()));
        given.put("corpunk:pieces", LimbShape.of("corpunk:pieces",
                Set.of(new Voxel(0, 0, 0), new Voxel(9, 9, 9)), Voxel.ZERO, List.of(), 8, Set.of()));
        ShapeProviders.register(provider("mixed", 3, given));

        ShapeProviders.Contribution out = ShapeProviders.collect(CONTEXT);
        assertEquals(Set.of("corpunk:good"), out.shapes().keySet(), out.shapes().toString());
        assertEquals(4, out.warnings().size(), out.warnings().toString());
        assertTrue(mentions(out.warnings(), "no shape") || mentions(out.warnings(), "under the key"),
                out.warnings().toString());
        assertTrue(mentions(out.warnings(), "voxels per block"), out.warnings().toString());
        assertTrue(mentions(out.warnings(), "grid limit"), out.warnings().toString());
        assertTrue(mentions(out.warnings(), "in pieces"), out.warnings().toString());
    }

    @Test
    void nullShapeAndNullMapAreRefusedWithoutCrashing() {
        Map<String, LimbShape> withNull = new HashMap<>();
        withNull.put("corpunk:null", null);
        withNull.put("corpunk:ok", cube("corpunk:ok", 1, 8));
        ShapeProviders.register(provider("nulls", 1, withNull));
        ShapeProviders.register(provider("nothing", 1, null));
        ShapeProviders.Contribution out = ShapeProviders.collect(CONTEXT);
        assertEquals(Set.of("corpunk:ok"), out.shapes().keySet());
        assertTrue(mentions(out.warnings(), "no shape"), out.warnings().toString());
    }

    /** One broken mod must not silence the mod that loads after it. */
    @Test
    void throwingProviderIsIsolated() {
        ShapeProviders.register(new ShapeProvider() {
            @Override
            public int priority() {
                return 100;
            }

            @Override
            public String source() {
                return "crashes";
            }

            @Override
            public Map<String, LimbShape> provide(ShapeProvider.Context context) {
                throw new IllegalStateException("no resources for you");
            }
        });
        ShapeProviders.register(provider("steady", 1, Map.of("corpunk:steady", cube("corpunk:steady", 2, 8))));
        ShapeProviders.Contribution out = ShapeProviders.collect(CONTEXT);
        assertEquals(Set.of("corpunk:steady"), out.shapes().keySet());
        assertTrue(mentions(out.warnings(), "threw IllegalStateException"), out.warnings().toString());
    }

    /** A provider with no name cannot be reported, so it cannot be installed either. */
    @Test
    void anonymousProvidersAreIgnored() {
        ShapeProviders.register(null);
        ShapeProviders.register(provider("   ", 1, Map.of("corpunk:x", cube("corpunk:x", 1, 8))));
        assertEquals(0, ShapeProviders.size());
        assertTrue(ShapeProviders.collect(CONTEXT).isEmpty());
    }

    /** The offline context is what datagen and tests use, and warning must never be fatal there. */
    @Test
    void offlineContextAcceptsWarnings() {
        CONTEXT.warn("nothing is listening");
        assertEquals(MAX_EDGE, CONTEXT.maxEdge());
        assertNull(CONTEXT.resources(), "the offline context carries no pack view");
    }
}

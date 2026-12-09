package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.volume.Voxel;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The procedural spelling's contract: a rule plus a seed is a shape, and the same rule plus the same seed
 * is the same shape on every machine.
 *
 * <p>Determinism is the property worth a test of its own. A generator that reached for
 * {@code Random} or a hash code would still pass a "does it produce cells" check and would then hand a
 * client and a server two different limbs from one file - which reads to a player exactly like a corrupted
 * save.
 */
class ShapeTemplateTest {

    @Test
    void aBoxWithoutNoiseIsExactlyABox() {
        Set<Voxel> cells = ShapeTemplate.generate(ShapeTemplate.BOX, 3, 2, 4, 12345L, 0.0);

        assertEquals(24, cells.size());
        assertEquals(new Voxel(0, 0, 0), cells.iterator().next());
        assertTrue(cells.contains(new Voxel(2, 1, 3)));
    }

    @Test
    void theSameSeedGivesTheSameCells() {
        Set<Voxel> first = ShapeTemplate.generate(ShapeTemplate.TAPERED, 4, 6, 4, 987654321L, 0.4);
        Set<Voxel> second = ShapeTemplate.generate(ShapeTemplate.TAPERED, 4, 6, 4, 987654321L, 0.4);

        assertEquals(first, second);
    }

    @Test
    void anotherSeedGivesAnotherLimb() {
        Set<Voxel> first = ShapeTemplate.generate(ShapeTemplate.TAPERED, 4, 6, 4, 1L, 0.4);
        Set<Voxel> second = ShapeTemplate.generate(ShapeTemplate.TAPERED, 4, 6, 4, 2L, 0.4);

        assertNotEquals(first, second, "a seed that changed nothing would make the field a lie");
    }

    @Test
    void withoutNoiseTheSeedDoesNotMatter() {
        assertEquals(ShapeTemplate.generate(ShapeTemplate.BOX, 3, 3, 3, 1L, 0.0),
                ShapeTemplate.generate(ShapeTemplate.BOX, 3, 3, 3, 999L, 0.0));
    }

    /** The knockout skips whatever would break the limb, so the file it produces always loads. */
    @Test
    void noiseNeverLeavesTheLimbInPieces() {
        for (long seed = 0; seed < 40; seed++) {
            for (double knockout : new double[]{0.1, 0.35, 0.6, 0.9}) {
                Set<Voxel> cells = ShapeTemplate.generate(ShapeTemplate.TAPERED, 4, 6, 4, seed, knockout);
                assertTrue(ShapeTemplate.contiguous(cells),
                        "seed " + seed + " at knockout " + knockout + " produced a limb in pieces");
                assertFalse(cells.isEmpty(), "seed " + seed + " erased the whole limb");
            }
        }
    }

    @Test
    void knockoutRemovesRoughlyTheFractionItWasAskedFor() {
        Set<Voxel> clean = ShapeTemplate.generate(ShapeTemplate.BOX, 5, 5, 5, 42L, 0.0);
        Set<Voxel> worn = ShapeTemplate.generate(ShapeTemplate.BOX, 5, 5, 5, 42L, 0.25);

        assertTrue(worn.size() < clean.size(), "knockout removed nothing");
        assertTrue(worn.size() >= clean.size() * 0.6,
                "knockout removed far more than a quarter: " + worn.size() + " of " + clean.size());
    }

    @Test
    void aTaperedTemplateNarrowsTowardsTheTop() {
        Set<Voxel> cells = ShapeTemplate.generate(ShapeTemplate.TAPERED, 5, 6, 5, 0L, 0.0);

        assertTrue(cells.contains(new Voxel(0, 0, 0)), "the base keeps its full footprint");
        assertFalse(cells.contains(new Voxel(0, 5, 0)), "the top has shrunk in from the corner");
        assertEquals(25, cells.stream().filter(v -> v.y() == 0).toList().size());
    }

    /** A taper may eat the upper layers, but layer zero always survives - so a template is never empty. */
    @Test
    void aTemplateThatWouldTaperAwayStillKeepsItsBase() {
        Set<Voxel> cells = ShapeTemplate.generate(ShapeTemplate.TAPERED, 2, 9, 2, 0L, 0.0);

        assertEquals(12, cells.size(), "three full layers, then the taper has eaten the rest");
        assertTrue(cells.stream().allMatch(v -> v.y() <= 2));
    }

    @Test
    void anImpossibleTemplateIsRefusedRatherThanTrimmed() {
        assertThrows(IllegalArgumentException.class,
                () -> ShapeTemplate.generate("blob", 3, 3, 3, 0L, 0.0));
        assertThrows(IllegalArgumentException.class,
                () -> ShapeTemplate.generate(ShapeTemplate.BOX, 0, 3, 3, 0L, 0.0));
        assertThrows(IllegalArgumentException.class,
                () -> ShapeTemplate.generate(ShapeTemplate.BOX, 3, 3, 3, 0L, 1.5));
        assertThrows(IllegalArgumentException.class,
                () -> ShapeTemplate.generate(ShapeTemplate.BOX, 3, 3, 3, 0L, -0.1));
    }

    @Test
    void theHashIsStableAndSeedSensitive() {
        Voxel v = new Voxel(1, 2, 3);
        assertEquals(ShapeTemplate.hash(7L, v), ShapeTemplate.hash(7L, new Voxel(1, 2, 3)));
        assertNotEquals(ShapeTemplate.hash(7L, v), ShapeTemplate.hash(8L, v));
        assertNotEquals(ShapeTemplate.hash(7L, v), ShapeTemplate.hash(7L, new Voxel(3, 2, 1)));
    }

    @Test
    void generatedCellsAreAlreadyNormalised() {
        Set<Voxel> cells = ShapeTemplate.generate(ShapeTemplate.TAPERED, 4, 6, 4, 5L, 0.3);

        assertEquals(new HashSet<>(cells), cells, "the template must not hand out duplicates");
        assertEquals(0, cells.stream().mapToInt(Voxel::x).min().orElseThrow());
        assertEquals(0, cells.stream().mapToInt(Voxel::y).min().orElseThrow());
        assertEquals(0, cells.stream().mapToInt(Voxel::z).min().orElseThrow());
    }
}

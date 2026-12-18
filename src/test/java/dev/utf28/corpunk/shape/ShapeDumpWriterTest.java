package dev.utf28.corpunk.shape;

import com.google.gson.JsonParser;
import dev.utf28.corpunk.core.shape.BakeProvenance;
import dev.utf28.corpunk.core.shape.LimbBake;
import dev.utf28.corpunk.core.volume.BusKind;
import dev.utf28.corpunk.core.volume.ConnectorCell;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.PinKind;
import dev.utf28.corpunk.core.volume.Voxel;
import dev.utf28.corpunk.data.ShapeJson;
import dev.utf28.corpunk.data.ShapeLoader;
import dev.utf28.corpunk.data.ValidationIssue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The promise a bake has to keep: the file it writes is read back by {@code data/ShapeJson} as the same
 * shape, digest included. If this round-trip breaks, every committed limb silently changes size the next
 * time someone reloads the pack.
 */
class ShapeDumpWriterTest {

    private static final int MAX_EDGE = 16;

    private static LimbShape baked() {
        List<Voxel> cells = new ArrayList<>();
        for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 8; y++) {
                for (int z = 0; z < 4; z++) cells.add(new Voxel(x, y, z));
            }
        }
        // A 2x2 hole makes the geometry non-cuboid, which is what a layers dump has to survive.
        cells.remove(new Voxel(1, 4, 1));
        cells.remove(new Voxel(2, 4, 2));
        return LimbShape.of("corpunk:baked/minecraft:zombie/left_arm", Set.copyOf(cells),
                new Voxel(1, 7, 1), List.of(
                new ConnectorCell("shoulder", new Voxel(1, 7, 1), new Voxel(0, 1, 0), BusKind.STRUCTURE,
                        PinKind.MALE, "corpunk:standard-8", 3, Set.of("corpunk:limb", "带中文标签"))),
                8, Set.of(3, 7));
    }

    private static BakeProvenance provenance() {
        return BakeProvenance.model("minecraft:zombie", "left_arm", "20.0,0.0,-10.0");
    }

    @Test
    void aDumpReadsBackAsTheSameShape() {
        LimbShape original = baked();
        String text = ShapeDumpWriter.json(original, provenance());
        List<ValidationIssue> warnings = new ArrayList<>();
        LimbShape reparsed = ShapeJson.parse(JsonParser.parseString(text).getAsJsonObject(), MAX_EDGE,
                warnings, "corpunk:dump");
        assertEquals(original.digest(), reparsed.digest(), "the committed file would change the limb");
        assertEquals(original.cells(), reparsed.cells());
        assertEquals(original.anchor(), reparsed.anchor());
        assertEquals(original.width() + "x" + original.height() + "x" + original.depth(),
                reparsed.width() + "x" + reparsed.height() + "x" + reparsed.depth());
        assertEquals(original.connectors().size(), reparsed.connectors().size());
        assertEquals(List.of("shoulder"),
                reparsed.connectors().stream().map(ConnectorCell::id).toList());
        assertEquals(original.forbiddenOrientations(), reparsed.forbiddenOrientations());
        assertTrue(warnings.isEmpty(), "a dump should not need apologies: " + warnings);
    }

    /** Write one spelling only, so the two others cannot disagree with it later. */
    @Test
    void dumpIsLayersOnlyInAFixedKeyOrder() {
        String text = ShapeDumpWriter.json(baked(), provenance());
        assertTrue(text.contains("\"layers\""), text);
        assertFalse(text.contains("\"cells\""), "cells would double the file and invite drift");
        assertFalse(text.contains("\"boxes\""), text);
        List<String> keys = List.of("schema_version", "\"id\"", "voxels_per_block", "anchor", "layers",
                "connectors", "forbidden_orientations", "derived_from");
        int last = -1;
        for (String key : keys) {
            int at = text.indexOf(key);
            assertTrue(at > last, key + " is out of order");
            last = at;
        }
    }

    /** A diff of two bakes should show moved voxels and nothing else, so the bytes are pinned. */
    @Test
    void dumpIsByteStableAndUsesLfOnly() {
        String first = ShapeDumpWriter.json(baked(), provenance());
        assertEquals(first, ShapeDumpWriter.json(baked(), provenance()), "same shape, different bytes");
        assertFalse(first.contains("\r"), "a committed file must not depend on the writer's platform");
        assertTrue(first.endsWith("}\n"), first.substring(first.length() - 4));
        for (String line : first.split("\n", -1)) {
            assertFalse(line.endsWith(" "), "trailing space: [" + line + "]");
        }
        assertTrue(first.contains("\"entity_type\": \"minecraft:zombie\""), first);
        assertTrue(first.contains("\"pose\": \"20.0,0.0,-10.0\""), first);
        assertTrue(first.contains("\"tool\": \"vanilla_model\""), first);
    }

    /** Non-ASCII survives as UTF-8, quotes and backslashes do not break the string they are inside. */
    @Test
    void stringsAreEscapedWithoutAJsonLibrary() {
        String text = ShapeDumpWriter.json(baked(), provenance());
        assertTrue(text.contains("带中文标签"), "the gauge label should stay readable in the file");
        assertTrue(text.chars().allMatch(c -> c >= 0x20 || c == 10), "only LF may be a control char");
        String quoted = ShapeDumpWriter.json(LimbShape.of("corpunk:odd\"id", Set.of(Voxel.ZERO),
                Voxel.ZERO, List.of(), 8, Set.of()), null);
        assertTrue(quoted.contains("\\\""), quoted);
        assertFalse(quoted.contains("derived_from"), "a provenance-less dump omits the block");
    }

    /** The two constants exist in another package; the day they drift, dumps stop loading. */
    @Test
    void directoryAndSchemaStillMatchWhatTheLoaderReads() {
        // The writer spells the tree under data/, so it carries the namespace the loader's directory
        // deliberately leaves out: data/<namespace>/<ShapeLoader.DIRECTORY>.
        assertEquals(dev.utf28.corpunk.CP.MODID + "/" + ShapeLoader.DIRECTORY, ShapeDumpWriter.DIRECTORY);
        assertEquals(ShapeJson.SCHEMA, ShapeDumpWriter.SCHEMA);
    }

    @Test
    void pathsStayInsideTheirOwnFolder() {
        String relative = ShapeDumpWriter.relativePath("corpunk:baked/minecraft:zombie/left_arm");
        assertEquals("data/corpunk/limb_shape/corpunk/baked/minecraft_zombie/left_arm.json", relative);
        Path root = Path.of("pack").toAbsolutePath();
        assertEquals(root.resolve(relative.substring("data/".length())),
                ShapeDumpWriter.resolve(root, "corpunk:baked/minecraft:zombie/left_arm"),
                "the folder spelling and the file spelling must name one file, not two");
        Path escape = ShapeDumpWriter.resolve(root, "corpunk:../../evil");
        assertTrue(escape.startsWith(root.normalize()), "escaped the data root: " + escape);
        assertEquals(root.resolve("corpunk/limb_shape/corpunk/evil.json"), escape);
        assertFalse(escape.toString().contains(".."), escape.toString());
    }

    /**
     * A Gradle checkout and a live world want different homes: the checkout is where a bake belongs so it
     * gets committed, the world's datapack folder is where a {@code /reload} will look.
     */
    /** The command hands in the world directory, so the checkout must be found by walking up from it. */
    @Test
    void suggestRootFindsTheDevWorkspaceFirst(@TempDir Path tmp) throws IOException {
        Path project = tmp.resolve("corpunk");
        Files.createDirectories(project.resolve("src/main/resources/META-INF"));
        Files.writeString(project.resolve("src/main/resources/META-INF/mods.toml"), "modId=\"corpunk\"\n");
        assertEquals(project.resolve("src/generated/resources/data"),
                ShapeDumpWriter.suggestRoot(project.resolve("run/saves/New World"),
                        project.resolve("run/saves/New World/datapacks")));

        Path world = tmp.resolve("server/world");
        assertEquals(world.resolve("datapacks/corpunk_bake/data"),
                ShapeDumpWriter.suggestRoot(world, world.resolve("datapacks")));
        assertEquals(tmp.resolve("corpunk/bake/data"), ShapeDumpWriter.suggestRoot(tmp, null));
    }

    /** Four directories up is still this checkout; five is somebody else's folder and must be ignored. */
    @Test
    void theDevLookupDoesNotClimbForever(@TempDir Path tmp) throws IOException {
        Files.createDirectories(tmp.resolve("src/generated/resources/data"));
        assertEquals(tmp.resolve("src/generated/resources/data"),
                ShapeDumpWriter.suggestRoot(tmp.resolve("a/b/c"), null));
        assertEquals(tmp.resolve("a/b/c/d/corpunk/bake/data"),
                ShapeDumpWriter.suggestRoot(tmp.resolve("a/b/c/d"), null));
    }

    @Test
    void writeMakesFoldersAndRefusesToClobber(@TempDir Path root) throws IOException {
        LimbShape shape = baked();
        ShapeDumpWriter.Dump first = ShapeDumpWriter.write(root, shape, provenance(), false);
        assertTrue(first.written());
        assertTrue(Files.exists(first.path()));
        assertEquals(first.json(), Files.readString(first.path(), StandardCharsets.UTF_8));
        assertEquals(first.json().getBytes(StandardCharsets.UTF_8).length, first.bytes());
        assertFalse(first.path().getFileName().toString().contains(":"),
                "a colon in an id must not reach the filesystem");

        ShapeDumpWriter.Dump again = ShapeDumpWriter.write(root, shape, provenance(), false);
        assertFalse(again.written(), "an existing bake is reported, not replaced");
        assertEquals(Files.readString(again.path(), StandardCharsets.UTF_8), first.json());

        assertTrue(ShapeDumpWriter.write(root, shape, provenance(), true).written());
    }

    /** An id with nothing in it has no folder and no file name, so inventing one would hide the caller. */
    @Test
    void emptyIdsAreRefused(@TempDir Path root) {
        assertThrows(IllegalArgumentException.class, () -> ShapeDumpWriter.relativePath("   "));
        assertThrows(IllegalArgumentException.class, () -> ShapeDumpWriter.resolve(root, null));
    }
}

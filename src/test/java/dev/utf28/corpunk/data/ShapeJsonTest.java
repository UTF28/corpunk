package dev.utf28.corpunk.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.utf28.corpunk.core.volume.ConnectorCell;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Voxel;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The contract B1 is graded on: a bad shape file costs that file, and the message says exactly which
 * field. Codes and pointers are asserted because {@code docs/dev/数据格式.md} §4 promises them to pack
 * authors and CI, and both survive refactors only when a test holds them still.
 */
class ShapeJsonTest {

    private static final int MAX_EDGE = 16;

    private static JsonObject json(String raw) {
        return JsonParser.parseString(raw).getAsJsonObject();
    }

    private static LimbShape parse(String raw, List<ValidationIssue> warnings) {
        return ShapeJson.parse(json(raw), MAX_EDGE, warnings, "corpunk:test");
    }

    private static String codeOf(JsonDataException e) {
        return e.code();
    }

    private static List<ValidationIssue> warnsOf(String raw) {
        List<ValidationIssue> warnings = new ArrayList<>();
        ShapeJson.parse(json(raw), MAX_EDGE, warnings, "corpunk:test");
        return warnings;
    }

    private static final String ARM = """
            { "id": "corpunk:arm", "anchor": [1, 6, 1],
              "layers": [ ["#.#","###","#.#","#.#",".#.",".#.",".#."],
                          ["#C#","###","###","###","#C#","###","#C#"],
                          ["###","###","#.#","#.#",".#.",".#.",".#."] ],
              "connectors": [ { "id":"shoulder", "cell":[1,6,1], "normal":[0,1,0],
                                "bus":"NERVE", "pin":"MALE", "channels":2 } ] }
            """;

    @Test
    void readsTheShippedBaselineShape() throws IOException {
        List<ValidationIssue> warnings = new ArrayList<>();
        LimbShape shape = ShapeJson.parse(readResource("data/corpunk/limb_shape/corpunk/arm_left.json"),
                MAX_EDGE, warnings, "corpunk:arm_left");

        assertEquals("corpunk:arm_left", shape.id());
        assertEquals(3, shape.width());
        assertEquals(7, shape.height());
        assertEquals(3, shape.depth());
        assertEquals(45, shape.cellCount(), "the arm is meant to be 30-45 cells, not a solid brick");
        assertTrue(shape.isContiguous());
        assertEquals(3, shape.connectors().size());
        assertEquals(new Voxel(1, 6, 1), shape.anchor());
        assertEquals(8, shape.voxelsPerBlock());
        assertTrue(warnings.isEmpty(), "shipped data must load silently, or nobody reads the warnings: "
                + warnings);
    }

    @Test
    void cellsAndLayersDescribingTheSameMeatAgreeOnDigest() {
        List<ValidationIssue> warnings = new ArrayList<>();
        LimbShape layered = parse(ARM, warnings);
        StringBuilder cells = new StringBuilder("{ \"id\": \"corpunk:arm\", \"anchor\": [1,6,1], \"cells\": [");
        for (int z = 0; z < 3; z++) {
            for (int y = 0; y < 7; y++) {
                for (int x = 0; x < 3; x++) {
                    if (!layered.cells().contains(new Voxel(x, y, z))) continue;
                    cells.append('[').append(x).append(',').append(y).append(',').append(z).append("],");
                }
            }
        }
        LimbShape spelled = parse(cells.substring(0, cells.length() - 1)
                + "], \"connectors\":[{\"id\":\"shoulder\",\"cell\":[1,6,1],\"normal\":[0,1,0],"
                + "\"bus\":\"NERVE\",\"pin\":\"MALE\",\"channels\":2}] }", warnings);

        assertEquals(layered.digest(), spelled.digest(),
                "two spellings of one shape must not become two shapes in the index");
        assertEquals(layered.cellCount(), spelled.cellCount());
    }

    @Test
    void connectorMetadataSurvivesIntoTheShape() {
        LimbShape shape = parse(ARM, new ArrayList<>());
        ConnectorCell pin = shape.connectors().get(0);

        assertEquals("shoulder", pin.id());
        assertEquals(new Voxel(1, 6, 1), pin.local());
        assertEquals(new Voxel(0, 1, 0), pin.normal());
        assertEquals(dev.utf28.corpunk.core.volume.BusKind.NERVE, pin.bus());
        assertEquals(dev.utf28.corpunk.core.volume.PinKind.MALE, pin.pin());
        assertEquals(2, pin.channels());
        assertEquals("corpunk:standard-8", pin.gauge(), "an omitted gauge takes the mod default");
    }

    @Test
    void busAndPinAreCaseInsensitive() {
        ConnectorCell pin = parse("""
                { "id":"corpunk:x", "boxes":[[[0,0,0],[0,0,0]]],
                  "connectors":[{"id":"a","cell":[0,0,0],"bus":"energy","pin":"female"}] }
                """, new ArrayList<>()).connectors().get(0);

        assertEquals(dev.utf28.corpunk.core.volume.BusKind.ENERGY, pin.bus());
        assertEquals(dev.utf28.corpunk.core.volume.PinKind.FEMALE, pin.pin());
    }

    @Test
    void unknownShapeCharNamesTheBlockAndTheCharacter() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse("""
                { "id":"corpunk:x", "layers":[["#.","+."]] }
                """, new ArrayList<>()));

        assertEquals("S" + JsonCodes.UNKNOWN_TOKEN, codeOf(e));
        assertEquals("/layers", e.pointer());
        assertTrue(e.getMessage().contains("unknown shape char"), e.getMessage());
    }

    @Test
    void twoGeometryBlocksWarnAndLayersWins() {
        List<ValidationIssue> warnings = warnsOf("""
                { "id":"corpunk:x", "layers":[["##"],["##"]], "boxes":[[[0,0,0],[3,3,3]]] }
                """);

        assertEquals(1, warnings.size());
        assertEquals("S" + JsonCodes.DUPLICATE, warnings.get(0).code());
        assertEquals("/boxes", warnings.get(0).pointer(), "the ignored block is the one to point at");
        LimbShape shape = parse("""
                { "id":"corpunk:x", "layers":[["##"],["##"]], "boxes":[[[0,0,0],[3,3,3]]] }
                """, new ArrayList<>());
        assertEquals(4, shape.cellCount(), "layers is 2x2x1, not the 4x4x4 box that was also declared");
    }

    @Test
    void noGeometryAtAllIsAMissingError() {
        JsonDataException e = assertThrows(JsonDataException.class,
                () -> parse("{ \"id\":\"corpunk:x\" }", new ArrayList<>()));

        assertEquals("S" + JsonCodes.MISSING, codeOf(e));
        assertTrue(e.getMessage().contains("layers"), e.getMessage());
    }

    @Test
    void disconnectedCellsAreRefusedRatherThanSplitApart() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse("""
                { "id":"corpunk:x", "cells":[[0,0,0],[4,0,0]] }
                """, new ArrayList<>()));

        assertEquals("S" + JsonCodes.NOT_CONTIGUOUS, codeOf(e));
        assertEquals("/cells", e.pointer());
    }

    @Test
    void oversizedEdgeIsRefusedNotTruncated() {
        JsonDataException e = assertThrows(JsonDataException.class, () ->
                ShapeJson.parse(json("{ \"id\":\"corpunk:x\", \"boxes\":[[[0,0,0],[4,0,0]]] }"),
                        2, new ArrayList<>(), "corpunk:test"));

        assertEquals("S" + JsonCodes.OUT_OF_RANGE, codeOf(e));
        assertEquals("/boxes", e.pointer());
        assertTrue(e.getMessage().contains("width"), e.getMessage());
    }

    @Test
    void anchorOutsideTheMeatWarnsAndClamps() {
        List<ValidationIssue> warnings = new ArrayList<>();
        LimbShape shape = parse("""
                { "id":"corpunk:x", "anchor":[9,9,9], "layers":[["##"],["##"]] }
                """, warnings);

        assertEquals(1, warnings.size());
        assertEquals("S" + JsonCodes.CLAMPED, warnings.get(0).code());
        assertEquals("/anchor", warnings.get(0).pointer());
        assertEquals(new Voxel(0, 0, 0), shape.anchor(), "normalisation moves a floating anchor onto meat");
    }

    @Test
    void connectorOnAnEmptyCellIsRefused() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse("""
                { "id":"corpunk:x", "layers":[["##"],["##"]],
                  "connectors":[{"id":"a","cell":[2,0,0]}] }
                """, new ArrayList<>()));

        assertEquals("S" + JsonCodes.OUT_OF_RANGE, codeOf(e));
        assertEquals("/connectors/0/cell", e.pointer());
    }

    @Test
    void connectorWithoutACellIsMissing() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse("""
                { "id":"corpunk:x", "layers":[["##"],["##"]], "connectors":[{"id":"a"}] }
                """, new ArrayList<>()));

        assertEquals("S" + JsonCodes.MISSING, codeOf(e));
        assertEquals("/connectors/0/cell", e.pointer());
    }

    @Test
    void duplicateConnectorIdIsRefused() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse("""
                { "id":"corpunk:x", "layers":[["##"],["##"]],
                  "connectors":[{"id":"a","cell":[0,0,0]},{"id":"a","cell":[1,0,0]}] }
                """, new ArrayList<>()));

        assertEquals("S" + JsonCodes.DUPLICATE, codeOf(e));
        assertEquals("/connectors/1/id", e.pointer());
    }

    @Test
    void diagonalConnectorNormalIsRefused() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse("""
                { "id":"corpunk:x", "layers":[["##"],["##"]],
                  "connectors":[{"id":"a","cell":[0,0,0],"normal":[1,1,0]}] }
                """, new ArrayList<>()));

        assertEquals("S" + JsonCodes.OUT_OF_RANGE, codeOf(e));
        assertEquals("/connectors/0/normal", e.pointer());
    }

    @Test
    void unknownBusNameIsRefusedWithTheEnumList() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse("""
                { "id":"corpunk:x", "layers":[["##"],["##"]],
                  "connectors":[{"id":"a","cell":[0,0,0],"bus":"plasma"}] }
                """, new ArrayList<>()));

        assertEquals("S" + JsonCodes.UNKNOWN_TOKEN, codeOf(e));
        assertEquals("/connectors/0/bus", e.pointer());
        assertTrue(e.getMessage().contains("structure"), "the message has to list what is allowed: "
                + e.getMessage());
    }

    @Test
    void channelsOutsideOneToSixteenIsRefused() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse("""
                { "id":"corpunk:x", "layers":[["##"],["##"]],
                  "connectors":[{"id":"a","cell":[0,0,0],"channels":40}] }
                """, new ArrayList<>()));

        assertEquals("S" + JsonCodes.OUT_OF_RANGE, codeOf(e));
        assertEquals("/connectors/0/channels", e.pointer());
    }

    @Test
    void newerSchemaRefusesTheFileWithoutGuessing() {
        JsonDataException e = assertThrows(JsonDataException.class,
                () -> parse("{ \"id\":\"corpunk:x\", \"schema_version\":2, \"layers\":[[\"#\"]] }",
                        new ArrayList<>()));

        assertEquals("S" + JsonCodes.NEWER_SCHEMA, codeOf(e));
        assertEquals("/schema_version", e.pointer());
    }

    @Test
    void quotedNumberIsATypeErrorNotASilentCoercion() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse("""
                { "id":"corpunk:x", "voxels_per_block":"8", "layers":[["#"]] }
                """, new ArrayList<>()));

        assertEquals("S" + JsonCodes.WRONG_TYPE, codeOf(e));
        assertEquals("/voxels_per_block", e.pointer());
    }

    @Test
    void offPitchVoxelsPerBlockIsRefusedBecauseBakeWouldDisagree() {
        JsonDataException e = assertThrows(JsonDataException.class,
                () -> parse("{ \"id\":\"corpunk:x\", \"voxels_per_block\":4, \"layers\":[[\"#\"]] }",
                        new ArrayList<>()));

        assertEquals("S" + JsonCodes.OUT_OF_RANGE, codeOf(e));
        assertTrue(e.getMessage().contains("adr/0002"), "the message must say where the decision lives");
    }

    @Test
    void misspeltFieldWarnsInsteadOfBeingIgnored() {
        List<ValidationIssue> warnings = warnsOf("""
                { "id":"corpunk:x", "voxel_per_block":8, "layers":[["##"],["##"]] }
                """);

        assertEquals(1, warnings.size());
        assertEquals("S" + JsonCodes.UNKNOWN_TOKEN, warnings.get(0).code());
        assertEquals("/voxel_per_block", warnings.get(0).pointer());
        assertFalse(warnings.get(0).blocks(), "a typo the loader can work around is a warning, not a skip");
    }

    @Test
    void forbiddenOrientationIndexIsValidated() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse("""
                { "id":"corpunk:x", "layers":[["##"],["##"]], "forbidden_orientations":[0,24] }
                """, new ArrayList<>()));

        assertEquals("S" + JsonCodes.OUT_OF_RANGE, codeOf(e));
        assertEquals("/forbidden_orientations/1", e.pointer());
    }

    @Test
    void forbiddenOrientationsReachTheShape() {
        LimbShape shape = parse("""
                { "id":"corpunk:x", "layers":[["##"],["##"]], "forbidden_orientations":[3,7] }
                """, new ArrayList<>());

        assertEquals(2, shape.forbiddenOrientations().size());
        assertTrue(shape.allows(dev.utf28.corpunk.core.volume.Orientation.byIndex(0)));
        assertFalse(shape.allows(dev.utf28.corpunk.core.volume.Orientation.byIndex(3)));
    }

    @Test
    void backwardsBoxCornersAreRefused() {
        JsonDataException e = assertThrows(JsonDataException.class,
                () -> parse("{ \"id\":\"corpunk:x\", \"boxes\":[[[3,0,0],[0,0,0]]] }", new ArrayList<>()));

        assertEquals("S" + JsonCodes.OUT_OF_RANGE, codeOf(e));
        assertEquals("/boxes/0", e.pointer());
    }

    @Test
    void derivedFromIsAcceptedQuietly() {
        List<ValidationIssue> warnings = warnsOf("""
                { "id":"corpunk:x", "layers":[["##"],["##"]],
                  "derived_from":{"entity_type":"minecraft:zombie","part":"left_arm","tool":"/corpunk shape bake"} }
                """);

        assertTrue(warnings.isEmpty(), "provenance is write-side metadata, not an unknown field: " + warnings);
    }

    @Test
    void missingIdIsReportedAgainstTheDocumentRoot() {
        JsonDataException e = assertThrows(JsonDataException.class,
                () -> parse("{ \"layers\":[[\"#\"]] }", new ArrayList<>()));

        assertEquals("S" + JsonCodes.MISSING, codeOf(e));
        assertEquals("/id", e.pointer());
    }

    private static JsonObject readResource(String path) throws IOException {
        try (InputStream in = ShapeJsonTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, path + " must be on the test classpath, otherwise the shipped data is untested");
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}

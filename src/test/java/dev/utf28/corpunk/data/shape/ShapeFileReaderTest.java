package dev.utf28.corpunk.data.shape;

import com.google.gson.Gson;
import dev.utf28.corpunk.core.volume.BusKind;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.PinKind;
import dev.utf28.corpunk.core.volume.Voxel;
import dev.utf28.corpunk.data.ValidationIssue;
import dev.utf28.corpunk.shape.ShapeDoc;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The promise this file guards is in {@code docs/dev/数据格式.md} §4: a bad {@code limb_shape} costs
 * one shape, never a reload. That is only true if nothing throws out of the reader, so every broken
 * input below is fed through the same call a datapack would and asserted to come back as an issue.
 *
 * <p>These tests run without Minecraft, which is the point — the whole {@code limb_shape} read path
 * ({@link ShapeFileReader}, {@link LoadContext}, {@code ValidationIssue}, {@code ShapeDoc}) is
 * game-free and therefore belongs to L1.5, not to a running client.
 */
class ShapeFileReaderTest {

    private static final String LABEL = "corpunk:limb_shape/corpunk/test_arm.json";

    private static LoadContext ctx(int maxEdge) {
        return new LoadContext(maxEdge, new Gson());
    }

    private static Optional<LimbShape> read(String text, LoadContext ctx) {
        return ShapeFileReader.fromText(LABEL, text, ctx.maxEdge(), ctx);
    }

    private static List<String> codes(List<ValidationIssue> issues) {
        return issues.stream().map(ValidationIssue::code).toList();
    }

    /** Four cells in a column plus a solid anchor: the smallest file that should load silently. */
    private static final String VALID = """
            {
              "schema_version": 1,
              "id": "corpunk:test_arm",
              "voxels_per_block": 8,
              "anchor": [1, 2, 3],
              "cells": [[1, 0, 3], [1, 1, 3], [1, 2, 3], [1, 3, 3]]
            }""";

    @Test
    void validFileLoadsWithoutComplaint() {
        LoadContext ctx = ctx(ShapeDoc.MAX_EDGE);
        Optional<LimbShape> shape = read(VALID, ctx);
        assertTrue(shape.isPresent(), () -> "should have loaded, issues: " + ctx.peek());
        assertEquals(List.of(), ctx.peek().stream().map(ValidationIssue::formatted).toList());
        assertEquals("corpunk:test_arm", shape.get().id());
        assertEquals(4, shape.get().cellCount());
        assertEquals(8, shape.get().voxelsPerBlock());
    }

    @Test
    void provenanceMembersRideAlongWithoutBotheringTheCompile() {
        // derived_from exists so a bake can be traced back to a model; it must never be a rejection.
        LoadContext ctx = ctx(ShapeDoc.MAX_EDGE);
        Optional<LimbShape> shape = read(VALID.replace("\"anchor\"",
                "\"derived_from\": {\"entity_type\": \"minecraft:cow\", \"bone\": \"arm\", \"vpb\": 8}, \"anchor\""), ctx);
        assertTrue(shape.isPresent(), () -> "issues: " + codes(ctx.peek()));
        assertEquals(List.of(), codes(ctx.peek()));
    }

    @Test
    void layersCellsAndBoxesAllReachTheKernel() {
        Optional<LimbShape> viaLayers = read("""
                {"schema_version": 1, "id": "corpunk:test_arm", "voxels_per_block": 8,
                 "anchor": [0, 0, 0], "layers": [["#"]]}""", ctx(ShapeDoc.MAX_EDGE));
        Optional<LimbShape> viaCells = read("""
                {"schema_version": 1, "id": "corpunk:test_arm", "voxels_per_block": 8,
                 "anchor": [0, 0, 0], "cells": [[0, 0, 0]]}""", ctx(ShapeDoc.MAX_EDGE));
        Optional<LimbShape> viaBoxes = read("""
                {"schema_version": 1, "id": "corpunk:test_arm", "voxels_per_block": 8,
                 "anchor": [0, 0, 0], "boxes": [[[0, 0, 0], [0, 0, 0]]]}""", ctx(ShapeDoc.MAX_EDGE));
        assertTrue(viaLayers.isPresent() && viaCells.isPresent() && viaBoxes.isPresent());
        assertEquals(viaCells.get().digest(), viaLayers.get().digest());
        assertEquals(viaCells.get().digest(), viaBoxes.get().digest());
    }

    @Test
    void aFileAndAHandBuiltShapeOfTheSameGeometryAgreeOnDigest() {
        // ADR-0004's whole premise: the committed JSON and a client bake of the same geometry must be
        // comparable, so the loader may not introduce a normalisation the builder does not.
        Set<Voxel> cells = new TreeSet<>();
        cells.add(new Voxel(1, 0, 3));
        cells.add(new Voxel(1, 1, 3));
        cells.add(new Voxel(1, 2, 3));
        cells.add(new Voxel(1, 3, 3));
        LimbShape hand = LimbShape.of("corpunk:test_arm", cells, new Voxel(1, 2, 3), List.of(), 8, Set.of());
        LimbShape loaded = read(VALID, ctx(ShapeDoc.MAX_EDGE)).orElseThrow();
        assertEquals(hand.digest(), loaded.digest());
        assertEquals(hand.anchor(), loaded.anchor());
    }

    @Test
    void malformedTextIsAnIssueNotAnException() {
        LoadContext ctx = ctx(ShapeDoc.MAX_EDGE);
        assertTrue(read("{\"id\": ", ctx).isEmpty());
        assertEquals(List.of("S0015"), codes(ctx.peek()));
        assertEquals(LABEL, ctx.peek().get(0).sourceId(),
                "the author has to see which file broke, and a file-level code is not a limb id");
        assertTrue(ctx.peek().get(0).blocks());
    }

    @Test
    void emptyAndNullFilesSaySo() {
        LoadContext empty = ctx(ShapeDoc.MAX_EDGE);
        assertTrue(read("", empty).isEmpty());
        assertTrue(empty.peek().get(0).message().contains("empty"), empty.peek().toString());

        LoadContext nulls = ctx(ShapeDoc.MAX_EDGE);
        assertTrue(read("null", nulls).isEmpty());
        assertEquals(List.of("S0015"), codes(nulls.peek()));
    }

    @Test
    void topLevelThatIsNotAnObjectIsRejected() {
        LoadContext array = ctx(ShapeDoc.MAX_EDGE);
        assertTrue(read("[1, 2, 3]", array).isEmpty());
        assertEquals(List.of("S0015"), codes(array.peek()));

        LoadContext number = ctx(ShapeDoc.MAX_EDGE);
        assertTrue(read("3", number).isEmpty());
        assertTrue(number.peek().get(0).message().contains("object"), number.peek().toString());
    }

    @Test
    void missingTreeIsRejected() {
        LoadContext ctx = ctx(ShapeDoc.MAX_EDGE);
        assertTrue(ShapeFileReader.fromJson(LABEL, null, ctx.maxEdge(), ctx).isEmpty());
        assertEquals(List.of("S0015"), codes(ctx.peek()));
    }

    @Test
    void wrongFieldTypesComeBackAsS0020ForEveryWayGsonCanFail() {
        // Gson is the messy part: getAsInt on "x" throws NumberFormatException, on true throws
        // UnsupportedOperationException, getAsJsonArray on a primitive throws IllegalStateException.
        // A catch list that names only one of them abandons the reload through the others.
        for (String broken : List.of(
                "{\"schema_version\":1,\"id\":\"corpunk:t\",\"cells\":[[\"x\",0,0]]}",
                "{\"schema_version\":1,\"id\":\"corpunk:t\",\"voxels_per_block\":true,\"cells\":[[0,0,0]]}",
                "{\"schema_version\":1,\"id\":\"corpunk:t\",\"layers\":[{\"a\":1}],\"cells\":[[0,0,0]]}")) {
            LoadContext ctx = ctx(ShapeDoc.MAX_EDGE);
            // The guard is that this line never propagates.
            ShapeFileReader.fromText(LABEL, broken, ctx.maxEdge(), ctx);
            assertEquals(List.of("S0020"), codes(ctx.peek()),
                    () -> "expected S0020 for " + broken + " but got " + ctx.peek());
            assertEquals(LABEL, ctx.peek().get(0).sourceId());
        }
    }

    @Test
    void unknownSchemaVersionIsRefusedBeforeAnythingElse() {
        LoadContext ctx = ctx(ShapeDoc.MAX_EDGE);
        assertTrue(read(VALID.replace("\"schema_version\": 1", "\"schema_version\": 2"), ctx).isEmpty());
        assertEquals(List.of("S0001"), codes(ctx.peek()));
        assertTrue(ctx.peek().get(0).message().contains("expected schema_version 1"), ctx.peek().toString());
    }

    @Test
    void blankIdIsRefusedAsAnIdProblemNotAFileProblem() {
        LoadContext ctx = ctx(ShapeDoc.MAX_EDGE);
        assertTrue(read(VALID.replace("corpunk:test_arm", ""), ctx).isEmpty());
        assertEquals(List.of("S0017"), codes(ctx.peek()));
    }

    @Test
    void noGeometryAtAllIsTheOneEmptyFileThatExplainsItself() {
        LoadContext ctx = ctx(ShapeDoc.MAX_EDGE);
        assertTrue(read("{\"schema_version\": 1, \"id\": \"corpunk:test_arm\"}", ctx).isEmpty());
        assertEquals(List.of("S0002"), codes(ctx.peek()));
    }

    @Test
    void maxEdgeIsHonouredAndADatapackCanRaiseIt() {
        StringBuilder cells = new StringBuilder();
        for (int x = 0; x <= 20; x++) {
            cells.append(x == 0 ? "" : ",").append('[').append(x).append(",0,0]");
        }
        String file = "{\"schema_version\":1,\"id\":\"corpunk:test_arm\",\"voxels_per_block\":8,"
                + "\"anchor\":[0,0,0],\"cells\":[" + cells + "]}";

        LoadContext tight = ctx(ShapeDoc.MAX_EDGE);
        assertTrue(read(file, tight).isEmpty(), "21 cells is over the default limit of 16");
        assertEquals(List.of("S0006"), codes(tight.peek()));
        assertEquals("corpunk:test_arm", tight.peek().get(0).sourceId(),
                "past the file level the issue is about the limb, and says so with the limb id");

        LoadContext raised = ctx(24);
        assertTrue(read(file, raised).isPresent(), () -> "issues: " + codes(raised.peek()));
        assertEquals(List.of(), codes(raised.peek()));
    }

    @Test
    void anAnchorOutsideTheMeatWarnsAndStillLoadsBecauseClampingIsLegal() {
        LoadContext ctx = ctx(ShapeDoc.MAX_EDGE);
        Optional<LimbShape> shape = read(VALID.replace("\"anchor\": [1, 2, 3]", "\"anchor\": [7, 7, 7]"), ctx);
        assertTrue(shape.isPresent(), () -> "issues: " + ctx.peek());
        assertEquals(List.of("S0007"), codes(ctx.peek()));
        assertFalse(shape.get().cells().contains(new Voxel(7, 7, 7)));
        assertTrue(shape.get().cells().contains(shape.get().anchor()),
                "the stored anchor must be a real cell, or the placement origin points at air");
    }

    @Test
    void disconnectedCellsAreRefusedRatherThanSilentlyShipped() {
        LoadContext ctx = ctx(ShapeDoc.MAX_EDGE);
        assertTrue(read("""
                {"schema_version":1,"id":"corpunk:test_arm","voxels_per_block":8,
                 "anchor":[0,0,0],"cells":[[0,0,0],[4,0,0]]}""", ctx).isEmpty());
        assertEquals(List.of("S0014"), codes(ctx.peek()));
    }

    @Test
    void connectorsAreReadFromTheSameTreeTheKernelExpects() {
        // bus and pin are enum names as written, not resource locations: a file that invents a bus
        // must be refused (S0011), never quietly mapped onto ENERGY.
        LoadContext ctx = ctx(ShapeDoc.MAX_EDGE);
        Optional<LimbShape> shape = read("""
                {"schema_version":1,"id":"corpunk:test_arm","voxels_per_block":8,"anchor":[0,0,0],
                 "cells":[[0,0,0],[0,1,0],[0,2,0]],
                 "connectors":[{"id":"shoulder","cell":[0,2,0],"normal":[0,1,0],
                               "bus":"energy","pin":"MALE","gauge":"corpunk:standard-8",
                               "channels":2,"tags":["proximal"]}]}""", ctx);
        assertTrue(shape.isPresent(), () -> "issues: " + ctx.peek());
        assertEquals(List.of(), codes(ctx.peek()));
        assertEquals(1, shape.get().connectors().size());
        var shoulder = shape.get().connectors().get(0);
        assertEquals("shoulder", shoulder.id());
        assertEquals(BusKind.ENERGY, shoulder.bus());
        assertEquals(PinKind.MALE, shoulder.pin());
        assertEquals(2, shoulder.channels());
        assertEquals(List.of("proximal"), List.copyOf(shoulder.tags()));
        assertEquals(new Voxel(0, 3, 0), shoulder.mouth(), "the mating part sits one cell along the normal");
    }

    @Test
    void aConnectorWithoutAGaugeGetsTheDefaultRatherThanAnEmptyString() {
        LoadContext ctx = ctx(ShapeDoc.MAX_EDGE);
        LimbShape shape = read("""
                {"schema_version":1,"id":"corpunk:test_arm","voxels_per_block":8,"anchor":[0,0,0],
                 "cells":[[0,0,0]],
                 "connectors":[{"id":"wrist","cell":[0,0,0],"normal":[0,-1,0],"bus":"STRUCTURE","pin":"female"}]}""",
                ctx).orElseThrow();
        assertEquals(ShapeDoc.DEFAULT_GAUGE, shape.connectors().get(0).gauge());
        assertEquals(1, shape.connectors().get(0).channels(), "absent channels means one line");
    }

    @Test
    void badConnectorFieldsAreRefusedWithTheirOwnCodes() {
        for (String[] pair : List.of(
                new String[]{"\"id\":\"\",\"cell\":[0,0,0],\"normal\":[0,1,0],\"bus\":\"STRUCTURE\",\"pin\":\"male\"", "S0008"},
                new String[]{"\"id\":\"a\",\"cell\":[9,9,9],\"normal\":[0,1,0],\"bus\":\"STRUCTURE\",\"pin\":\"male\"", "S0009"},
                new String[]{"\"id\":\"a\",\"cell\":[0,0,0],\"normal\":[1,1,0],\"bus\":\"STRUCTURE\",\"pin\":\"male\"", "S0010"},
                new String[]{"\"id\":\"a\",\"cell\":[0,0,0],\"normal\":[0,1,0],\"bus\":\"corpunk:power\",\"pin\":\"male\"", "S0011"},
                new String[]{"\"id\":\"a\",\"cell\":[0,0,0],\"normal\":[0,1,0],\"bus\":\"STRUCTURE\",\"pin\":\"male\",\"channels\":-1", "S0012"})) {
            LoadContext ctx = ctx(ShapeDoc.MAX_EDGE);
            assertTrue(read("""
                    {"schema_version":1,"id":"corpunk:test_arm","voxels_per_block":8,"anchor":[0,0,0],
                     "cells":[[0,0,0]],"connectors":[{%s}]}""".formatted(pair[0]), ctx).isEmpty());
            assertTrue(codes(ctx.peek()).contains(pair[1]),
                    () -> pair[1] + " expected, got " + ctx.peek());
        }
    }

    @Test
    void duplicateConnectorIdsAreRefusedBecauseTheyRewriteTheDigest() {
        LoadContext ctx = ctx(ShapeDoc.MAX_EDGE);
        assertTrue(read("""
                {"schema_version":1,"id":"corpunk:test_arm","voxels_per_block":8,"anchor":[0,0,0],
                 "cells":[[0,0,0],[0,1,0]],
                 "connectors":[{"id":"a","cell":[0,0,0],"normal":[0,-1,0],"bus":"STRUCTURE","pin":"male"},
                               {"id":"a","cell":[0,1,0],"normal":[0,1,0],"bus":"NERVE","pin":"female"}]}""", ctx).isEmpty());
        assertTrue(codes(ctx.peek()).contains("S0008"), ctx.peek().toString());
    }

    @Test
    void forbiddenOrientationsAreValidatedNotGuessed() {
        LoadContext ok = ctx(ShapeDoc.MAX_EDGE);
        assertTrue(read(VALID.replace("\"cells\"", "\"forbidden_orientations\": [0, 7], \"cells\""), ok).isPresent(),
                () -> "issues: " + ok.peek());
        assertEquals(List.of(), codes(ok.peek()));

        LoadContext bad = ctx(ShapeDoc.MAX_EDGE);
        assertTrue(read(VALID.replace("\"cells\"", "\"forbidden_orientations\": [99], \"cells\""), bad).isEmpty());
        assertEquals(List.of("S0013"), codes(bad.peek()));
    }

    @Test
    void theTextEntryAndTheTreeEntryAgree() {
        LoadContext byText = ctx(ShapeDoc.MAX_EDGE);
        LoadContext byTree = ctx(ShapeDoc.MAX_EDGE);
        LimbShape fromText = read(VALID, byText).orElseThrow();
        LimbShape fromTree = ShapeFileReader.fromJson(LABEL,
                com.google.gson.JsonParser.parseString(VALID), byTree.maxEdge(), byTree).orElseThrow();
        assertEquals(fromText.digest(), fromTree.digest());
    }
}

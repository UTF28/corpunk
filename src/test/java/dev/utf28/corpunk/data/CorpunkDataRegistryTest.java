package dev.utf28.corpunk.data;

import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.shape.ShapeIndex;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The registry is the only place where two independently loaded families meet, so these tests are about
 * the join: dangling references, cycles, duplicates, and whether the order the two loaders publish in
 * can be seen from the outside. It should not be able to.
 */
class CorpunkDataRegistryTest {

    private static final List<ValidationIssue> NONE = List.of();

    @BeforeEach
    void startFromEmptyTables() {
        CorpunkDataRegistry.publishAnatomies(List.of(), NONE);
        CorpunkDataRegistry.publishShapes(List.of(), NONE);
    }

    private static LimbShape shape(String id) {
        return ShapeJson.parse(json("""
                { "id": "%s", "voxels_per_block": 8,
                  "cells": [[0,0,0],[1,0,0],[0,1,0]] }
                """.formatted(id)), 16, new ArrayList<>(), id);
    }

    private static AnatomySpec anatomy(String id, String shapeRef, String fallback) {
        return AnatomyJson.parse(json("""
                { "id": "%s", "priority": 10,
                  "target": { "entity_types": ["minecraft:zombie"] },
                  "fallback": "%s",
                  "cavity": { "dims": [3,4,3] },
                  "parts": [ { "limb": "corpunk:left_arm", "socket": "arm_l",
                               "shape": { "ref": "%s" } } ] }
                """.formatted(id, fallback, shapeRef)), 16, new ArrayList<>(), id);
    }

    private static com.google.gson.JsonObject json(String raw) {
        return com.google.gson.JsonParser.parseString(raw).getAsJsonObject();
    }

    private static List<ValidationIssue> issuesWith(String code) {
        return CorpunkDataRegistry.issues().stream().filter(i -> i.code().equals(code)).toList();
    }

    @Test
    void aDanglingShapeRefWarnsAndKeepsTheSpec() {
        CorpunkDataRegistry.publishAnatomies(
                List.of(anatomy("corpunk:zombie", "corpunk:arm_missing", "")), NONE);

        assertNotNull(CorpunkDataRegistry.anatomy("corpunk:zombie"));
        List<ValidationIssue> found = issuesWith("A" + JsonCodes.UNKNOWN_REFERENCE);
        assertEquals(1, found.size(), String.valueOf(CorpunkDataRegistry.issues()));
        assertFalse(found.get(0).blocks(), "derived geometry still works, so this is not fatal");
        assertEquals("corpunk:zombie", found.get(0).sourceId());
        assertEquals("/parts/0/shape/ref", found.get(0).pointer());
    }

    @Test
    void aDanglingFallbackWarnsToo() {
        CorpunkDataRegistry.publishAnatomies(List.of(anatomy("corpunk:zombie", "", "corpunk:nobody")), NONE);

        List<ValidationIssue> found = issuesWith("A" + JsonCodes.UNKNOWN_REFERENCE);
        assertEquals(1, found.size(), String.valueOf(CorpunkDataRegistry.issues()));
        assertEquals("/fallback", found.get(0).pointer());
    }

    @Test
    void resolvingTheShapeRemovesTheComplaint() {
        CorpunkDataRegistry.publishAnatomies(List.of(anatomy("corpunk:zombie", "corpunk:arm_left", "")), NONE);
        assertEquals(1, issuesWith("A" + JsonCodes.UNKNOWN_REFERENCE).size());

        CorpunkDataRegistry.publishShapes(List.of(shape("corpunk:arm_left")), NONE);

        assertTrue(issuesWith("A" + JsonCodes.UNKNOWN_REFERENCE).isEmpty(),
                "recheck() must run when either family arrives, not only when anatomy does");
    }

    @Test
    void theTwoLoadersMayPublishInEitherOrder() {
        List<LimbShape> shapes = List.of(shape("corpunk:arm_left"));
        List<AnatomySpec> anatomies = List.of(anatomy("corpunk:zombie", "corpunk:arm_left", ""));

        CorpunkDataRegistry.publishShapes(shapes, NONE);
        CorpunkDataRegistry.publishAnatomies(anatomies, NONE);
        String shapesFirst = CorpunkDataRegistry.digest();
        List<String> shapesFirstCodes = codes();

        startFromEmptyTables();
        CorpunkDataRegistry.publishAnatomies(anatomies, NONE);
        CorpunkDataRegistry.publishShapes(shapes, NONE);

        assertEquals(shapesFirst, CorpunkDataRegistry.digest(),
                "a digest that depends on load order would make two servers disagree about one pack");
        assertEquals(shapesFirstCodes, codes());
        assertEquals(0, CorpunkDataRegistry.errors().size());
    }

    @Test
    void aFallbackCycleIsAnErrorAndStillLoads() {
        CorpunkDataRegistry.publishAnatomies(List.of(
                anatomy("corpunk:a", "", "corpunk:b"), anatomy("corpunk:b", "", "corpunk:a")), NONE);

        List<ValidationIssue> cycles = issuesWith("A" + JsonCodes.CYCLE);
        assertEquals(2, cycles.size(), "both members of the cycle are useless, so both are named");
        assertTrue(cycles.get(0).blocks());
        assertTrue(CorpunkDataRegistry.hasIssues());
        assertEquals(2, CorpunkDataRegistry.anatomyCount());
    }

    @Test
    void aSelfFallbackIsCaughtAsACycle() {
        CorpunkDataRegistry.publishAnatomies(List.of(anatomy("corpunk:a", "", "corpunk:a")), NONE);

        assertEquals(1, issuesWith("A" + JsonCodes.CYCLE).size());
    }

    @Test
    void theLastFileWinsAndSaysSo() {
        CorpunkDataRegistry.publishAnatomies(List.of(
                anatomy("corpunk:zombie", "", ""),
                AnatomyJson.parse(json("""
                        { "id":"corpunk:zombie", "priority":7,
                          "target":{"entity_types":["minecraft:drowned"]} }
                        """), 16, new ArrayList<>(), "corpunk:zombie_pack_b")), NONE);

        List<ValidationIssue> overridden = issuesWith("A" + JsonCodes.OVERRIDDEN);
        assertEquals(1, overridden.size());
        assertFalse(overridden.get(0).blocks());
        assertEquals(7, CorpunkDataRegistry.anatomy("corpunk:zombie").priority(),
                "sorted iteration makes the winner the later file, so the rule must be reported not guessed");
    }

    @Test
    void aShapeIdDeclaredTwiceIsReportedInTheShapeFamily() {
        CorpunkDataRegistry.publishShapes(List.of(shape("corpunk:arm_left"), shape("corpunk:arm_left")), NONE);

        List<ValidationIssue> overridden = issuesWith("S" + JsonCodes.OVERRIDDEN);
        assertEquals(1, overridden.size());
        assertEquals("corpunk:arm_left", overridden.get(0).sourceId());
        assertEquals(1, CorpunkDataRegistry.shapeCount());
    }

    @Test
    void publishingShapesRepublishesTheLookupIndex() {
        CorpunkDataRegistry.publishShapes(List.of(shape("corpunk:arm_left")), NONE);

        assertNotNull(ShapeIndex.get("corpunk:arm_left"), "VolumeGrid.check reads ShapeIndex, so it must agree");
        assertEquals(CorpunkDataRegistry.shapeCount(), ShapeIndex.size());
        assertTrue(ShapeIndex.contains("corpunk:arm_left"));
    }

    @Test
    void anEmptyReloadEmptiesBothViewsInsteadOfKeepingStaleShapes() {
        CorpunkDataRegistry.publishShapes(List.of(shape("corpunk:arm_left")), NONE);
        CorpunkDataRegistry.publishAnatomies(List.of(anatomy("corpunk:zombie", "corpunk:arm_left", "")), NONE);

        CorpunkDataRegistry.publishShapes(List.of(), NONE);
        CorpunkDataRegistry.publishAnatomies(List.of(), NONE);

        assertEquals(0, CorpunkDataRegistry.shapeCount());
        assertEquals(0, CorpunkDataRegistry.anatomyCount());
        assertNull(ShapeIndex.get("corpunk:arm_left"));
        assertEquals(0, CorpunkDataRegistry.issues().size(),
                "a reloaded pack with no files has no complaints either");
    }

    @Test
    void digestTracksContentNotJustCounts() {
        CorpunkDataRegistry.publishShapes(List.of(shape("corpunk:arm_left")), NONE);
        String before = CorpunkDataRegistry.digest();

        CorpunkDataRegistry.publishShapes(List.of(shape("corpunk:arm_left")), NONE);
        assertEquals(before, CorpunkDataRegistry.digest(), "re-publishing identical data must not churn");

        CorpunkDataRegistry.publishShapes(List.of(shape("corpunk:arm_right")), NONE);
        assertFalse(before.equals(CorpunkDataRegistry.digest()));
    }

    @Test
    void describeExplainsASpecTheWayTheDumpCommandShould() {
        LimbShape arm = shape("corpunk:arm_left");
        CorpunkDataRegistry.publishShapes(List.of(arm), NONE);
        CorpunkDataRegistry.publishAnatomies(List.of(anatomy("corpunk:zombie", "corpunk:arm_left", "")), NONE);

        String text = CorpunkDataRegistry.describe("corpunk:zombie");

        assertTrue(text.contains("corpunk:zombie"), text);
        assertTrue(text.contains("arm_l"), text);
        assertTrue(text.contains("corpunk:arm_left"), text);
        assertTrue(text.contains(arm.digest()), "the digest is what proves a bake is reproducible");
        assertEquals("no corpunk anatomy for corpunk:nope", CorpunkDataRegistry.describe("corpunk:nope"));
    }

    @Test
    void loaderCodesCarryTheirFamilyLetter() {
        assertEquals("S" + JsonCodes.MISSING, new ShapeLoader().code(JsonCodes.MISSING));
        assertEquals("A" + JsonCodes.MISSING, new AnatomyLoader().code(JsonCodes.MISSING));
        assertEquals("corpunk/limb_shape", new ShapeLoader().getName());
        assertEquals("corpunk/anatomy", new AnatomyLoader().getName());
        assertEquals(16, new ShapeLoader().maxEdge());
    }

    private static List<String> codes() {
        return CorpunkDataRegistry.issues().stream().map(ValidationIssue::code).toList();
    }
}

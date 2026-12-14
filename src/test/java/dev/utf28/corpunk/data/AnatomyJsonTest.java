package dev.utf28.corpunk.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.limb.BodySocket;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Anatomy documents are the ones a resource-pack author writes by hand, so the interesting cases are all
 * rejections: each must name a pointer, and none may take a valid file down with it.
 */
class AnatomyJsonTest {

    private static final int MAX_EDGE = 16;

    private static final String HEAD = """
            { "id": "corpunk:test",
              "target": { "entity_types": ["minecraft:zombie"] },
              "parts": [ { "limb": "corpunk:left_arm", "socket": "arm_l" } ] }
            """;

    private static List<ValidationIssue> parseWarns(String raw) {
        List<ValidationIssue> warnings = new ArrayList<>();
        AnatomyJson.parse(json(raw), MAX_EDGE, warnings, "corpunk:test");
        return warnings;
    }

    private static AnatomySpec parse(String raw) {
        return AnatomyJson.parse(json(raw), MAX_EDGE, new ArrayList<>(), "corpunk:test");
    }

    private static JsonObject json(String raw) {
        return JsonParser.parseString(raw).getAsJsonObject();
    }

    /** Substring surgery keeps each case about the one field it is testing. */
    private static String withParts(String partsJson) {
        return """
                { "id": "corpunk:test", "target": { "entity_types": ["minecraft:zombie"] },
                  "parts": %s }
                """.formatted(partsJson);
    }

    @Test
    void readsTheShippedZombieSpec() throws IOException {
        List<ValidationIssue> warnings = new ArrayList<>();
        AnatomySpec spec = AnatomyJson.parse(
                readResource("data/corpunk/anatomy/corpunk/zombie.json"), MAX_EDGE, warnings, "corpunk:zombie");

        assertEquals("corpunk:zombie", spec.id());
        assertEquals(10, spec.priority());
        assertEquals(3, spec.entityTypes().size());
        assertTrue(spec.entityTypes().contains("minecraft:husk"));
        assertEquals("#corpunk:undead_humanoid", spec.tag());
        assertEquals("corpunk:generic_humanoid", spec.fallback());
        assertEquals(5, spec.cavityWidth());
        assertEquals(8, spec.cavityHeight());
        assertEquals(4, spec.cavityDepth());
        assertEquals(4, spec.parts().size());

        AnatomySpec.LimbSpec arm = spec.bySocket(BodySocket.ARM_L);
        assertNotNull(arm);
        assertEquals("corpunk:left_arm", arm.limb().asString());
        assertEquals("corpunk:arm_left", arm.effectiveShapeId());
        assertEquals(List.of("collision", "render_model"), arm.derive());
        assertEquals(List.of("root.left_arm"), arm.modelVanilla());
        assertEquals("left_arm", arm.modelGeckolib());
        assertEquals(4, arm.baseAttributes().size());
        assertEquals(3.4, arm.baseAttributes().get("corpunk:mass"));
        assertTrue(arm.tags().contains("corpunk:undead"));

        AnatomySpec.LimbSpec torso = spec.bySocket(BodySocket.TORSO);
        assertNotNull(torso);
        assertEquals("corpunk:torso", torso.limb().asString());
        assertEquals("corpunk:torso", torso.effectiveShapeId());
        assertEquals(12.8, torso.baseAttributes().get("corpunk:mass"));

        assertTrue(warnings.isEmpty(), "shipped data must load silently: " + warnings);
    }

    @Test
    void readsTheShippedHuskAsAnOverrideOfOnePart() throws IOException {
        List<ValidationIssue> warnings = new ArrayList<>();
        AnatomySpec spec = AnatomyJson.parse(
                readResource("data/corpunk/anatomy/corpunk/husk.json"), MAX_EDGE, warnings, "corpunk:husk");

        assertEquals(5, spec.priority(), "a husk has to win over the zombie spec that also names it");
        assertEquals(List.of("minecraft:husk"), List.copyOf(spec.entityTypes()));
        assertNull(spec.tag(), "naming the entity is enough; a tag here would widen it to every undead");
        assertEquals("corpunk:zombie", spec.fallback());
        assertEquals(0, spec.cavityWidth(), "it stores nothing itself and inherits the zombie's cavity");
        assertEquals(1, spec.parts().size());
        assertEquals("corpunk:torso_gaunt", spec.parts().get(0).limb().asString());
        assertTrue(warnings.isEmpty(), "shipped data must load silently: " + warnings);
    }

    @Test
    void shippedBaselineReferencesOnlyShippedShapes() throws IOException {
        List<ValidationIssue> warnings = new ArrayList<>();
        for (String path : List.of("data/corpunk/limb_shape/corpunk/arm_left.json",
                "data/corpunk/limb_shape/corpunk/arm_right.json",
                "data/corpunk/limb_shape/corpunk/hand_left.json",
                "data/corpunk/limb_shape/corpunk/hand_right.json",
                "data/corpunk/limb_shape/corpunk/torso.json",
                "data/corpunk/limb_shape/corpunk/torso_gaunt.json")) {
            CorpunkDataRegistry.publishShapes(List.of(ShapeJson.parse(readResource(path), MAX_EDGE,
                    warnings, path)), List.of());
        }
        AnatomySpec spec = AnatomyJson.parse(readResource("data/corpunk/anatomy/corpunk/zombie.json"),
                MAX_EDGE, new ArrayList<>(), "corpunk:zombie");
        CorpunkDataRegistry.publishAnatomies(List.of(spec, parse(HEAD)), warnings);

        assertTrue(warnings.isEmpty(), "a repo that warns on every boot trains everyone to ignore warnings: "
                + warnings);
        assertEquals(0, CorpunkDataRegistry.errors().size());
    }

    @Test
    void readsTheShippedGenericHumanoidAsTheInheritanceRoot() throws IOException {
        List<ValidationIssue> warnings = new ArrayList<>();
        AnatomySpec spec = AnatomyJson.parse(
                readResource("data/corpunk/anatomy/corpunk/generic_humanoid.json"), MAX_EDGE, warnings,
                "corpunk:generic_humanoid");

        assertEquals(100, spec.priority(), "the generic spec must lose to every specific one");
        assertTrue(spec.fallback() == null || spec.fallback().isBlank(),
                "the root of the ladder must not point at anything");
        assertEquals(6, spec.parts().size());
        assertNull(spec.bySocket(BodySocket.CORE), "only sockets the model can address are declared");
        assertTrue(warnings.isEmpty(), "shipped data must load silently: " + warnings);
    }

    @Test
    void nothingTargetableIsAnError() {
        JsonDataException e = assertThrows(JsonDataException.class,
                () -> parse("{ \"id\":\"corpunk:x\", \"target\":{} }"));

        assertEquals("A" + JsonCodes.MISSING, e.code());
        assertEquals("/target", e.pointer());
    }

    @Test
    void aTagWithoutItsHashIsRefused() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse("""
                { "id":"corpunk:x", "target":{"tag":"corpunk:humanoid"} }
                """));

        assertEquals("A" + JsonCodes.OUT_OF_RANGE, e.code());
        assertEquals("/target/tag", e.pointer());
    }

    @Test
    void oneSocketTwiceIsRefused() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse(withParts("""
                [ { "limb":"corpunk:left_arm", "socket":"arm_l" },
                  { "limb":"corpunk:right_arm", "socket":"arm_l" } ]
                """)));

        assertEquals("A" + JsonCodes.DUPLICATE, e.code());
        assertEquals("/parts/1/socket", e.pointer());
    }

    @Test
    void oneLimbOnTwoSocketsIsRefused() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse(withParts("""
                [ { "limb":"corpunk:left_arm", "socket":"arm_l" },
                  { "limb":"corpunk:left_arm", "socket":"arm_r" } ]
                """)));

        assertEquals("A" + JsonCodes.DUPLICATE, e.code());
        assertEquals("/parts/1/limb", e.pointer());
    }

    @Test
    void aZeroRadiusWouldMakeTheLimbUntouchable() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse(withParts("""
                [ { "limb":"corpunk:left_arm", "socket":"arm_l",
                    "hit_box":{ "center":[0,1,0], "radius":[0.16,0,0.16] } } ]
                """)));

        assertEquals("A" + JsonCodes.OUT_OF_RANGE, e.code());
        assertEquals("/parts/0/hit_box/radius/1", e.pointer());
    }

    @Test
    void fractionalPriorityIsATypeErrorNotATruncation() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse("""
                { "id":"corpunk:x", "priority":1.5, "target":{"entity_types":["minecraft:zombie"]} }
                """));

        assertEquals("A" + JsonCodes.WRONG_TYPE, e.code());
        assertEquals("/priority", e.pointer());
    }

    @Test
    void randomRollingWarnsButSurvivesIntoTheSpec() {
        List<ValidationIssue> warnings = new ArrayList<>();
        AnatomySpec spec = AnatomyJson.parse(json(withParts("""
                [ { "limb":"corpunk:head", "socket":"head",
                    "roll":{ "mode":"random", "bounds":{"corpunk:mana_conduit":[0.4,0.9]} } } ]
                """)), MAX_EDGE, warnings, "corpunk:test");

        assertEquals(1, warnings.size());
        assertEquals("A" + JsonCodes.CLAMPED, warnings.get(0).code());
        assertEquals("/parts/0/roll/mode", warnings.get(0).pointer());
        assertTrue(spec.parts().get(0).roll().isRandom(),
                "M1 must still parse what M2 rolls, or packs cannot be written ahead of time");
        assertEquals(List.of(0.4, 0.9), spec.parts().get(0).roll().bounds().get("corpunk:mana_conduit"));
    }

    @Test
    void anEmptyRollRangeIsRefused() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse(withParts("""
                [ { "limb":"corpunk:head", "socket":"head",
                    "roll":{ "mode":"random", "bounds":{"corpunk:mass":[3.0,1.0]} } } ]
                """)));

        assertEquals("A" + JsonCodes.OUT_OF_RANGE, e.code());
        assertEquals("/parts/0/roll/bounds/corpunk:mass", e.pointer());
    }

    @Test
    void anUnknownBakeSourceWarnsAndLeavesTheDefault() {
        List<ValidationIssue> warnings = new ArrayList<>();
        AnatomySpec spec = AnatomyJson.parse(json(withParts("""
                [ { "limb":"corpunk:left_arm", "socket":"arm_l",
                    "shape":{ "derive":["gecko_bones"] } } ]
                """)), MAX_EDGE, warnings, "corpunk:test");

        assertEquals(1, warnings.size());
        assertEquals("A" + JsonCodes.UNKNOWN_TOKEN, warnings.get(0).code());
        assertEquals(List.of("collision"), spec.parts().get(0).derive(),
                "a list of nothing usable would leave the limb with no geometry source");
    }

    @Test
    void deriveSourcesAreDeduplicatedAndSorted() {
        AnatomySpec spec = parse(withParts("""
                [ { "limb":"corpunk:left_arm", "socket":"arm_l",
                    "shape":{ "derive":["Render_Model","collision","render_model"] } } ]
                """));

        assertEquals(List.of("collision", "render_model"), spec.parts().get(0).derive());
    }

    @Test
    void aMisspeltPartFieldWarnsAtItsOwnPointer() {
        List<ValidationIssue> warnings = parseWarns(withParts("""
                [ { "limb":"corpunk:left_arm", "socket":"arm_l", "shapee":{"ref":"corpunk:arm_left"} } ]
                """));

        assertEquals(1, warnings.size(), String.valueOf(warnings));
        assertEquals("A" + JsonCodes.UNKNOWN_TOKEN, warnings.get(0).code());
        assertEquals("/parts/0/shapee", warnings.get(0).pointer());
    }

    @Test
    void cavityEdgeBeyondTheGridIsRefusedRatherThanClamped() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse("""
                { "id":"corpunk:x", "target":{"entity_types":["minecraft:zombie"]},
                  "cavity":{"dims":[5,20,4]} }
                """));

        assertEquals("A" + JsonCodes.OUT_OF_RANGE, e.code());
        assertEquals("/cavity/dims/1", e.pointer());
    }

    @Test
    void offPitchShapeVoxelsAreRefused() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse(withParts("""
                [ { "limb":"corpunk:left_arm", "socket":"arm_l",
                    "shape":{ "ref":"corpunk:arm_left", "voxels_per_block":4 } } ]
                """)));

        assertEquals("A" + JsonCodes.OUT_OF_RANGE, e.code());
        assertEquals("/parts/0/shape/voxels_per_block", e.pointer());
    }

    @Test
    void socketsAreNormalisedButLimbsKeepTheirCase() {
        AnatomySpec spec = parse(withParts("""
                [ { "limb":"corpunk:Left_Arm", "socket":"ARM_L" } ]
                """));

        assertEquals("arm_l", spec.parts().get(0).socket().id(),
                "socket ids are compared in code, so they have to be canonical");
        assertEquals("corpunk:Left_Arm", spec.parts().get(0).limb().asString());
    }

    @Test
    void aSpecWithNeitherPartsNorFallbackWarnsAndLoads() {
        List<ValidationIssue> warnings = parseWarns("""
                { "id":"corpunk:x", "target":{"tag":"#corpunk:humanoid"} }
                """);

        assertEquals(1, warnings.size());
        assertEquals("A" + JsonCodes.CLAMPED, warnings.get(0).code());
        assertFalse(warnings.get(0).blocks(), "an empty spec is legal, it just identifies nothing");
    }

    @Test
    void newerSchemaRefusesTheFile() {
        JsonDataException e = assertThrows(JsonDataException.class, () -> parse("""
                { "schema_version":2, "id":"corpunk:x", "target":{"entity_types":["minecraft:zombie"]} }
                """));

        assertEquals("A" + JsonCodes.NEWER_SCHEMA, e.code());
        assertEquals("/schema_version", e.pointer());
    }

    @Test
    void missingIdIsReportedAgainstTheRoot() {
        JsonDataException e = assertThrows(JsonDataException.class,
                () -> parse("{ \"target\":{\"entity_types\":[\"minecraft:zombie\"]} }"));

        assertEquals("A" + JsonCodes.MISSING, e.code());
        assertEquals("/id", e.pointer());
    }

    @Test
    void defaultsFillAnUnwrittenRollAndTag() {
        AnatomySpec spec = parse(HEAD);

        assertNull(spec.tag());
        assertEquals(List.of(0, 0, 0), spec.cavity(), "no cavity means this creature stores nothing");
        assertEquals("fixed", spec.parts().get(0).roll().mode());
        assertEquals(List.of("collision"), spec.parts().get(0).derive());
        assertEquals(8, spec.parts().get(0).voxelsPerBlock());
    }

    @Test
    void anEmptyFallbackMeansRootOfTheLadder() {
        AnatomySpec spec = parse("""
                { "id":"corpunk:x", "fallback":"", "target":{"tag":"#corpunk:humanoid"},
                  "parts":[ { "limb":"corpunk:left_arm", "socket":"arm_l", "shape":{"ref":""} } ] }
                """);

        assertEquals("", spec.fallback(), "writing the absence of a parent is a legal thing to say");
        assertEquals("", spec.parts().get(0).shapeRef());
        assertTrue(spec.parts().get(0).derive().contains("collision"));
    }

    private static JsonObject readResource(String path) throws IOException {
        try (InputStream in = AnatomyJsonTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, path + " must be on the test classpath, otherwise the shipped data is untested");
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}

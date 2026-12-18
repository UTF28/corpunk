package dev.utf28.corpunk.anatomy;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.anatomy.FallbackFactory;
import dev.utf28.corpunk.core.anatomy.ProvenanceKind;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.data.AnatomyJson;
import dev.utf28.corpunk.data.CorpunkDataRegistry;
import dev.utf28.corpunk.data.ShapeJson;
import dev.utf28.corpunk.data.ValidationIssue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * B2's acceptance row, driven from the files that actually ship: a zombie is named, a villager is only
 * tagged, and a mob nobody described still gets a body. Nothing here needs a level, because the ladder is
 * a function of (entity id, tag strings, collision box, table) - {@code EntityAnatomyProbe} is what turns
 * a live entity into those four arguments.
 *
 * <p>The tag strings come from the shipped tag files rather than from the game registry, so these tests
 * also prove the datapack and the specs agree with each other. Which tags a real entity type carries is
 * covered by {@code /corpunk selftest} at L3.
 */
class AnatomyIndexTest {

    /** The player's own AABB, which is what a humanoid-shaped mob reports. */
    private static final FallbackFactory.Box HUMANOID = FallbackFactory.Box.of(0.6, 1.9, 0.6);
    private static final FallbackFactory.Box QUADRUPED = FallbackFactory.Box.of(0.9, 1.4, 0.9);
    private static final int MAX_EDGE = 16;
    /** The shipped data lives in the datagen tree since B5, and this test reads the committed bytes. */
    private static final Path DATA = Path.of("src", "generated", "resources", "data", "corpunk");

    private Map<String, List<String>> tagsByEntity = Map.of();

    @BeforeEach
    void publishTheShippedTables() throws IOException {
        tagsByEntity = readTags();
        List<ValidationIssue> warnings = new ArrayList<>();
        List<LimbShape> shapes = new ArrayList<>();
        for (Path file : jsonIn(DATA.resolve("limb_shape").resolve("corpunk"))) {
            shapes.add(ShapeJson.parse(read(file), MAX_EDGE, warnings, file.toString()));
        }
        List<ValidationIssue> shapeWarnings = List.copyOf(warnings);
        warnings.clear();
        List<AnatomySpec> anatomies = new ArrayList<>();
        for (Path file : jsonIn(DATA.resolve("anatomy").resolve("corpunk"))) {
            anatomies.add(AnatomyJson.parse(read(file), MAX_EDGE, warnings, file.toString()));
        }
        CorpunkDataRegistry.publishShapes(shapes, shapeWarnings);
        CorpunkDataRegistry.publishAnatomies(anatomies, List.copyOf(warnings));
    }

    private static List<Path> jsonIn(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
    }

    private static JsonObject read(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    /** entity type id -> every {@code #corpunk:*} tag the shipped files put it in. */
    private static Map<String, List<String>> readTags() throws IOException {
        Map<String, List<String>> out = new TreeMap<>();
        for (Path file : jsonIn(DATA.resolve("tags").resolve("entity_types"))) {
            String tag = "#corpunk:" + file.getFileName().toString().replace(".json", "");
            JsonElement values = read(file).get("values");
            if (values == null) continue;
            for (JsonElement member : values.getAsJsonArray()) {
                out.computeIfAbsent(member.getAsString(), k -> new ArrayList<>()).add(tag);
            }
        }
        return out;
    }

    private List<String> tagsOf(String entityTypeId) {
        return tagsByEntity.getOrDefault(entityTypeId, List.of());
    }

    private static AnatomySpec.LimbSpec part(AnatomyIndex.Result result, String socket) {
        AnatomySpec.LimbSpec found = result.spec().bySocket(BodySocket.of(socket));
        assertTrue(found != null, "no " + socket + " on " + result.spec().parts());
        return found;
    }

    private static double mass(AnatomyIndex.Result result, String socket) {
        return part(result, socket).baseAttributes().getOrDefault("corpunk:mass", -1.0);
    }

    @Test
    void theShippedDataLoadsCleanly() {
        assertEquals(3, CorpunkDataRegistry.anatomyCount(), String.join(" ", CorpunkDataRegistry.anatomies().keySet()));
        assertEquals(6, CorpunkDataRegistry.shapeCount(),
                () -> "the shipped shapes are two arms, two hands and two torsos: "
                        + String.join(" ", CorpunkDataRegistry.shapes().keySet()));
        assertTrue(CorpunkDataRegistry.issues().isEmpty(),
                "a pack author should not have to guess which warnings are theirs: "
                        + CorpunkDataRegistry.issues());
        assertTrue(tagsOf("minecraft:villager").contains("#corpunk:humanoid"));
    }

    @Test
    void aNamedEntityWinsOverItsTag() {
        AnatomyIndex.Result result = AnatomyIndex.resolve("minecraft:zombie", tagsOf("minecraft:zombie"),
                HUMANOID);

        assertEquals(ProvenanceKind.EXPLICIT, result.provenance().kind(),
                "the zombie is both named and tagged, and naming is the higher rung");
        assertEquals("corpunk:zombie", result.spec().id());
        assertEquals(1, result.provenance().hops(), "its own four parts plus one inherited tier");
        assertEquals(6, result.partCount(), "arms, head and torso from itself, legs from the humanoid");
        assertFalse(result.procedural());
        assertEquals(3.4, mass(result, "arm_l"), 0.001, "the zombie's own rotting arm, not the authored 3.1");
        assertEquals(12.8, mass(result, "torso"), 0.001, "a zombie carries its own torso, not the fallback's");
        assertEquals(List.of(5, 8, 4), result.spec().cavity(),
                "a spec that declares a cavity keeps it instead of inheriting the smaller one");
        assertEquals(ProvenanceKind.EXPLICIT, result.provenance().partOrigin().get(BodySocket.ARM_L));
        assertEquals(ProvenanceKind.EXPLICIT, result.provenance().partOrigin().get(BodySocket.TORSO));
    }

    /**
     * Inheritance is what makes one part overrideable without restating a body. A husk declares a torso and
     * nothing else, and still yields six limbs - the five it never mentioned come from the chain, and the
     * dump says which is which.
     */
    @Test
    void aMoreSpecificSpecOverridesOnePartAndInheritsTheRest() {
        AnatomyIndex.Result result = AnatomyIndex.resolve("minecraft:husk", tagsOf("minecraft:husk"),
                HUMANOID);

        assertEquals("corpunk:husk", result.spec().id(), "priority 5 beats the zombie spec that also names husks");
        assertEquals(2, result.provenance().hops(), "the zombie tier and then the generic humanoid");
        assertEquals(6, result.partCount());
        assertEquals("corpunk:torso_gaunt", part(result, "torso").effectiveShapeId());
        assertEquals(9.6, mass(result, "torso"), 0.001);
        assertEquals(3.4, mass(result, "arm_l"), 0.001, "the arm is the zombie's, not a husk's");
        assertEquals(List.of(5, 8, 4), result.spec().cavity(),
                "a spec that stores nothing inherits the first cavity its chain declares");
        assertEquals(ProvenanceKind.EXPLICIT, result.provenance().partOrigin().get(BodySocket.TORSO));
        assertEquals(ProvenanceKind.INHERITED, result.provenance().partOrigin().get(BodySocket.ARM_L));
    }

    @Test
    void anUntargetedMemberOfATagStillResolves() {
        AnatomyIndex.Result result = AnatomyIndex.resolve("minecraft:villager", tagsOf("minecraft:villager"),
                HUMANOID);

        assertEquals(ProvenanceKind.TAG, result.provenance().kind());
        assertEquals("corpunk:generic_humanoid", result.spec().id());
        assertEquals(0, result.provenance().hops(), "the generic humanoid has no ancestor to walk");
        assertEquals(6, result.partCount());
        assertEquals(3.1, mass(result, "arm_l"), 0.001);
        assertEquals("#corpunk:humanoid", result.provenance().matchedVia());
        assertTrue(result.provenance().partOrigin().values().stream().allMatch(k -> k == ProvenanceKind.TAG),
                "one tier, so nothing was inherited");
    }

    @Test
    void aMobNobodyDescribedIsNotAnEmptyCorpse() {
        AnatomyIndex.Result result = AnatomyIndex.resolve("othermod:cyber_zombie", List.of(), QUADRUPED);

        assertEquals(ProvenanceKind.PROCEDURAL, result.provenance().kind());
        assertTrue(result.procedural());
        assertEquals("corpunk:procedural/othermod/cyber_zombie", result.spec().id());
        assertEquals(6, result.partCount(), "four legs, a torso and a head, guessed from 0.9x1.4x0.9");
        assertEquals("no anatomy spec covers othermod:cyber_zombie", result.provenance().matchedVia());
        assertTrue(result.provenance().notes().contains("body plan quadruped from the collision box"),
                String.valueOf(result.provenance().notes()));
        assertEquals(0, result.provenance().partOrigin().size(), "nothing was inherited from a file");
    }

    /** The ladder must not depend on a reload having happened. */
    @Test
    void anUnloadedTableMakesEveryMobProcedural() {
        CorpunkDataRegistry.publishAnatomies(List.of(), List.of());

        AnatomyIndex.Result result = AnatomyIndex.resolve("minecraft:zombie", tagsOf("minecraft:zombie"),
                HUMANOID);

        assertEquals(ProvenanceKind.PROCEDURAL, result.provenance().kind());
        assertEquals(List.of(5, 6, 3), result.spec().cavity());
    }

    @Test
    void aSpecThatDeclaresNothingSaysSoInsteadOfLookingBroken() throws IOException {
        CorpunkDataRegistry.publishAnatomies(List.of(AnatomyJson.parse(JsonParser.parseString("""
                { "id": "corpunk:hollow", "priority": 5,
                  "target": { "entity_types": ["minecraft:armor_stand"] } }
                """).getAsJsonObject(), MAX_EDGE, new ArrayList<>(), "corpunk:hollow")), List.of());

        AnatomyIndex.Result result = AnatomyIndex.resolve("minecraft:armor_stand", List.of(), HUMANOID);

        assertEquals(ProvenanceKind.EXPLICIT, result.provenance().kind());
        assertEquals(0, result.partCount());
        assertTrue(result.provenance().notes().stream().anyMatch(n -> n.contains("nothing on this body")),
                String.valueOf(result.provenance().notes()));
        assertTrue(AnatomyDump.text(result).contains("the winning spec declares no parts"),
                "a harvest of zero limbs must read as a missing file, not as a bug in the mod");
    }

    @Test
    void theDumpPrintsWhichRungFiredAndWhereEachLimbCameFrom() {
        String dump = AnatomyDump.text(AnatomyIndex.resolve("minecraft:zombie", tagsOf("minecraft:zombie"),
                HUMANOID));

        assertTrue(dump.startsWith("anatomy for minecraft:zombie  (table digest "), dump);
        assertTrue(dump.contains("source     = EXPLICIT via minecraft:zombie"), dump);
        assertTrue(dump.contains("spec       = corpunk:zombie  (inherits 1 fallback tier(s))"), dump);
        assertTrue(dump.contains("parts from = leg_l=INHERITED, leg_r=INHERITED"), dump);
        assertTrue(dump.contains("  anatomy corpunk:zombie"), "the merged spec is indented under the header");
        assertTrue(dump.contains("corpunk:arm_left"), dump);
        assertTrue(dump.contains("digest=" + CorpunkDataRegistry.shape("corpunk:arm_left").digest()),
                "the shape digest is the only number proving a bake and this file agree");
        assertTrue(dump.contains("torso <- corpunk:torso  shape=corpunk:torso 4x6x2 n=48 pins=5"), dump);
        assertTrue(dump.contains("mass=12.8"), dump);
    }

    @Test
    void theDumpOrderIsStableEnoughToDiff() {
        String first = AnatomyDump.text(AnatomyIndex.resolve("minecraft:zombie", tagsOf("minecraft:zombie"),
                HUMANOID));
        String second = AnatomyDump.text(AnatomyIndex.resolve("minecraft:zombie", tagsOf("minecraft:zombie"),
                HUMANOID));

        assertEquals(first, second, "two players pasting the same dump must get the same text");
    }

    /**
     * Calibration, not coincidence: a zombie's arms come from a file, but an unknown humanoid's come from
     * its AABB, and a player should not be able to tell which by where the hit landed.
     */
    @Test
    void theProceduralHumanoidSitsWhereTheAuthoredOneDoes() {
        AnatomySpec authored = CorpunkDataRegistry.anatomy("corpunk:generic_humanoid");
        AnatomySpec derived = FallbackFactory.procedural("minecraft:fake", HUMANOID, MAX_EDGE);

        for (AnatomySpec.LimbSpec reference : authored.parts()) {
            AnatomySpec.LimbSpec guess = derived.bySocket(reference.socket());
            assertTrue(guess != null, "the fallback dropped " + reference.socket());
            assertEquals(reference.baseAttributes().getOrDefault("corpunk:mass", -1.0).doubleValue(),
                    guess.baseAttributes().getOrDefault("corpunk:mass", -1.0).doubleValue(), 0.001,
                    reference.socket() + " mass");
            assertTrue(inside(reference.hitCenter(), guess.hitCenter(), guess.hitRadius()),
                    reference.socket() + ": the authored centre " + reference.hitCenter() + " lands outside"
                            + " the derived band " + guess.hitCenter() + "+" + guess.hitRadius());
            assertTrue(inside(guess.hitCenter(), reference.hitCenter(), reference.hitRadius()),
                    reference.socket() + ": the derived centre " + guess.hitCenter() + " lands outside"
                            + " the authored box " + reference.hitCenter() + "+" + reference.hitRadius());
        }
    }

    private static boolean inside(List<Double> point, List<Double> centre, List<Double> radius) {
        for (int i = 0; i < 3; i++) {
            if (point.get(i) < centre.get(i) - radius.get(i) - 1e-6) return false;
            if (point.get(i) > centre.get(i) + radius.get(i) + 1e-6) return false;
        }
        return true;
    }
}

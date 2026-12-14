package dev.utf28.corpunk.anatomy;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.anatomy.FallbackFactory;
import dev.utf28.corpunk.core.decay.DecayModel;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.data.AnatomyJson;
import dev.utf28.corpunk.data.CorpunkDataRegistry;
import dev.utf28.corpunk.data.ShapeJson;
import dev.utf28.corpunk.data.ValidationIssue;
import dev.utf28.corpunk.shape.LimbTemplates;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bridge from a datapack's {@code parts[]} to a limb that exists. The interesting failure here is not
 * a wrong number, it is an identity: a corpse re-harvested after a relog must yield the <em>same</em> limb
 * uuids, or the host ends up paying for one arm twice - and two limbs forged by command must yield
 * <em>different</em> ones, or a bag silently swallows the second.
 *
 * <p>Runs on the shipped files, so it also fails if {@code generic_humanoid.json} and {@code zombie.json}
 * stop agreeing with the tooltips the lang files promise.
 */
class LimbInstanceFactoryTest {

    private static final int MAX_EDGE = 16;
    /** The shipped data lives in the datagen tree since B5, and this test reads the committed bytes. */
    private static final Path DATA = Path.of("src", "generated", "resources", "data", "corpunk");
    private static final FallbackFactory.Box HUMANOID = FallbackFactory.Box.of(0.6, 1.9, 0.6);

    /** The tag the shipped zombie spec targets; tag membership itself is B2's test to prove. */
    private static final List<String> UNDEAD_TAG = List.of("#corpunk:undead_humanoid");

    private final UUID corpse = UUID.nameUUIDFromBytes("the-same-zombie".getBytes(StandardCharsets.UTF_8));

    @BeforeEach
    void publishTheShippedTables() throws IOException {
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

    @Test
    void theSameCorpseHarvestedTwiceIsTheSameLimb() {
        AnatomySpec.LimbSpec arm = LimbInstanceFactory.declare(LimbId.parse("corpunk:left_arm"));
        Origin origin = new Origin("minecraft:zombie", corpse, "minecraft:overworld", 1000L);

        LimbInstance first = LimbInstanceFactory.from(arm, origin, 1000L);
        LimbInstance again = LimbInstanceFactory.from(arm, origin, 40_000L);

        assertEquals(first.id(), again.id(), "re-identifying a corpse must not duplicate its contribution");
        assertEquals(first.attributes(), again.attributes());
        assertEquals(first.limbId(), again.limbId());
    }

    @Test
    void limbsForgedByCommandNeverShareAnIdentity() {
        AnatomySpec.LimbSpec arm = LimbInstanceFactory.declare(LimbId.parse("corpunk:left_arm"));
        LimbInstance a = LimbInstanceFactory.from(arm, Origin.unknown(), 0L);
        LimbInstance b = LimbInstanceFactory.from(arm, Origin.unknown(), 0L);
        assertNotEquals(a.id(), b.id(), "two given arms have to fit in one bag at once");
        assertNotEquals(LimbInstanceFactory.blank(LimbId.parse("corpunk:tail")).id(),
                LimbInstanceFactory.blank(LimbId.parse("corpunk:tail")).id());
    }

    @Test
    void aZombieArmCarriesTheNumbersItsDatapackWrote() {
        LimbInstance arm = LimbInstanceFactory.from(
                LimbInstanceFactory.declare(LimbId.parse("corpunk:left_arm")),
                new Origin("minecraft:zombie", corpse, "minecraft:overworld", 20L), 20L);

        assertEquals("corpunk:arm_left", arm.shapeId(), "the spec's shape ref wins over the limb id");
        assertEquals(3.4, arm.attributes().get("corpunk:mass", 0.0), 1e-9);
        assertEquals(1.0, arm.vitality(), 1e-9);
        assertEquals(20L, arm.createdGameTime());
        assertTrue(arm.hasTag("corpunk:limb"));
        assertTrue(arm.hasTag("corpunk:flesh"));
    }

    /** {@code declare} has to pick the same spec on every machine, so it uses the ladder's own sort key. */
    @Test
    void theMostSpecificRuleSuppliesAGivenLimb() {
        AnatomySpec.LimbSpec arm = LimbInstanceFactory.declare(LimbId.parse("corpunk:left_arm"));
        assertEquals(BodySocket.ARM_L, arm.socket());
        assertEquals("corpunk:arm_left", arm.shapeRef(), "zombie (priority 10) beats generic_humanoid (100)");
        assertNull(LimbInstanceFactory.declare(LimbId.parse("corpunk:tail")));
    }

    /**
     * The two torsos are two limbs, not one limb with two shapes: the preset table is keyed by limb id, so
     * a second {@code corpunk:torso} pointing at the gaunt geometry would make every unidentified torso
     * resolve to whichever file was read last.
     */
    @Test
    void eachTorsoKeepsItsOwnPreset() {
        AnatomySpec.LimbSpec baseline = LimbInstanceFactory.declare(LimbId.parse("corpunk:torso"));
        AnatomySpec.LimbSpec gaunt = LimbInstanceFactory.declare(LimbId.parse("corpunk:torso_gaunt"));

        assertEquals(BodySocket.TORSO, baseline.socket());
        assertEquals("corpunk:torso", baseline.shapeRef());
        assertEquals(BodySocket.TORSO, gaunt.socket());
        assertEquals("corpunk:torso_gaunt", gaunt.shapeRef(), "the husk (priority 5) is the only spec with it");
        assertEquals("corpunk:torso_gaunt",
                LimbTemplates.presetShapeId("corpunk:torso_gaunt", "corpunk:torso_gaunt"));
    }

    @Test
    void aResolvedBodyYieldsEveryPartOnce() {
        AnatomyIndex.Result zombie = AnatomyIndex.resolve("minecraft:zombie", UNDEAD_TAG, HUMANOID);
        List<LimbInstance> limbs = LimbInstanceFactory.forBody(zombie,
                new Origin("minecraft:zombie", corpse, "minecraft:overworld", 100L), 100L);

        assertEquals(zombie.spec().parts().size(), limbs.size());
        Set<UUID> ids = new HashSet<>();
        Set<BodySocket> sockets = new HashSet<>();
        for (LimbInstance limb : limbs) {
            assertTrue(ids.add(limb.id()), "two parts share a uuid: " + limb.limbId());
            BodySocket socket = socketOf(zombie, limb);
            assertTrue(sockets.add(socket), "two parts claim socket " + socket);
        }
        assertEquals(6, limbs.size(), "zombie's own four plus the humanoid's two");

        LimbInstance torso = limbFor(limbs, "corpunk:torso");
        assertEquals(12.8, torso.attributes().get("corpunk:mass", 0.0), 1e-9);
        assertEquals("corpunk:torso", torso.shapeId());
        assertEquals(3.4, limbFor(limbs, "corpunk:left_arm").attributes().get("corpunk:mass", 0.0), 1e-9);
    }

    @Test
    void ageingHalvesAtTheHalfLifeAndIgnoresClockSkew() {
        DecayModel.Params params = DecayModel.Params.zombieArm();
        LimbInstance fresh = LimbInstanceFactory.from(
                LimbInstanceFactory.declare(LimbId.parse("corpunk:left_arm")),
                new Origin("minecraft:zombie", corpse, "minecraft:overworld", 0L), 0L);

        long half = (long) params.halfLifeTicks();
        assertEquals(0.5, LimbInstanceFactory.aged(fresh, half, params).vitality(), 1e-9);
        assertEquals(1.0, LimbInstanceFactory.aged(fresh, -100L, params).vitality(), 1e-9,
                "a limb stamped in the future is not a time machine");
        assertEquals(1.0, LimbInstanceFactory.aged(fresh, 10_000L, DecayModel.Params.immortal())
                .vitality(), 1e-9);

        LimbInstance halfWay = LimbInstanceFactory.aged(fresh, half / 2, params);
        assertEquals(LimbInstanceFactory.aged(fresh, half, params).vitality(),
                LimbInstanceFactory.aged(halfWay, half / 2 + halfWay.createdGameTime(), params).vitality(),
                1e-9, "two quarter-half-life steps must equal one half-life step, or reloads change the meat");
    }

    @Test
    void onlyLimbsSomeDatapackDeclaresAreOffered() {
        List<LimbId> declared = LimbInstanceFactory.declared();
        assertTrue(declared.contains(LimbId.parse("corpunk:left_arm")));
        assertTrue(declared.contains(LimbId.parse("corpunk:head")));
        // The procedural bodies are not in the table - FallbackFactory builds them per entity, on demand -
        // so /give cannot offer their legs. That is the honest limitation, and the command says so.
        assertFalse(declared.contains(LimbId.parse("corpunk:front_left_leg")));
        assertFalse(declared.contains(LimbId.parse("corpunk:tail")));
        assertEquals(declared, declared.stream().sorted().toList(), "completion order is user-visible");
    }

    @Test
    void anEmptyTableStillForgesSomethingToHold() {
        CorpunkDataRegistry.publishAnatomies(List.of(), List.of());
        assertNull(LimbInstanceFactory.declare(LimbId.parse("corpunk:left_arm")));
        LimbInstance blank = LimbInstanceFactory.blank(LimbId.parse("corpunk:left_arm"), "corpunk:limb");
        assertEquals("corpunk:left_arm", blank.shapeId());
        assertEquals(0.0, blank.quality(), 1e-9);
        assertTrue(blank.hasTag("corpunk:limb"));
    }

    private static BodySocket socketOf(AnatomyIndex.Result result, LimbInstance limb) {
        for (AnatomySpec.LimbSpec part : result.spec().parts()) {
            if (part.limb().equals(limb.limbId())) return part.socket();
        }
        throw new AssertionError("no part declares " + limb.limbId());
    }

    private static LimbInstance limbFor(List<LimbInstance> limbs, String limbId) {
        LimbId id = LimbId.parse(limbId);
        for (LimbInstance limb : limbs) {
            if (limb.limbId().equals(id)) return limb;
        }
        throw new AssertionError("body has no " + limbId);
    }

    private static List<Path> jsonIn(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
    }

    private static JsonObject read(Path file) throws IOException {
        JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
        return root.getAsJsonObject();
    }
}

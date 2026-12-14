package dev.utf28.corpunk.anatomy;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.anatomy.FallbackFactory;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.limb.Origin;
import dev.utf28.corpunk.core.volume.ConnectorCell;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Voxel;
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
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The fixture PR1 is judged on: one torso a zombie is buried with, one asymmetric variant, and the
 * agreement two machines have to reach about both without ever talking to each other.
 *
 * <p>Everything asserted here is what the surgery milestone installs and renders: which cells the torso
 * occupies, where its pins are, which way round it faces, and which numbers it prices at. Two clients
 * that disagree about any of those show two different bodies for the same corpse, and the only place to
 * catch that is before a player is holding the limb.
 */
class TorsoFixtureTest {

    private static final int MAX_EDGE = 16;
    private static final Path DATA = Path.of("src", "generated", "resources", "data", "corpunk");
    private static final FallbackFactory.Box HUMANOID = FallbackFactory.Box.of(0.6, 1.9, 0.6);

    /** A fixed corpse, so "the same fixture on two machines" is a statement about this file. */
    private static final UUID CORPSE = UUID.nameUUIDFromBytes("corpunk-torso-fixture".getBytes(
            StandardCharsets.UTF_8));

    /** The cells the gaunt variant has lost, all of them on the chest slice. */
    private static final List<Voxel> GAUNT_HOLES = List.of(new Voxel(0, 5, 0), new Voxel(1, 2, 0),
            new Voxel(1, 1, 0), new Voxel(2, 1, 0), new Voxel(1, 0, 0));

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
    void theBaselineTorsoOccupiesTheVanillaBody() {
        LimbShape torso = CorpunkDataRegistry.shape("corpunk:torso");

        assertEquals(4, torso.width());
        assertEquals(6, torso.height());
        assertEquals(2, torso.depth(), "the vanilla body is 8x12x4 px, and a voxel is 2 px");
        assertEquals(48, torso.cellCount());
        assertTrue(torso.isContiguous(), "a torso in two pieces cannot be installed as one part");
        assertEquals(5, torso.connectors().size());
        assertEquals(torso.anchor(), connector(torso, "neck").local(),
                "the anchor is the neck pin, so 'which way is up' needs no model");
        for (ConnectorCell pin : torso.connectors()) {
            assertTrue(torso.cells().contains(pin.local()), pin.id() + " sits on no cell");
            assertFalse(torso.cells().contains(pin.mouth()), pin.id() + " points into its own meat");
        }
    }

    /** An asymmetric silhouette is the only way a player can tell a torso was installed backwards. */
    @Test
    void theGauntTorsoIsAsymmetricAndStillOnePiece() {
        LimbShape gaunt = CorpunkDataRegistry.shape("corpunk:torso_gaunt");
        LimbShape baseline = CorpunkDataRegistry.shape("corpunk:torso");

        assertEquals(43, gaunt.cellCount());
        assertTrue(gaunt.isContiguous(), "the spine slice holds the chest together");
        for (Voxel hole : GAUNT_HOLES) {
            assertFalse(gaunt.cells().contains(hole), "expected a hole at " + hole);
            assertTrue(baseline.cells().contains(hole), "the baseline is solid at " + hole);
        }
        for (int x = 0; x < gaunt.width(); x++) {
            for (int y = 0; y < gaunt.height(); y++) {
                assertTrue(gaunt.cells().contains(new Voxel(x, y, 1)), "the spine slice lost " + x + "," + y);
            }
        }
        assertEquals(pinsOf(baseline), pinsOf(gaunt), "the variant has to fit every socket the baseline does");
    }

    /** The chest is z = 0 and the spine is z = 1; a renderer that swaps them shows a back to the player. */
    @Test
    void theFrontOfTheTorsoIsTheSliceWithoutTheNeck() {
        LimbShape gaunt = CorpunkDataRegistry.shape("corpunk:torso_gaunt");

        assertEquals(1, connector(gaunt, "neck").local().z(), "the neck belongs to the spine slice");
        assertEquals(0, connector(gaunt, "aorta").local().z(), "the aorta leaves through the belly");
        assertEquals(new Voxel(0, 1, 0), connector(gaunt, "neck").normal());
        assertEquals(new Voxel(-1, 0, 0), connector(gaunt, "shoulder_l").normal());
        assertEquals(new Voxel(1, 0, 0), connector(gaunt, "shoulder_r").normal());
        assertTrue(GAUNT_HOLES.stream().allMatch(hole -> hole.z() == 0),
                "every hole is on the chest, which is what makes the front recognisable");
    }

    /** The acceptance row itself: the same fixture yields the same limb on both developers' machines. */
    @Test
    void theSameFixtureYieldsTheSameLimbEverywhere() {
        Origin zombie = new Origin("minecraft:zombie", CORPSE, "minecraft:overworld", 100L);
        LimbInstance first = LimbInstanceFactory.from(torsoSpec("minecraft:zombie"), zombie, 100L);
        LimbInstance again = LimbInstanceFactory.from(torsoSpec("minecraft:zombie"), zombie, 9_000L);

        assertEquals(first.id(), again.id());
        assertEquals(LimbInstance.deterministicId(LimbInstanceFactory.ID_NAMESPACE,
                List.of(CORPSE.toString(), "minecraft:zombie", "torso", "corpunk:torso")), first.id());
        assertEquals("corpunk:torso", first.shapeId());
        assertEquals(1.0, first.vitality(), 1e-9);

        LimbInstance gaunt = LimbInstanceFactory.from(torsoSpec("minecraft:husk"),
                new Origin("minecraft:husk", CORPSE, "minecraft:overworld", 100L), 100L);
        assertEquals("corpunk:torso_gaunt", gaunt.limbId().asString());
        assertNotEquals(first.id(), gaunt.id(), "two limbs of one corpse are two pieces of meat");
    }

    /** "属性差异可见" is a requirement, not a hope: the two torsos must not price the same. */
    @Test
    void anUnidentifiedTorsoCarriesTheNumbersItsDatapackPublished() {
        Origin origin = new Origin("minecraft:zombie", CORPSE, "minecraft:overworld", 100L);
        LimbInstance baseline = LimbInstanceFactory.from(torsoSpec("minecraft:zombie"), origin, 100L);
        LimbInstance gaunt = LimbInstanceFactory.from(torsoSpec("minecraft:husk"), origin, 100L);

        assertEquals(12.8, baseline.attributes().get("corpunk:mass", 0.0), 1e-9);
        assertEquals(9.6, gaunt.attributes().get("corpunk:mass", 0.0), 1e-9);
        assertEquals(0.45, baseline.attributes().get("corpunk:nerve_density", 0.0), 1e-9);
        assertEquals(0.5, gaunt.attributes().get("corpunk:mana_conduit", 0.0), 1e-9);
        assertNotEquals(baseline.quality(), gaunt.quality(), 1e-9);
        assertTrue(baseline.hasTag("corpunk:core"));
        assertTrue(gaunt.hasTag("corpunk:undead"));
    }

    private static AnatomySpec.LimbSpec torsoSpec(String entityTypeId) {
        AnatomyIndex.Result result = AnatomyIndex.resolve(entityTypeId, List.of(), HUMANOID);
        AnatomySpec.LimbSpec torso = result.spec().bySocket(BodySocket.TORSO);
        assertTrue(torso != null, entityTypeId + " has no torso");
        return torso;
    }

    private static ConnectorCell connector(LimbShape shape, String id) {
        for (ConnectorCell pin : shape.connectors()) {
            if (pin.id().equals(id)) return pin;
        }
        throw new AssertionError(shape.id() + " has no connector " + id);
    }

    /** Connector identity without the id, which is what "the same sockets" means to a mating check. */
    private static Set<String> pinsOf(LimbShape shape) {
        Set<String> out = new java.util.TreeSet<>();
        for (ConnectorCell pin : shape.connectors()) {
            out.add(pin.id() + "@" + pin.local() + ":" + pin.normal() + ":" + pin.bus() + ":" + pin.pin());
        }
        return out;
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
}

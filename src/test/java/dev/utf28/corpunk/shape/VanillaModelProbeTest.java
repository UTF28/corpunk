package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.shape.Observation.Backend;
import dev.utf28.corpunk.shape.Observation.PoseSource;
import net.minecraft.client.model.ChickenModel;
import net.minecraft.client.model.CowModel;
import net.minecraft.client.model.FrogModel;
import net.minecraft.client.model.GoatModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.WolfModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code ModelProbe} against models Minecraft authored itself.
 *
 * <p>Every other probe test hands the probe boxes it was given, which proves the arithmetic but not
 * the assumption underneath it: that a real 1.20.1 model can be read at all. Vanilla proves it, and
 * these classes are the least movable target available — no mod author's naming habits in the way.
 *
 * <p>Two shapes of model have to work, because vanilla uses both:
 * <ul>
 *   <li>{@link FrogModel} and friends are {@code HierarchicalModel} and hand over a root;</li>
 *   <li>the {@code AgeableListModel} family — cow, wolf, chicken, goat, player — keeps its bones in
 *       fields ({@code protected} for most of them) and throws the baked root away.</li>
 * </ul>
 * Reading the second one is what {@code flatParts} exists for, and why that scan walks the class
 * hierarchy instead of calling {@code getFields()}: restricted to public visibility a cow reports
 * zero bones, which is indistinguishable from a GeckoLib model and would quietly drop every farm
 * animal onto collision fallback.
 *
 * <p>The dump under {@code build/reports/corpunk/} is there so the coordinate conventions get
 * settled against raw numbers rather than against somebody's memory of the wiki.
 */
class VanillaModelProbeTest {

    private static ModelPart bake(LayerDefinition layer) {
        return layer.bakeRoot();
    }

    private static List<Observation> probeAll() {
        List<Observation> out = new ArrayList<>();
        out.add(ModelProbe.probeModel("minecraft:cow", new CowModel<>(bake(CowModel.createBodyLayer()))));
        out.add(ModelProbe.probeModel("minecraft:wolf", new WolfModel<>(bake(WolfModel.createBodyLayer()))));
        out.add(ModelProbe.probeModel("minecraft:chicken",
                new ChickenModel<>(bake(ChickenModel.createBodyLayer()))));
        out.add(ModelProbe.probeModel("minecraft:goat", new GoatModel<>(bake(GoatModel.createBodyLayer()))));
        out.add(ModelProbe.probeModel("minecraft:frog", new FrogModel<>(bake(FrogModel.createBodyLayer()))));
        out.add(ModelProbe.probeModel("minecraft:player", new PlayerModel<>(
                bake(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, false), 64, 32)), false)));
        out.add(ModelProbe.probeModel("minecraft:zombie", new HumanoidModel<>(
                bake(LayerDefinition.create(HumanoidModel.createMesh(CubeDeformation.NONE, 0.0F), 64, 32)))));
        return out;
    }

    @Test
    void everyVanillaModelReachesABackendRatherThanReportingNothing() {
        for (Observation obs : probeAll()) {
            assertTrue(obs.backend() != Backend.NONE,
                    () -> obs.entityType() + " fell through to NONE: " + obs.describe(8));
            assertTrue(obs.cubeCount() > 0, () -> obs.entityType() + " has no cubes: " + obs.describe(8));
            assertNotNull(obs.bounds(), obs.entityType());
        }
    }

    @Test
    void theHierarchicalAndTheFieldBasedFamilyLandOnTheirOwnBackends() {
        Observation frog = ModelProbe.probeModel("minecraft:frog",
                new FrogModel<>(bake(FrogModel.createBodyLayer())));
        Observation cow = ModelProbe.probeModel("minecraft:cow",
                new CowModel<>(bake(CowModel.createBodyLayer())));
        assertEquals(Backend.HIERARCHICAL, frog.backend());
        assertEquals(Backend.FLAT_MODEL_FIELDS, cow.backend(),
                "QuadrupedModel keeps its bones in protected fields, reachable only by scanning");
        for (Observation obs : List.of(frog, cow)) {
            assertEquals(PoseSource.INITIAL_POSE, obs.poseSource(),
                    obs.entityType() + " was baked from a PartDefinition, so it carries an authored rest pose");
            assertTrue(obs.bones().size() >= 4,
                    () -> obs.entityType() + " only found " + obs.bones().size() + " bones:\n" + obs.describe(8));
        }
    }

    /**
     * The 1/16 conversion, asserted as a magnitude bound instead of a table of coordinates: none of
     * these mobs is three blocks wide or four tall, and the same geometry read in model units is 16x
     * that, so skipping the division cannot slip past.
     */
    @Test
    void realModelsComeOutInTheRightUnitsNotSixteenTimesTooBig() {
        for (Observation obs : probeAll()) {
            BoneBox box = obs.bounds();
            String where = obs.entityType() + " bounds=" + box;
            assertTrue(box.width() < 3.0F, where + " width over 3 blocks reads as model units");
            assertTrue(box.height() < 4.0F, where + " height over 4 blocks reads as model units");
            assertTrue(box.depth() < 3.0F, where + " depth over 3 blocks reads as model units");
        }
    }

    /**
     * How many bilateral structures each model yields. Read off
     * {@code build/reports/corpunk/vanilla-probe-dump.txt}, not off a wiki: cow/wolf/goat give two leg
     * pairs, goat gives a third for the horns, chicken's is legs plus wings, the frog's is eyes, arms
     * and hind legs, and the player's eight is the humanoid limbs counted once per armour layer that
     * shares a bone's shape. No bone name is consulted to produce any of these.
     */
    @Test
    void bilateralStructuresAreCountedFromGeometryAlone() {
        Map<String, Integer> expected = new TreeMap<>();
        expected.put("minecraft:cow", 2);
        expected.put("minecraft:wolf", 2);
        expected.put("minecraft:chicken", 2);
        expected.put("minecraft:goat", 3);
        expected.put("minecraft:frog", 3);
        expected.put("minecraft:player", 8);
        expected.put("minecraft:zombie", 2);
        Map<String, Observation> probed = new TreeMap<>();
        for (Observation obs : probeAll()) probed.put(obs.entityType(), obs);
        for (Map.Entry<String, Integer> entry : expected.entrySet()) {
            Observation obs = probed.get(entry.getKey());
            assertNotNull(obs, entry.getKey() + " was never probed");
            int pairs = obs.mirrorPairs().size();
            assertTrue(pairs == entry.getValue(),
                    () -> obs.entityType() + " pairs=" + pairs + " expected=" + entry.getValue()
                            + "\n" + obs.describe(8));
            assertTrue(obs.nearMirrorPairs().isEmpty(),
                    () -> obs.entityType() + " left the pairing rule unsure:\n" + obs.describe(8));
            assertTrue(obs.clusters().size() == 1,
                    () -> obs.entityType() + " is not one connected body:\n" + obs.describe(8));
        }
    }

    @Test
    void probingRestoresThePoseItTouchedAndRepeatsItselfExactly() {
        CowModel<?> model = new CowModel<>(bake(CowModel.createBodyLayer()));
        ModelPart head = model.getHead();
        head.xRot = 0.7F;
        head.yRot = -0.4F;
        head.zRot = 0.2F;
        head.setPos(3.0F, 5.0F, -2.0F);
        PartPose before = head.storePose();

        Observation first = ModelProbe.probeModel("minecraft:cow", model);
        PartPose after = head.storePose();
        assertPoseEquals(before, after);
        assertEquals(first.geometryDigest(),
                ModelProbe.probeModel("minecraft:cow", model).geometryDigest(),
                "two probes of an untouched model must agree, or staleness checks are noise");

        head.xRot = 0.7F;
        assertEquals(first.pathDigest(), ModelProbe.probeModel("minecraft:cow", model).pathDigest());
    }

    private static void assertPoseEquals(PartPose expected, PartPose actual) {
        assertEquals(expected.x, actual.x, 1.0E-6F, "x");
        assertEquals(expected.y, actual.y, 1.0E-6F, "y");
        assertEquals(expected.z, actual.z, 1.0E-6F, "z");
        assertEquals(expected.xRot, actual.xRot, 1.0E-6F, "xRot");
        assertEquals(expected.yRot, actual.yRot, 1.0E-6F, "yRot");
        assertEquals(expected.zRot, actual.zRot, 1.0E-6F, "zRot");
    }

    @Test
    void dumpsTheRawNumbersForReading() throws IOException {
        StringBuilder sb = new StringBuilder(4096);
        for (Observation obs : probeAll()) {
            sb.append(obs.describe(8)).append('\n');
        }
        Path dir = Path.of(System.getProperty("user.dir"), "build", "reports", "corpunk");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("vanilla-probe-dump.txt"), sb.toString(), StandardCharsets.UTF_8);
        assertTrue(sb.length() > 1000, "the dump looks empty: " + sb.length() + " chars");
    }
}

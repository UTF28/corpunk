package dev.utf28.corpunk.datagen;

import com.google.gson.JsonObject;
import dev.utf28.corpunk.body.ModAttributesBridge;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.decay.DecayModel;
import dev.utf28.corpunk.core.limb.LimbDisplay;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.data.AnatomyJson;
import dev.utf28.corpunk.data.ShapeJson;
import dev.utf28.corpunk.data.ValidationIssue;
import dev.utf28.corpunk.registry.ModAttributes;
import dev.utf28.corpunk.shape.ShapeDumpWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import net.minecraft.data.CachedOutput;
import net.minecraft.data.PackOutput;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What M1-B5 has to prove is not that the providers run - {@code runData} shows that - but that the files
 * they emit mean the same thing to the loaders as the ones they replaced, and that the tree in the
 * repository is the tree the providers produce.
 *
 * <p>The first is a round trip: render a spec, parse it back with {@code AnatomyJson}, compare objects. The
 * second is a staleness guard: the committed files are read off the test classpath (they are only there
 * because {@code build.gradle} merges {@code src/generated/resources}) and must equal a fresh render. Hand
 * editing the generated folder therefore fails a test rather than shipping quietly, which is the only
 * practical enforcement of "this folder is datagen-owned".
 */
class DatagenParityTest {

    private static final int MAX_EDGE = 16;

    @Test
    void generatedAnatomyReadsBackAsTheSameSpec() {
        for (AnatomySpec spec : BuiltInAnatomies.all()) {
            List<ValidationIssue> warnings = new ArrayList<>();
            AnatomySpec parsed = AnatomyJson.parse(json(CorpunkAnatomyProvider.json(spec)), MAX_EDGE,
                    warnings, spec.id());
            assertEquals(List.of(), warnings, spec.id() + " wrote a field the reader complains about: "
                    + describe(warnings));
            assertEquals(spec, parsed, spec.id() + " does not survive its own file");
        }
    }

    @Test
    void generatedAnatomyCarriesNoUnknownField() {
        for (AnatomySpec spec : BuiltInAnatomies.all()) {
            String text = CorpunkAnatomyProvider.json(spec);
            for (String forbidden : List.of("voxels_per_block", "\"replace\"")) {
                assertTrue(!text.contains(forbidden), spec.id() + " writes " + forbidden
                        + ", which the reader either defaults or refuses");
            }
        }
    }

    @Test
    void anatomyRenderIsByteStableAndUsesLfOnly() {
        for (AnatomySpec spec : BuiltInAnatomies.all()) {
            String first = CorpunkAnatomyProvider.json(spec);
            assertEquals(first, CorpunkAnatomyProvider.json(spec), spec.id() + " rendered twice differently");
            assertTrue(first.indexOf('\r') < 0, spec.id() + " must not depend on the platform line ending");
            assertTrue(first.endsWith("}\n"), spec.id() + " should end with a newline");
        }
    }

    @Test
    void shippedShapesLoadBackWithTheSameDigest() {
        for (LimbShape shape : BuiltInShapes.all()) {
            List<ValidationIssue> warnings = new ArrayList<>();
            LimbShape parsed = ShapeJson.parse(json(ShapeDumpWriter.json(shape, null)), MAX_EDGE, warnings,
                    shape.id());
            assertEquals(List.of(), warnings, shape.id() + " baked a file the reader complains about: "
                    + describe(warnings));
            assertEquals(shape.digest(), parsed.digest(), shape.id() + " changed shape through its own file");
            assertTrue(parsed.isContiguous(), shape.id() + " is not one piece");
            assertEquals(shape.connectors().size(), parsed.connectors().size(),
                    shape.id() + " lost a connector");
        }
    }

    @Test
    void busAndPinSpellingsTheWriterPrefersAreTheOnesTheReaderAccepts() {
        // ShapeDumpWriter prints enum names lower-case; the committed files used upper-case before B5, so
        // both have to parse or a third-party pack silently loses its connectors.
        LimbShape shape = BuiltInShapes.arm(true);
        String lower = ShapeDumpWriter.json(shape, null);
        assertTrue(lower.contains("\"bus\": \"nerve\""), "expected lower-case bus, got\n" + lower);
        String upper = lower.replace("\"nerve\"", "\"NERVE\"").replace("\"male\"", "\"MALE\"");
        LimbShape reread = ShapeJson.parse(json(upper), MAX_EDGE, new ArrayList<>(), shape.id());
        assertEquals(shape.digest(), reread.digest(), "the same connector read in another case must match");
    }

    @Test
    void providersWriteIntoTheFoldersTheLoadersScan(@TempDir Path dir) throws IOException {
        PackOutput out = new PackOutput(dir);
        new CorpunkAnatomyProvider(out).run(CachedOutput.NO_CACHE).join();
        new CorpunkShapeProvider(out).run(CachedOutput.NO_CACHE).join();
        new CorpunkLangProvider(out).run(CachedOutput.NO_CACHE).join();

        for (String expected : List.of(
                "data/corpunk/anatomy/corpunk/zombie.json",
                "data/corpunk/anatomy/corpunk/husk.json",
                "data/corpunk/anatomy/corpunk/generic_humanoid.json",
                "data/corpunk/limb_shape/corpunk/arm_left.json",
                "data/corpunk/limb_shape/corpunk/arm_right.json",
                "data/corpunk/limb_shape/corpunk/torso.json",
                "data/corpunk/limb_shape/corpunk/torso_gaunt.json",
                "assets/corpunk/lang/zh_cn.json",
                "assets/corpunk/lang/en_us.json")) {
            assertTrue(Files.isRegularFile(dir.resolve(expected)), "provider did not write " + expected);
        }
        assertEquals(CorpunkAnatomyProvider.json(BuiltInAnatomies.zombie()),
                Files.readString(dir.resolve("data/corpunk/anatomy/corpunk/zombie.json"),
                        StandardCharsets.UTF_8), "a file and a render must be the same bytes");
    }

    @Test
    void committedGeneratedTreeIsNotStale() throws IOException {
        for (AnatomySpec spec : BuiltInAnatomies.all()) {
            String committed = readClasspath("data/corpunk/anatomy/corpunk/"
                    + spec.id().substring(spec.id().indexOf(':') + 1) + ".json");
            assertEquals(CorpunkAnatomyProvider.json(spec), committed, spec.id()
                    + " is out of date in src/generated/resources - run ./gradlew runData");
        }
        for (LimbShape shape : BuiltInShapes.all()) {
            String committed = readClasspath("data/corpunk/limb_shape/corpunk/"
                    + shape.id().substring(shape.id().indexOf(':') + 1) + ".json");
            assertTrue(committed.contains("\"id\": \"" + shape.id() + "\""),
                    "the committed shape does not name itself");
            assertEquals(shape.digest(), ShapeJson.parse(json(committed), MAX_EDGE, new ArrayList<>(),
                    shape.id()).digest(), shape.id() + " in the repository differs from the generator");
        }
    }

    /**
     * The bag's tool whitelist ships empty, and the file has to exist for a pack to be able to add to it:
     * an absent item tag is silently empty, so a missing file and an intentionally empty one look the same
     * in the game.
     */
    @Test
    void theBagToolWhitelistShipsEmpty() throws IOException {
        JsonObject tag = json(readClasspath("data/corpunk/tags/items/bag_tools.json"));
        assertEquals(0, tag.getAsJsonArray("values").size(),
                "the mod ships no tool item; a pack decides what the bar accepts");
    }

    @Test
    void bothLocalesSayTheSameThingsInTheSameOrder() {
        Map<String, String[]> table = CorpunkLangProvider.build();
        assertTrue(table.size() > 20, "the lang table shrank: " + table.size() + " rows");
        for (Map.Entry<String, String[]> row : table.entrySet()) {
            assertNotNull(row.getValue()[0], row.getKey() + " has no Chinese row");
            assertNotNull(row.getValue()[1], row.getKey() + " has no English row");
            assertTrue(row.getValue()[0].contains("%s") == row.getValue()[1].contains("%s"),
                    row.getKey() + " only one language passes an argument");
        }
        // Every limb a body plan declares, and every decay stage the game can reach, has to be nameable.
        Set<LimbId> limbs = CorpunkLangProvider.namedLimbs();
        assertTrue(limbs.size() >= 6, "no limbs to name: " + limbs);
        for (DecayModel.Stage stage : DecayModel.Stage.values()) {
            assertTrue(table.keySet().stream().anyMatch(key -> key.endsWith(stage.name().toLowerCase(
                    Locale.ROOT))), "stage " + stage + " is unnamed");
        }
    }

    /**
     * Three files agree only by promise: the attributes {@code registry/ModAttributes} registers, the table
     * in {@code body/ModAttributesBridge}, and the lang rows this provider emits. A registered attribute
     * with no row prints {@code attribute.name.corpunk.limb_mass} to a player; a bridge key with no row
     * prints {@code corpunk.attribute.grip} in a tooltip; a bridge row aimed at an attribute nobody
     * registers writes a modifier that vanishes. All three are one assertion each.
     */
    @Test
    void hostAttributesBridgeRowsAndLangAgree() {
        Map<String, String[]> table = CorpunkLangProvider.build();
        for (String path : ModAttributes.PATHS) {
            assertTrue(table.containsKey(ModAttributes.descriptionId(path)),
                    "corpunk:" + path + " is registered with no name row");
        }
        for (String key : ModAttributesBridge.KEYS) {
            assertTrue(table.containsKey(LimbDisplay.attributeKey(key)),
                    key + " is a grafting table row with no tooltip row");
        }
        assertEquals(new TreeSet<>(ModAttributes.PATHS.stream().map(ModAttributes::id).toList()),
                new TreeSet<>(ModAttributesBridge.INSTANCE.forgeKeys()),
                "the bridge writes attributes the registry never registers, or ignores one it does");
    }

    private static String readClasspath(String path) throws IOException {
        try (InputStream in = DatagenParityTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, path + " must be on the test classpath, which is how src/generated/resources"
                    + " reaches the game");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static JsonObject json(String text) {
        return com.google.gson.JsonParser.parseString(text).getAsJsonObject();
    }

    private static List<String> describe(List<ValidationIssue> issues) {
        List<String> out = new ArrayList<>();
        for (ValidationIssue issue : issues) out.add(issue.formatted());
        return out;
    }
}

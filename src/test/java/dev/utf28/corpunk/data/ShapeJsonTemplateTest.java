package dev.utf28.corpunk.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.shape.ShapeTemplate;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The procedural spelling, read through the same file loader the committed shapes use.
 *
 * <p>What matters at this seam is that the two spellings coexist: a pack that writes {@code layers} keeps
 * working, a pack that writes a rule gets the rule, and a file that writes both is told which one won
 * rather than silently getting a mix.
 */
class ShapeJsonTemplateTest {

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static LimbShape parse(String text, List<ValidationIssue> warnings) {
        return ShapeJson.parse(json(text), 16, warnings, "test");
    }

    private static String template(String kind, int w, int h, int d, long seed, double knockout) {
        return "{\"schema_version\":1,\"id\":\"corpunk:gen_arm\",\"voxels_per_block\":8,"
                + "\"template\":{\"kind\":\"" + kind + "\",\"size\":[" + w + "," + h + "," + d + "]},"
                + "\"seed\":" + seed + ",\"noise\":{\"knockout\":" + knockout + "}}";
    }

    @Test
    void aTemplateFileReadsBackTheCellsTheGeneratorProduces() {
        LimbShape shape = parse(template("tapered", 4, 6, 4, 77L, 0.2), new ArrayList<>());

        assertEquals("corpunk:gen_arm", shape.id());
        assertEquals(ShapeTemplate.generate("tapered", 4, 6, 4, 77L, 0.2).size(), shape.cellCount());
        assertTrue(shape.isContiguous(), "the generator promises a whole limb, and the reader checks it");
    }

    /** One file, one shape - on the server and on a client two builds apart. */
    @Test
    void theSameFileReadsBackTheSameDigestTwice() {
        String text = template("tapered", 4, 6, 4, 77L, 0.2);

        assertEquals(parse(text, new ArrayList<>()).digest(),
                parse(text, new ArrayList<>()).digest());
    }

    @Test
    void anotherSeedIsAnotherLimb() {
        assertNotEquals(parse(template("tapered", 4, 6, 4, 77L, 0.2), new ArrayList<>()).digest(),
                parse(template("tapered", 4, 6, 4, 78L, 0.2), new ArrayList<>()).digest());
    }

    @Test
    void aTemplateWithoutNoiseIsStillAValidFile() {
        LimbShape shape = parse("{\"schema_version\":1,\"id\":\"corpunk:gen_arm\",\"voxels_per_block\":8,"
                + "\"template\":{\"kind\":\"box\",\"size\":[3,3,3]}}", new ArrayList<>());

        assertEquals(27, shape.cellCount());
    }

    @Test
    void anExplicitGeometryWinsOverARuleAndSaysSo() {
        List<ValidationIssue> warnings = new ArrayList<>();
        LimbShape shape = parse("{\"schema_version\":1,\"id\":\"corpunk:gen_arm\",\"voxels_per_block\":8,"
                + "\"layers\":[[\"#\"]],\"template\":{\"kind\":\"box\",\"size\":[3,3,3]}}", warnings);

        assertEquals(1, shape.cellCount());
        assertTrue(warnings.stream().anyMatch(issue -> issue.formatted().contains("template")),
                "a file declaring two geometries has to be told which one it got: " + warnings);
    }

    @Test
    void anUnknownTemplateKindIsRefusedRatherThanDefaulted() {
        assertThrows(JsonDataException.class,
                () -> parse(template("blob", 3, 3, 3, 0L, 0.0), new ArrayList<>()));
    }

    @Test
    void aTemplateWithNoSizeIsRefused() {
        assertThrows(JsonDataException.class, () -> parse(
                "{\"schema_version\":1,\"id\":\"corpunk:gen_arm\",\"voxels_per_block\":8,"
                        + "\"template\":{\"kind\":\"box\"}}", new ArrayList<>()));
    }

    @Test
    void theLayersSpellingStillWorks() {
        LimbShape shape = parse("{\"schema_version\":1,\"id\":\"corpunk:gen_arm\",\"voxels_per_block\":8,"
                + "\"layers\":[[\"#.#\",\"###\"]]}", new ArrayList<>());

        assertEquals(5, shape.cellCount());
    }
}

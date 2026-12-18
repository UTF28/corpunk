package dev.utf28.corpunk.data;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.anatomy.FallbackFactory;
import dev.utf28.corpunk.core.limb.LimbDisplay;
import dev.utf28.corpunk.core.limb.LimbGeneration;
import dev.utf28.corpunk.core.limb.LimbId;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Chinese and English ship as one unit, and nothing may reference a key that only one of them has.
 *
 * <p>Missing translations are not loud in Minecraft: the client prints the key, which looks like a broken
 * mod rather than a missing line, and half the time the only place it shows is a tooltip nobody opens
 * until a player reports it. These checks cost milliseconds and cover three distinct mistakes - a key in
 * one file only, an argument count that differs between the two files, and a key that code asks for but no
 * file defines.
 */
class LangSyncTest {

    /**
     * B5 moved the shipped data behind datagen, so the files these checks read are generated ones. Reading
     * them off disk rather than the classpath is what lets the test see a key that no provider emits.
     */
    private static final Path LANG = Path.of("src", "generated", "resources", "assets", "corpunk", "lang");
    private static final Path SRC = Path.of("src", "main", "java");
    private static final Path DATA = Path.of("src", "generated", "resources", "data", "corpunk");
    private static final Path AUTHORED = Path.of("src", "main", "resources");
    private static final List<String> FILES = List.of("zh_cn.json", "en_us.json");

    private static final Pattern TRANSLATABLE =
            Pattern.compile("translatable(?:WithFallback)?\\(\\s*\"([^\"]+)\"");
    private static final Pattern CJK = Pattern.compile("[\\u3400-\\u9FFF]");

    @Test
    void bothLanguagesArePresent() {
        assumePresent();
        for (String file : FILES) {
            assertTrue(Files.isRegularFile(LANG.resolve(file)), "missing " + file);
        }
    }

    /**
     * A second copy of a shipped file under {@code src/main/resources} would either break the resource merge
     * or silently win over the generated one, depending on source-set order. Only the code-side tables in
     * {@code datagen/} may decide this data now.
     */
    @Test
    void theAuthoredTreeHoldsNoShippedData() throws IOException {
        List<String> found = new ArrayList<>();
        for (String folder : List.of("assets/corpunk/lang", "data/corpunk/anatomy",
                "data/corpunk/limb_shape", "data/corpunk/tags")) {
            Path root = AUTHORED.resolve(folder);
            if (!Files.isDirectory(root)) continue;
            try (Stream<Path> files = Files.walk(root)) {
                files.filter(p -> p.toString().endsWith(".json"))
                        .forEach(p -> found.add(root.relativize(p).toString().replace('\\', '/')));
            }
        }
        assertEquals(List.of(), found,
                "these belong in src/generated/resources, where datagen owns them: " + found);
    }

    @Test
    void theTwoFilesCarryTheSameKeys() {
        assumePresent();
        Map<String, String> zh = read("zh_cn.json");
        Map<String, String> en = read("en_us.json");
        assertEquals(new TreeSet<>(en.keySet()), new TreeSet<>(zh.keySet()),
                "zh_cn and en_us must gain and lose keys together");
        assertFalse(zh.isEmpty(), "an empty lang file means the reader never ran");
    }

    /** "%s" counts have to match, or the Chinese tooltip drops an argument and prints a stray %s. */
    @Test
    void placeholderCountsMatchBetweenLanguages() {
        assumePresent();
        Map<String, String> zh = read("zh_cn.json");
        Map<String, String> en = read("en_us.json");
        List<String> mismatches = new ArrayList<>();
        for (String key : new TreeSet<>(zh.keySet())) {
            int a = occurrences(zh.get(key), "%s");
            int b = occurrences(en.get(key), "%s");
            if (a != b) mismatches.add(key + ": zh has " + a + ", en has " + b);
        }
        assertEquals(List.of(), mismatches);
    }

    @Test
    void everyKeySpelledInCodeExistsInBothLanguages() throws IOException {
        assumePresent();
        Map<String, String> zh = read("zh_cn.json");
        Map<String, String> en = read("en_us.json");
        List<String> missing = new ArrayList<>();
        for (String key : literalKeys()) {
            if (!zh.containsKey(key)) missing.add("zh_cn " + key);
            if (!en.containsKey(key)) missing.add("en_us " + key);
        }
        assertEquals(List.of(), missing, "a translatable key nobody translates prints its own name");
    }

    /**
     * The keys the code computes rather than spells: one per limb, one per attribute, one per decay stage.
     * Shipped datapack parts and every procedural body plan are both walked, so adding a limb to either
     * side without naming it fails here instead of in a screenshot.
     */
    @Test
    void everyLimbAttributeAndStageIsNamed() throws IOException {
        assumePresent();
        Map<String, String> zh = read("zh_cn.json");
        Map<String, String> en = read("en_us.json");
        List<String> missing = new ArrayList<>();

        Set<String> limbs = new TreeSet<>();
        Set<String> attributes = new TreeSet<>();
        for (Path file : jsonIn(DATA.resolve("anatomy"))) {
            for (AnatomySpec.LimbSpec part : AnatomyJson.parse(readJson(file), 16, new ArrayList<>(),
                    file.toString()).parts()) {
                limbs.add(part.limb().asString());
                attributes.addAll(part.baseAttributes().keySet());
            }
        }
        for (FallbackFactory.Box box : List.of(FallbackFactory.Box.of(0.6, 1.9, 0.6),
                FallbackFactory.Box.of(1.6, 1.4, 1.6), FallbackFactory.Box.of(1.6, 0.4, 1.6))) {
            AnatomySpec procedural = FallbackFactory.procedural("corpunk:test", box, 16);
            for (AnatomySpec.LimbSpec part : procedural.parts()) {
                limbs.add(part.limb().asString());
                attributes.addAll(part.baseAttributes().keySet());
            }
        }

        for (String limb : limbs) {
            require(missing, zh, en, LimbDisplay.nameKey(LimbId.parse(limb)));
        }
        for (String attribute : attributes) {
            require(missing, zh, en, LimbDisplay.attributeKey(attribute));
        }
        for (String stage : List.of("fresh", "wilting", "spoiled", "desiccated")) {
            require(missing, zh, en, LimbDisplay.STAGE_PREFIX + stage);
        }
        for (LimbGeneration.State state : LimbGeneration.State.values()) {
            require(missing, zh, en, LimbDisplay.identificationKey(state));
        }
        require(missing, zh, en, LimbDisplay.NAME_PREFIX + "empty");
        require(missing, zh, en, LimbDisplay.NAME_PREFIX + "corrupt");
        require(missing, zh, en, LimbDisplay.TOOLTIP_PREFIX + "origin");
        require(missing, zh, en, LimbDisplay.TOOLTIP_PREFIX + "vitality");
        require(missing, zh, en, LimbDisplay.TOOLTIP_PREFIX + "quality");
        require(missing, zh, en, LimbDisplay.TOOLTIP_PREFIX + "shape");

        assertEquals(List.of(), missing);
    }

    /**
     * The English file doubles as the fallback language, so an untranslated Chinese row is the more likely
     * miss. Keys whose text is only numbers and separators ("Cavity %sx%sx%s") are skipped on purpose.
     */
    @Test
    void chineseValuesAreChinese() {
        assumePresent();
        List<String> untranslated = new ArrayList<>();
        for (Map.Entry<String, String> entry : read("zh_cn.json").entrySet()) {
            String words = entry.getValue().replace("%s", "").trim();
            boolean hasLetter = words.chars().anyMatch(Character::isLetter);
            if (hasLetter && !CJK.matcher(entry.getValue()).find()) {
                untranslated.add(entry.getKey() + " = " + entry.getValue());
            }
        }
        assertEquals(List.of(), untranslated, "these rows were never translated");
    }

    private static void require(List<String> missing, Map<String, String> zh, Map<String, String> en,
                                String key) {
        if (!zh.containsKey(key)) missing.add("zh_cn " + key);
        if (!en.containsKey(key)) missing.add("en_us " + key);
    }

    private static Set<String> literalKeys() throws IOException {
        Set<String> out = new TreeSet<>();
        try (Stream<Path> files = Files.walk(SRC)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                Matcher matcher = TRANSLATABLE.matcher(Files.readString(file, StandardCharsets.UTF_8));
                while (matcher.find()) {
                    out.add(matcher.group(1));
                }
            }
        }
        return out;
    }

    private static Map<String, String> read(String file) {
        JsonObject root = readJson(LANG.resolve(file));
        Map<String, String> out = new TreeMap<>();
        for (String key : root.keySet()) {
            out.put(key, root.get(key).getAsString());
        }
        return out;
    }

    private static JsonObject readJson(Path file) {
        try {
            return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new AssertionError("cannot read " + file, e);
        }
    }

    private static List<Path> jsonIn(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
    }

    private static int occurrences(String haystack, String needle) {
        int count = 0;
        int at = 0;
        while ((at = haystack.indexOf(needle, at)) >= 0) {
            count++;
            at += needle.length();
        }
        return count;
    }

    private static void assumePresent() {
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(LANG),
                "lang files are read from disk, which only works in a source checkout");
    }
}

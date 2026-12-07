package dev.utf28.corpunk.datagen;

import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.util.JsonText;
import net.minecraft.data.CachedOutput;
import net.minecraft.data.PackOutput;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

import static dev.utf28.corpunk.util.JsonText.NL;
import static dev.utf28.corpunk.util.JsonText.entry;
import static dev.utf28.corpunk.util.JsonText.indent;
import static dev.utf28.corpunk.util.JsonText.ints;
import static dev.utf28.corpunk.util.JsonText.numbers;
import static dev.utf28.corpunk.util.JsonText.objectInline;
import static dev.utf28.corpunk.util.JsonText.string;
import static dev.utf28.corpunk.util.JsonText.strings;

/**
 * Emits {@code data/corpunk/anatomy/**}. The specs are built in {@link BuiltInAnatomies} because a limb
 * list is read by both the game and {@link CorpunkLangProvider}, which would otherwise be able to name a
 * limb no spec declares.
 *
 * <p>The output means the same thing the hand-written files did and is not byte-for-byte the same text:
 * set-valued fields are sorted, a field holding the reader's default is left out, and
 * {@code voxels_per_block} is dropped because ADR-0002 fixes it. Reproducibility is what the generator buys
 * - {@code runData} twice leaves the tree untouched - and a paired limb that disagrees with its twin is the
 * mistake it prevents, which is why {@code /corpunk identify} results do not move with this change.
 * Field order follows {@code AnatomyJson} ({@code FIELDS}, {@code PART_FIELDS}) rather than alphabetical
 * order, because a data file is read top to bottom by a person, and "what is this" comes before
 * "what can it do".
 */
final class CorpunkAnatomyProvider extends CorpunkDataProvider {

    CorpunkAnatomyProvider(PackOutput output) {
        super(output);
    }

    @Override
    public CompletableFuture<?> run(CachedOutput cache) {
        Map<Path, String> out = files();
        for (AnatomySpec spec : BuiltInAnatomies.all()) {
            out.put(dataFile("anatomy", namespaceOf(spec.id()), pathOf(spec.id()) + ".json"), json(spec));
        }
        return write(cache, out);
    }

    @Override
    public String getName() {
        return "Corpunk Anatomies";
    }

    /** @return a file whose every field {@code AnatomyJson} knows, in the order it documents them */
    public static String json(AnatomySpec spec) {
        List<String> rows = new ArrayList<>();
        rows.add(entry(1, "\"schema_version\": " + spec.schemaVersion()));
        rows.add(entry(1, "\"id\": " + string(spec.id())));
        rows.add(entry(1, "\"priority\": " + spec.priority()));
        rows.add(entry(1, "\"target\": " + target(spec)));
        if (spec.fallback() != null && !spec.fallback().isBlank()) {
            rows.add(entry(1, "\"fallback\": " + string(spec.fallback())));
        }
        rows.add(entry(1, "\"cavity\": " + cavity(spec)));
        List<String> parts = new ArrayList<>(spec.parts().size());
        for (AnatomySpec.LimbSpec part : spec.parts()) parts.add(json(part));
        rows.add(entry(1, "\"parts\": ") + objectList(2, parts));
        return objectBody(1, rows);
    }

    private static String target(AnatomySpec spec) {
        List<String> rows = new ArrayList<>();
        if (!spec.entityTypes().isEmpty()) {
            rows.add(entry(2, "\"entity_types\": " + strings(spec.entityTypes())));
        }
        if (spec.tag() != null) rows.add(entry(2, "\"tag\": " + string(spec.tag())));
        return objectInline(1, rows);
    }

    /** Omitted entirely when the creature stores nothing, which is what {@code AnatomyJson} defaults to. */
    private static String cavity(AnatomySpec spec) {
        List<String> rows = new ArrayList<>();
        rows.add(entry(2, "\"dims\": " + ints(spec.cavity())));
        if (!spec.cavityConnectors().isEmpty()) {
            rows.add(entry(2, "\"connectors\": " + inline(spec.cavityConnectors())));
        }
        return objectInline(1, rows);
    }

    private static final List<Double> DEFAULT_CENTER = List.of(0.0, 0.0, 0.0);
    private static final List<Double> DEFAULT_RADIUS = List.of(0.2, 0.4, 0.2);
    private static final List<String> DEFAULT_DERIVE = List.of("collision");

    private static String json(AnatomySpec.LimbSpec part) {
        List<String> rows = new ArrayList<>();
        rows.add(entry(3, "\"limb\": " + string(part.limb().asString())));
        rows.add(entry(3, "\"socket\": " + string(part.socket().id())));
        if (part.shapeRef() != null && !part.shapeRef().isBlank()) {
            rows.add(entry(3, "\"shape\": " + shape(part)));
        }
        if (!part.modelVanilla().isEmpty() || part.modelGeckolib() != null) {
            rows.add(entry(3, "\"model\": " + model(part)));
        }
        if (!DEFAULT_CENTER.equals(part.hitCenter()) || !DEFAULT_RADIUS.equals(part.hitRadius())) {
            rows.add(entry(3, "\"hit_box\": " + hitBox(part)));
        }
        if (!part.baseAttributes().isEmpty()) {
            rows.add(entry(3, "\"base_attributes\": " + attributes(part)));
        }
        if (!part.tags().isEmpty()) rows.add(entry(3, "\"tags\": " + strings(part.tags())));
        rows.add(entry(3, "\"roll\": " + roll(part.roll())));
        return objectInline(2, rows);
    }

    /**
     * Only what the reader would not otherwise assume. {@code ref} is why the block exists at all;
     * {@code derive} is written when it is not the default; {@code voxels_per_block} is never written
     * because ADR-0002 fixes it, so a file that repeated it could only ever repeat it wrongly.
     */
    private static String shape(AnatomySpec.LimbSpec part) {
        List<String> rows = new ArrayList<>();
        rows.add(entry(4, "\"ref\": " + string(part.shapeRef())));
        if (!DEFAULT_DERIVE.equals(part.derive())) {
            rows.add(entry(4, "\"derive\": " + inline(part.derive())));
        }
        return objectInline(3, rows);
    }

    private static String model(AnatomySpec.LimbSpec part) {
        List<String> rows = new ArrayList<>();
        if (!part.modelVanilla().isEmpty()) {
            rows.add(entry(4, "\"vanilla\": " + inline(part.modelVanilla())));
        }
        if (part.modelGeckolib() != null) {
            rows.add(entry(4, "\"geckolib\": " + string(part.modelGeckolib())));
        }
        return objectInline(3, rows);
    }

    private static String hitBox(AnatomySpec.LimbSpec part) {
        List<String> rows = new ArrayList<>();
        rows.add(entry(4, "\"center\": " + numbers(part.hitCenter())));
        rows.add(entry(4, "\"radius\": " + numbers(part.hitRadius())));
        return objectInline(3, rows);
    }

    private static String attributes(AnatomySpec.LimbSpec part) {
        Map<String, Double> values = new TreeMap<>();
        for (Map.Entry<String, Double> entry : part.baseAttributes().entrySet()) {
            values.put(entry.getKey(), entry.getValue());
        }
        List<String> rows = new ArrayList<>(values.size());
        for (Map.Entry<String, Double> entry : ordered(values).entrySet()) {
            rows.add(entry(4, string(entry.getKey()) + ": " + entry.getValue()));
        }
        return objectInline(3, rows);
    }

    /**
     * Attribute names in the order the mod registers them, then anything a pack invented. Alphabetical
     * order would shuffle mass next to mana and make a diff harder to read than a stable vocabulary.
     */
    private static Map<String, Double> ordered(Map<String, Double> values) {
        Map<String, Double> out = new LinkedHashMap<>();
        for (String name : BuiltInAnatomies.ATTRIBUTE_ORDER) {
            if (values.containsKey(name)) out.put(name, values.get(name));
        }
        for (Map.Entry<String, Double> entry : values.entrySet()) {
            out.putIfAbsent(entry.getKey(), entry.getValue());
        }
        return out;
    }

    /**
     * A fixed roll prints as {@code {"mode": "fixed"}}. The fields a {@code random} roll needs are written
     * only when they carry something, so an unused block cannot drift out of date with the mode beside it.
     */
    private static String roll(AnatomySpec.RollSpec roll) {
        List<String> rows = new ArrayList<>();
        rows.add(entry(4, "\"mode\": " + string(roll.mode() == null ? "fixed"
                : roll.mode().toLowerCase(Locale.ROOT))));
        if (roll.seedKey() != null && !roll.seedKey().isBlank()) {
            rows.add(entry(4, "\"seed_key\": " + string(roll.seedKey())));
        }
        List<String> bounds = new ArrayList<>();
        for (Map.Entry<String, List<Double>> entry : new TreeMap<>(roll.bounds()).entrySet()) {
            bounds.add(entry(5, string(entry.getKey()) + ": " + numbers(entry.getValue())));
        }
        if (!bounds.isEmpty()) {
            rows.add(entry(4, "\"bounds\": {") + NL + String.join("," + NL, bounds) + NL + indent(4) + "}");
        }
        return objectInline(3, rows);
    }

    private static String objectList(int depth, List<String> items) {
        if (items.isEmpty()) return "[]";
        StringBuilder sb = new StringBuilder();
        sb.append('[').append(NL);
        for (int i = 0; i < items.size(); i++) {
            sb.append(indent(depth)).append(items.get(i));
            sb.append(i + 1 < items.size() ? "," : "").append(NL);
        }
        sb.append(indent(depth - 1)).append(']');
        return sb.toString();
    }

    private static String objectBody(int depth, List<String> rows) {
        return "{" + NL + String.join("," + NL, rows) + NL + indent(depth) + "}" + NL;
    }

    private static String namespaceOf(String id) {
        return id.indexOf(':') < 0 ? "minecraft" : id.substring(0, id.indexOf(':'));
    }

    /**
     * A list in the order it was built. {@code strings()} sorts, which is right for a set and wrong for
     * these: {@code derive} is tried in order, and a part path list reads as a chain.
     */
    private static String inline(List<String> values) {
        List<String> quoted = new ArrayList<>(values.size());
        for (String value : values) quoted.add(string(value));
        return JsonText.inlineRaw(quoted);
    }

    private static String pathOf(String id) {
        return id.indexOf(':') < 0 ? id : id.substring(id.indexOf(':') + 1);
    }
}

package dev.utf28.corpunk.datagen;

import dev.utf28.corpunk.body.ModAttributesBridge;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.anatomy.FallbackFactory;
import dev.utf28.corpunk.core.decay.DecayModel;
import dev.utf28.corpunk.core.limb.LimbDisplay;
import dev.utf28.corpunk.core.limb.LimbGeneration;
import dev.utf28.corpunk.core.limb.LimbId;
import dev.utf28.corpunk.registry.ModAttributes;
import net.minecraft.data.CachedOutput;
import net.minecraft.data.PackOutput;
import dev.utf28.corpunk.util.JsonText;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;

/**
 * Both language files, from one table, in one pass.
 *
 * <p>Hand-written lang files drift in the same three ways every time: a key lands in {@code en_us} and
 * never in {@code zh_cn}, the two files disagree about how many {@code %s} a line takes, and code starts
 * asking for a key nobody added. Writing one row per key in one table makes the first two impossible and
 * the third is caught by {@code LangSyncTest}, which scans the sources for the keys the code spells.
 *
 * <p>The limb, attribute and stage rows are not typed out here - they are read back from
 * {@link BuiltInAnatomies} and {@link DecayModel.Stage}, so growing the body plans means datagen refuses
 * to run until each new part has a Chinese and an English name. That is the point: an untranslated key
 * prints its own name in a tooltip, which looks like a broken mod rather than a missing line.
 */
final class CorpunkLangProvider extends CorpunkDataProvider {

    static final String ZH = "zh_cn";
    static final String EN = "en_us";
    private static final List<String> LOCALES = List.of(ZH, EN);

    /** The lines no data file implies: item names, the two item bodies and the shared tooltip labels. */
    private static final Map<String, String[]> FIXED = fixed();

    /** Path of a {@code corpunk} limb, e.g. {@code left_arm}, to its display name in each language. */
    private static final Map<String, String[]> LIMB_NAMES = limbNames();

    /** Path of a {@code corpunk} attribute, e.g. {@code mass}, to a tooltip line in each language. */
    private static final Map<String, String[]> ATTRIBUTE_NAMES = attributeNames();

    /** Path of a host attribute registered by {@code registry/ModAttributes}, e.g. {@code limb_mass}. */
    private static final Map<String, String[]> HOST_ATTRIBUTE_NAMES = hostAttributeNames();

    CorpunkLangProvider(PackOutput output) {
        super(output);
    }

    @Override
    public String getName() {
        return "CorpunkLang";
    }

    @Override
    public CompletableFuture<?> run(CachedOutput cache) {
        Map<String, String[]> table = build();
        Map<Path, String> out = files();
        for (String locale : LOCALES) {
            out.put(asset("lang", locale + ".json"), render(locale, table));
        }
        return write(cache, out);
    }

    /**
     * Key to {@code {zh, en}}, sorted by key so the file bytes depend on the table and not on hashing.
     */
    static Map<String, String[]> build() {
        Map<String, String[]> table = new TreeMap<>(FIXED);
        for (LimbId limb : namedLimbs()) {
            String key = LimbDisplay.nameKey(limb);
            String[] names = LIMB_NAMES.get(limb.path());
            if (names == null) {
                throw new IllegalStateException("limb " + limb.asString() + " has no display name; add it"
                        + " to CorpunkLangProvider.limbNames in both languages");
            }
            put(table, key, names);
        }
        for (String attribute : namedAttributes()) {
            LimbId id = LimbId.parse(attribute);
            String[] lines = ATTRIBUTE_NAMES.get(id.path());
            if (lines == null) {
                throw new IllegalStateException("attribute " + attribute + " has no tooltip line; add it to"
                        + " CorpunkLangProvider.attributeNames in both languages");
            }
            put(table, LimbDisplay.attributeKey(attribute), lines);
        }
        for (String path : ModAttributes.PATHS) {
            String[] names = HOST_ATTRIBUTE_NAMES.get(path);
            if (names == null) {
                throw new IllegalStateException("host attribute corpunk:" + path + " has no name; add it to"
                        + " CorpunkLangProvider.hostAttributeNames in both languages");
            }
            put(table, ModAttributes.descriptionId(path), names);
        }
        for (DecayModel.Stage stage : DecayModel.Stage.values()) {
            String key = LimbDisplay.STAGE_PREFIX + stage.name().toLowerCase(Locale.ROOT);
            if (!table.containsKey(key)) {
                throw new IllegalStateException("decay stage " + stage + " is not named in the lang table");
            }
        }
        for (LimbGeneration.State state : LimbGeneration.State.values()) {
            String key = LimbDisplay.identificationKey(state);
            if (!table.containsKey(key)) {
                throw new IllegalStateException("identification state " + state
                        + " is not named in the lang table");
            }
        }
        return table;
    }

    private static void put(Map<String, String[]> table, String key, String[] both) {
        if (both.length != 2) {
            throw new IllegalStateException(key + " needs a Chinese and an English row");
        }
        if (count(both[0], "%s") != count(both[1], "%s")) {
            throw new IllegalStateException(key + " disagrees about its argument count: "
                    + both[0] + " / " + both[1]);
        }
        table.put(key, both);
    }

    /** Every limb a player could ever hold: the authored specs plus each procedural body plan. */
    static Set<LimbId> namedLimbs() {
        Set<LimbId> limbs = new TreeSet<>();
        for (AnatomySpec spec : BuiltInAnatomies.all()) {
            for (AnatomySpec.LimbSpec part : spec.parts()) limbs.add(part.limb());
        }
        for (FallbackFactory.Box box : List.of(FallbackFactory.Box.of(0.6, 1.9, 0.6),
                FallbackFactory.Box.of(1.6, 1.4, 1.6), FallbackFactory.Box.of(1.6, 0.4, 1.6))) {
            AnatomySpec procedural = FallbackFactory.procedural("corpunk:probe", box, 16);
            for (AnatomySpec.LimbSpec part : procedural.parts()) limbs.add(part.limb());
        }
        return limbs;
    }

    /**
     * Attribute ids a tooltip can name: every key the shipped bodies roll, plus every key the grafting
     * bridge knows about. The second half matters because {@code corpunk:grip} is a bridge row with no
     * shipped anatomy emitting it yet, and an unnamed attribute row prints its own key.
     */
    static Set<String> namedAttributes() {
        Set<String> attributes = new TreeSet<>(ModAttributesBridge.KEYS);
        for (AnatomySpec spec : BuiltInAnatomies.all()) {
            for (AnatomySpec.LimbSpec part : spec.parts()) attributes.addAll(part.baseAttributes().keySet());
        }
        for (FallbackFactory.Box box : List.of(FallbackFactory.Box.of(0.6, 1.9, 0.6),
                FallbackFactory.Box.of(1.6, 1.4, 1.6), FallbackFactory.Box.of(1.6, 0.4, 1.6))) {
            for (AnatomySpec.LimbSpec part
                    : FallbackFactory.procedural("corpunk:probe", box, 16).parts()) {
                attributes.addAll(part.baseAttributes().keySet());
            }
        }
        return attributes;
    }

    private static String render(String locale, Map<String, String[]> table) {
        int column = LOCALES.indexOf(locale);
        List<String> entries = new ArrayList<>(table.size());
        for (Map.Entry<String, String[]> line : table.entrySet()) {
            entries.add(JsonText.entry(1, JsonText.string(line.getKey()) + ": "
                    + JsonText.string(line.getValue()[column])));
        }
        return "{\n" + String.join(",\n", entries) + "\n}\n";
    }

    private static int count(String haystack, String needle) {
        int at = 0;
        int found = 0;
        while ((at = haystack.indexOf(needle, at)) >= 0) {
            found++;
            at += needle.length();
        }
        return found;
    }

    private static Map<String, String[]> fixed() {
        Map<String, String[]> out = new LinkedHashMap<>();
        out.put("itemGroup.corpunk", row("尸体改造", "Corpunk"));
        out.put("item.corpunk.specimen_bag", row("标本袋", "Specimen Bag"));
        out.put("container.corpunk.specimen_bag", row("标本袋 · 待处理堆", "Specimen Bag - Loose Pile"));
        out.put("item.corpunk.specimen_bag.grid", row("内腔 %sx%sx%s", "Cavity %sx%sx%s"));
        out.put("item.corpunk.specimen_bag.contents", row("已拼装 %s 件 · 待处理 %s 件", "%s placed - %s unplaced"));
        out.put("item.corpunk.specimen_bag.corrupt", row("无法读取的体积数据", "Unreadable volume data"));
        out.put("item.corpunk.limb", row("空标本", "Empty Specimen"));
        out.put(LimbDisplay.NAME_PREFIX + "empty", row("这件物品上还没有肢体数据", "This item carries no limb yet"));
        out.put(LimbDisplay.NAME_PREFIX + "corrupt",
                row("肢体数据损坏，无法解读", "Limb data is corrupt and cannot be read"));
        out.put(LimbDisplay.TOOLTIP_PREFIX + "origin", row("来源：%s", "From: %s"));
        out.put(LimbDisplay.TOOLTIP_PREFIX + "vitality", row("活力 %s %s", "Vitality %s %s"));
        out.put(LimbDisplay.TOOLTIP_PREFIX + "quality", row("品质 %s", "Quality %s"));
        out.put(LimbDisplay.TOOLTIP_PREFIX + "shape", row("形状：%s", "Shape: %s"));
        out.put(LimbDisplay.STAGE_PREFIX + "fresh", row("新鲜", "Fresh"));
        out.put(LimbDisplay.STAGE_PREFIX + "wilting", row("萎缩", "Wilting"));
        out.put(LimbDisplay.STAGE_PREFIX + "spoiled", row("腐败", "Spoiled"));
        out.put(LimbDisplay.STAGE_PREFIX + "desiccated", row("干尸化", "Desiccated"));
        out.put(LimbDisplay.IDENTIFICATION_PREFIX + "unidentified", row("未鉴定", "Unidentified"));
        out.put(LimbDisplay.IDENTIFICATION_PREFIX + "level_1", row("已鉴定 · 一级", "Identified - Level 1"));
        out.put(LimbDisplay.IDENTIFICATION_PREFIX + "level_2", row("已鉴定 · 二级", "Identified - Level 2"));
        out.put("corpunk.command.identify.needs_limb", row("主手里必须是肢体", "Hold a limb in your main hand"));
        out.put("corpunk.command.identify.unreadable",
                row("这件肢体读不出来，无法鉴定", "This limb cannot be read, so it cannot be identified"));
        out.put("corpunk.command.identify.unknown_shape",
                row("找不到这条肢体的预设形状，无法鉴定", "No preset shape for this limb, so it cannot be identified"));
        out.put("corpunk.command.identify.refused",
                row("这一步现在做不了：二级鉴定必须建立在一级之上，且每条肢体只鉴定一次",
                        "Not from here: level 2 needs a level-1 pass, and a limb is only identified once"));
        out.put("corpunk.command.identify.done", row("%s 已鉴定为 %s", "%s identified as %s"));
        return out;
    }

    private static Map<String, String[]> limbNames() {
        Map<String, String[]> out = new LinkedHashMap<>();
        out.put("head", row("头颅", "Head"));
        out.put("torso", row("躯干", "Torso"));
        out.put("torso_gaunt", row("干瘪躯干", "Gaunt Torso"));
        out.put("left_arm", row("左臂", "Left Arm"));
        out.put("right_arm", row("右臂", "Right Arm"));
        out.put("left_leg", row("左腿", "Left Leg"));
        out.put("right_leg", row("右腿", "Right Leg"));
        out.put("front_left_leg", row("左前腿", "Front Left Leg"));
        out.put("front_right_leg", row("右前腿", "Front Right Leg"));
        out.put("back_left_leg", row("左后腿", "Hind Left Leg"));
        out.put("back_right_leg", row("右后腿", "Hind Right Leg"));
        return out;
    }

    private static Map<String, String[]> attributeNames() {
        Map<String, String[]> out = new LinkedHashMap<>();
        out.put("mass", row("质量 %s", "Mass %s"));
        out.put("grip", row("握力 %s", "Grip %s"));
        out.put("nerve_density", row("神经密度 %s", "Nerve density %s"));
        out.put("vessel_caliber", row("血管口径 %s", "Vessel caliber %s"));
        out.put("mana_conduit", row("魔力导通 %s", "Mana conduit %s"));
        return out;
    }

    /**
     * Names for the host attributes {@code registry/ModAttributes} registers. A {@code RangedAttribute}
     * prints its description id wherever vanilla shows an attribute, so an unnamed one shows the player a
     * dotted key - and the only guard against adding an attribute without a name is this table refusing to
     * build.
     */
    private static Map<String, String[]> hostAttributeNames() {
        Map<String, String[]> out = new LinkedHashMap<>();
        out.put("limb_mass", row("肢体负荷", "Limb Load"));
        out.put("grip_strength", row("握力", "Grip Strength"));
        out.put("nerve_conductivity", row("神经传导", "Nerve Conductivity"));
        out.put("mana_conduit", row("魔力导通", "Mana Conduit"));
        return out;
    }

    private static String[] row(String zh, String en) {
        return new String[]{zh, en};
    }
}

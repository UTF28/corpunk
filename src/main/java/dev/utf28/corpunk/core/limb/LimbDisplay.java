package dev.utf28.corpunk.core.limb;

import dev.utf28.corpunk.core.decay.DecayModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What a limb is called and what its tooltip says - decided without touching Minecraft, so the same
 * strings are assertable in a plain JVM run and identical on both sides of the wire.
 *
 * <p>A tooltip line is a lang key plus pre-formatted arguments ({@link Line}) rather than a finished
 * sentence, because the sentence belongs to the resource pack: "来源：僵尸" and "From: Zombie" put the
 * words in different orders, and a code-built string can only ever be one language.
 *
 * <p>Numbers go through {@link Locale#ROOT} on purpose. A Chinese or German client would otherwise
 * print "3,1" in a tooltip the player compares against a datapack that says "3.1", and the comparison
 * is exactly what limb shopping is.
 */
public final class LimbDisplay {

    /** {@code item.corpunk.limb.left_arm}; foreign namespaces get {@code ...limb.<ns>.<path>}. */
    public static final String NAME_PREFIX = "item.corpunk.limb.";
    public static final String ATTRIBUTE_PREFIX = "corpunk.attribute.";
    public static final String STAGE_PREFIX = "corpunk.stage.";
    public static final String IDENTIFICATION_PREFIX = "corpunk.identification.";
    public static final String TOOLTIP_PREFIX = "corpunk.tooltip.";

    public static final String CORPUNK_NAMESPACE = "corpunk";

    /** Ten cells: wide enough to read a 5% difference, narrow enough to fit a tooltip line. */
    public static final int BAR_CELLS = 10;

    /** Squares rather than block-drawing glyphs: both are in the font every pack ships. */
    private static final String FILLED = "■";
    private static final String EMPTY = "□";

    /** Grade thresholds for the item's rarity colour, against {@link #grade(LimbInstance)}. */
    private static final double RANK_UNCOMMON = 8.0;
    private static final double RANK_RARE = 16.0;
    private static final double RANK_EPIC = 26.0;

    private LimbDisplay() {
    }

    /** One tooltip line: a lang key and the already-formatted values it interpolates. */
    public record Line(String key, List<String> args) {

        static Line of(String key, String... args) {
            return new Line(key, List.of(args));
        }
    }

    /**
     * The lang key for one limb. Corpunk's own limbs are named by path ({@code left_arm} is unique in
     * the mod), while a compat limb keeps its namespace in the key so two packs cannot both claim
     * {@code ...limb.arm_left} with different meanings.
     */
    public static String nameKey(LimbId id) {
        return CORPUNK_NAMESPACE.equals(id.namespace()) ? NAME_PREFIX + id.path()
                : NAME_PREFIX + id.namespace() + "." + id.path();
    }

    /**
     * What to print when no resource pack translates {@link #nameKey(LimbId)}. The raw id is a poor
     * name but a useful one: a compat limb nobody localised reads {@code othermod:chrome_arm} instead
     * of {@code item.corpunk.limb.othermod.chrome_arm}.
     */
    public static String nameFallback(LimbId id) {
        return id.asString();
    }

    public static String attributeKey(String attributeId) {
        LimbId id = LimbId.parse(attributeId);
        return CORPUNK_NAMESPACE.equals(id.namespace()) ? ATTRIBUTE_PREFIX + id.path()
                : ATTRIBUTE_PREFIX + id.namespace() + "." + id.path();
    }

    public static String stageKey(double vitality) {
        return STAGE_PREFIX + DecayModel.stageOf(vitality).name().toLowerCase(Locale.ROOT);
    }

    /** {@code corpunk.identification.unidentified} / {@code .level_1} / {@code .level_2}. */
    public static String identificationKey(LimbGeneration.State state) {
        return IDENTIFICATION_PREFIX + state.name().toLowerCase(Locale.ROOT);
    }

    /** Filled cells track {@code vitality} to the nearest 10%; NaN reads as dead rather than crashing. */
    public static String bar(double vitality) {
        int filled = (int) Math.round(clamp01(vitality) * BAR_CELLS);
        StringBuilder out = new StringBuilder(BAR_CELLS * FILLED.length());
        for (int i = 0; i < BAR_CELLS; i++) {
            out.append(i < filled ? FILLED : EMPTY);
        }
        return out.toString();
    }

    public static String percent(double vitality) {
        return Long.toString(Math.round(clamp01(vitality) * 100)) + "%";
    }

    /** Two decimals, trailing zeros trimmed: "14", "3.1", "0.42". Never "3,1". */
    public static String number(double value) {
        if (!Double.isFinite(value)) return "0";
        String raw = String.format(Locale.ROOT, "%.2f", value);
        int end = raw.length();
        while (raw.charAt(end - 1) == '0') end--;
        if (raw.charAt(end - 1) == '.') end--;
        String out = raw.substring(0, end);
        return "-0".equals(out) ? "0" : out;
    }

    /**
     * Tooltip body, in reading order: where it came from, how alive it is, how far it has been identified,
     * what it is worth, and which volume it will occupy. Lines a player cannot act on are left out - a limb
     * with no origin is forged by a command, and saying "unknown" twice adds nothing.
     *
     * <p>The identification line sits above the attributes on purpose: on an unidentified limb those numbers
     * are the anatomy's public base values, and a player comparing them with a neighbour's has to know that
     * before reading them, not after.
     */
    public static List<Line> tooltip(LimbInstance limb) {
        if (limb == null) return List.of();
        List<Line> out = new ArrayList<>();
        Origin origin = limb.origin();
        if (origin != null && origin.entityType() != null && !origin.entityType().isBlank()
                && !"unknown".equals(origin.entityType())) {
            out.add(Line.of(TOOLTIP_PREFIX + "origin", origin.entityType()));
        }
        double vitality = limb.vitality();
        out.add(Line.of(TOOLTIP_PREFIX + "vitality", bar(vitality), percent(vitality)));
        out.add(Line.of(stageKey(vitality)));
        out.add(Line.of(identificationKey(limb.generation().state())));
        for (Map.Entry<String, Double> entry : limb.attributes().asMap().entrySet()) {
            out.add(Line.of(attributeKey(entry.getKey()), number(entry.getValue())));
        }
        out.add(Line.of(TOOLTIP_PREFIX + "quality", number(limb.quality())));
        out.add(Line.of(TOOLTIP_PREFIX + "shape", limb.shapeId()));
        return List.copyOf(out);
    }

    /**
     * The limb's intrinsic grade: its positive attribute sum, with freshness deliberately excluded.
     * Rarity is the colour of the name, and a colour is a bad carrier for a number that is already
     * printed a line below - so the bar and stage line say how dead the meat is, and this says how
     * good a limb it would have been on the day it was harvested.
     */
    public static double grade(LimbInstance limb) {
        if (limb == null) return 0.0;
        double sum = 0.0;
        for (Double v : limb.attributes().asMap().values()) sum += Math.max(0.0, v);
        return sum;
    }

    /**
     * 0..3, matching {@code Rarity.COMMON/UNCOMMON/RARE/EPIC}. Spoiled meat never shines: rank is
     * capped once the limb is past its first stage, because a purple name on a desiccated arm reads
     * as a bug to every player who sees one - and because the cap is the only thing that makes the
     * stage visible in the inventory grid, where the tooltip lines are not.
     */
    public static int rarityRank(LimbInstance limb) {
        if (limb == null) return 0;
        double quality = grade(limb);
        int rank = quality >= RANK_EPIC ? 3 : quality >= RANK_RARE ? 2 : quality >= RANK_UNCOMMON ? 1 : 0;
        DecayModel.Stage stage = DecayModel.stageOf(limb.vitality());
        if (stage == DecayModel.Stage.SPOILED) rank = Math.min(rank, 1);
        if (stage == DecayModel.Stage.DESICCATED) rank = 0;
        return rank;
    }

    private static double clamp01(double v) {
        if (!Double.isFinite(v)) return 0.0;
        return Math.max(0.0, Math.min(1.0, v));
    }
}

package dev.utf28.corpunk.core.limb;

import dev.utf28.corpunk.core.volume.LimbModification;
import dev.utf28.corpunk.core.volume.Precision;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The tooltip's content is a pure function of the limb, which is the only reason two clients can be
 * trusted to show the same numbers for the same corpse. What the lines <em>say</em> is the resource
 * pack's business; what they <em>are</em>, in what order, and with which formatted arguments, is here.
 */
class LimbDisplayTest {

    private static final LimbId ARM = LimbId.parse("corpunk:left_arm");

    @Test
    void limbNamesAreLangKeysWithTheRawIdAsFallback() {
        assertEquals("item.corpunk.limb.left_arm", LimbDisplay.nameKey(ARM));
        // A compat limb keeps its namespace so two packs cannot both own "arm_left".
        assertEquals("item.corpunk.limb.othermod.chrome_arm",
                LimbDisplay.nameKey(LimbId.parse("othermod:chrome_arm")));
        assertEquals("corpunk:left_arm", LimbDisplay.nameFallback(ARM));
    }

    @Test
    void attributeAndStageKeysFollowTheSameTwoPrefixes() {
        assertEquals("corpunk.attribute.mass", LimbDisplay.attributeKey("corpunk:mass"));
        assertEquals("corpunk.attribute.minecraft.arrow_damage",
                LimbDisplay.attributeKey("minecraft:arrow_damage"));
        assertEquals("corpunk.stage.fresh", LimbDisplay.stageKey(0.9));
        assertEquals("corpunk.stage.wilting", LimbDisplay.stageKey(0.5));
        assertEquals("corpunk.stage.spoiled", LimbDisplay.stageKey(0.2));
        assertEquals("corpunk.stage.desiccated", LimbDisplay.stageKey(0.05));
    }

    @Test
    void theBarIsTenCellsWideAndRoundsToTheNearestTenth() {
        assertEquals(10, filled(LimbDisplay.bar(1.0)));
        assertEquals(0, filled(LimbDisplay.bar(0.0)));
        // 0.75 x 10 = 7.5 cells, and a bar that rounds down would disagree with the 75% printed beside it.
        assertEquals(8, filled(LimbDisplay.bar(0.75)));
        assertEquals(0, filled(LimbDisplay.bar(Double.NaN)));
        assertEquals(10, filled(LimbDisplay.bar(4.0)));
        for (double v : new double[]{0.0, 0.33, 0.5, 0.75, 1.0}) {
            assertEquals(LimbDisplay.BAR_CELLS, LimbDisplay.bar(v).length(), "bar width for " + v);
        }
    }

    /** "3,10" in a tooltip is the classic locale bug: the datapack says 3.1 and the player compares them. */
    @Test
    void numbersNeverCarryACommaOrTrailingZeros() {
        assertEquals("3.1", LimbDisplay.number(3.1));
        assertEquals("14", LimbDisplay.number(14.0));
        assertEquals("0.42", LimbDisplay.number(0.42));
        assertEquals("-1.25", LimbDisplay.number(-1.25));
        assertEquals("0", LimbDisplay.number(-0.001));
        assertEquals("0", LimbDisplay.number(Double.NaN));
        assertEquals("0", LimbDisplay.number(Double.POSITIVE_INFINITY));
        assertEquals("42%", LimbDisplay.percent(0.42));
        assertEquals("0%", LimbDisplay.percent(Double.NaN));
    }

    @Test
    void tooltipReadsFromWhereItCameToWhatItIsWorth() {
        LimbInstance limb = new LimbInstance(UUID.nameUUIDFromBytes("arm".getBytes()), ARM,
                "corpunk:arm_left", LimbAttributes.of(Map.of("corpunk:mass", 3.4,
                        "corpunk:nerve_density", 0.42, "corpunk:vessel_caliber", 0.3,
                        "corpunk:mana_conduit", 0.0)),
                0.9, new Origin("minecraft:zombie", UUID.nameUUIDFromBytes("corpse".getBytes()),
                        "minecraft:overworld", 100L), 100L, Set.of("corpunk:flesh"));

        List<LimbDisplay.Line> lines = LimbDisplay.tooltip(limb);
        assertEquals(List.of("corpunk.tooltip.origin", "corpunk.tooltip.vitality", "corpunk.stage.fresh",
                "corpunk.identification.unidentified",
                "corpunk.attribute.mana_conduit", "corpunk.attribute.mass",
                "corpunk.attribute.nerve_density", "corpunk.attribute.vessel_caliber",
                "corpunk.tooltip.quality", "corpunk.tooltip.shape"),
                lines.stream().map(LimbDisplay.Line::key).toList());

        assertEquals(List.of("minecraft:zombie"), argsOf(lines, "corpunk.tooltip.origin"));
        assertEquals(List.of(LimbDisplay.bar(0.9), LimbDisplay.percent(0.9)),
                argsOf(lines, "corpunk.tooltip.vitality"));
        assertEquals(List.of(), argsOf(lines, "corpunk.stage.fresh"));
        assertEquals(List.of("3.4"), argsOf(lines, "corpunk.attribute.mass"));
        assertEquals(List.of("corpunk:arm_left"), argsOf(lines, "corpunk.tooltip.shape"));
    }

    /**
     * The state line sits above the attributes because on an unidentified limb those numbers are the
     * anatomy's public base values - a player comparing two arms has to know that before reading them.
     */
    @Test
    void theIdentificationStateIsNamedForEveryTier() {
        assertEquals("corpunk.identification.unidentified",
                LimbDisplay.identificationKey(LimbGeneration.State.UNIDENTIFIED));
        assertEquals("corpunk.identification.level_1",
                LimbDisplay.identificationKey(LimbGeneration.State.LEVEL_1));
        assertEquals("corpunk.identification.level_2",
                LimbDisplay.identificationKey(LimbGeneration.State.LEVEL_2));

        LimbInstance identified = limb(1.0, 14.0).withGeneration(LimbGeneration.level1(
                List.of(new LimbModification(LimbModification.Kind.CUT, Precision.CUBE, new int[]{3}, 7L)),
                UUID.nameUUIDFromBytes("snapshot".getBytes())));
        assertEquals("corpunk.identification.level_1", LimbDisplay.tooltip(identified).get(2).key(),
                "a limb with no origin line puts the state after vitality and stage");
    }

    private static List<String> argsOf(List<LimbDisplay.Line> lines, String key) {
        for (LimbDisplay.Line line : lines) {
            if (line.key().equals(key)) return line.args();
        }
        throw new AssertionError("no tooltip line for " + key);
    }

    /** A forged limb has no corpse to name, and "From: unknown" would be the only useless line. */
    @Test
    void aLimbWithUnknownProvenanceSkipsTheOriginLine() {
        List<LimbDisplay.Line> lines = LimbDisplay.tooltip(limb(1.0, 3.4));
        assertEquals("corpunk.tooltip.vitality", lines.get(0).key());
    }

    @Test
    void qualityIsAttributeSumTimesVitality() {
        LimbInstance fresh = limb(1.0, 14.0);
        assertEquals(14.0 + 0.95 + 0.55, fresh.quality(), 1e-9);
        assertEquals((14.0 + 0.95 + 0.55) * 0.5, limb(0.5, 14.0).quality(), 1e-9);
    }

    @Test
    void spoiledMeatDoesNotShine() {
        assertEquals(LimbDisplay.grade(limb(1.0, 30.0)), LimbDisplay.grade(limb(0.2, 30.0)), 1e-9,
                "the grade is what the limb was worth the day it was harvested, so rotting cannot move it");
        assertTrue(LimbDisplay.rarityRank(limb(1.0, 14.0)) > LimbDisplay.rarityRank(limb(1.0, 2.0)),
                "a torso should out-rank a finger at equal freshness");
        assertEquals(3, LimbDisplay.rarityRank(limb(1.0, 30.0)));
        assertEquals(0, LimbDisplay.rarityRank(limb(0.05, 30.0)), "desiccated meat is never epic");
        assertEquals(1, LimbDisplay.rarityRank(limb(0.2, 30.0)), "spoiled meat is capped at uncommon");
        assertEquals(0, LimbDisplay.rarityRank(limb(1.0, 0.5)));
    }

    private static int filled(String bar) {
        int count = 0;
        for (int i = 0; i < bar.length(); i++) {
            if (bar.charAt(i) == '■') count++;
        }
        return count;
    }

    private static LimbInstance limb(double vitality, double mass) {
        return new LimbInstance(UUID.nameUUIDFromBytes(("limb" + mass + vitality).getBytes()), ARM,
                "corpunk:arm_left", LimbAttributes.of(Map.of("corpunk:mass", mass,
                        "corpunk:nerve_density", 0.95, "corpunk:vessel_caliber", 0.55)),
                vitality, Origin.unknown(), 0L, Set.of());
    }
}

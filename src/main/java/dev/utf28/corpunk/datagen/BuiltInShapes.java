package dev.utf28.corpunk.datagen;

import dev.utf28.corpunk.core.volume.BusKind;
import dev.utf28.corpunk.core.volume.ConnectorCell;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.PinKind;
import dev.utf28.corpunk.core.volume.ShapeParser;
import dev.utf28.corpunk.core.volume.Voxel;

import java.util.List;
import java.util.Set;

/**
 * The limb shapes the mod ships, described once instead of twice.
 *
 * <p>The authored {@code arm_left.json} and {@code arm_right.json} differed in exactly four places - the
 * id, the connector suffix, the vanilla part name, and every pin flipped to its mate - which is the kind
 * of pair that gets out of sync as soon as someone edits one file. Here the left arm is the definition and
 * the right one is derived from it, so a pin cannot be left un-mirrored.
 */
public final class BuiltInShapes {

    /** The outer slices: a wrist-width column at the bottom, a shoulder-width slab at the top. */
    private static final List<String> ARM_SIDE =
            List.of("#.#", "###", "#.#", "#.#", ".#.", ".#.", ".#.");

    /** The middle slice, whose {@code C} cells are where the three connectors sit. */
    private static final List<String> ARM_CORE =
            List.of("#C#", "###", "###", "###", "#C#", "###", "#C#");

    private static final String GAUGE = "corpunk:standard-8";
    private static final Set<String> ARM_TAGS = Set.of("corpunk:arm_bus");

    private BuiltInShapes() {
    }

    /** The middle slice of a hand: one {@code C} cell, which is where both wrist connectors sit. */
    private static final List<String> HAND_SIDE = List.of(".#.", "###", "###");

    private static final List<String> HAND_CORE = List.of(".C.", "###", ".##");

    /**
     * The chest slice (z = 0) of the baseline torso: the vanilla 8x12x4 px body at 1/8 block per voxel,
     * so four cells wide, six tall and two deep. The {@code C} is the aorta, which leaves through the
     * bottom of the belly rather than through the spine.
     */
    private static final List<String> TORSO_FRONT =
            List.of("####", "####", "####", "####", "####", "##C#");

    /**
     * The spine slice (z = 1). Three pins sit in the top row - the two shoulders and, between them, the
     * neck - and one at the bottom for the spine, which is why the back is not simply the front mirrored.
     */
    private static final List<String> TORSO_BACK =
            List.of("CC#C", "####", "####", "####", "####", "#C##");

    /**
     * The chest slice of the gaunt variant: a collarbone notch, a hole where the left lung was, and a
     * belly with nothing in it. Deliberately asymmetric - an even silhouette reads the same from either
     * side, so a player cannot tell whether the part was installed backwards.
     */
    private static final List<String> TORSO_GAUNT_FRONT =
            List.of(".###", "####", "####", "#.##", "#..#", "#.C#");

    private static final Set<String> TORSO_TAGS = Set.of("corpunk:torso_bus");

    public static List<LimbShape> all() {
        return List.of(arm(true), arm(false), hand(true), hand(false), torso(), torsoGaunt());
    }

    /**
     * The torso a zombie is buried with, and the first limb PR2 installs: {@code 4x6x2} cells, one piece,
     * with the neck pin as its anchor so a later edit knows which way is up without reading a model.
     */
    public static LimbShape torso() {
        return torso("corpunk:torso", TORSO_FRONT);
    }

    /**
     * The husk's torso, and the asymmetric test piece the surgery milestone installs to prove a visible
     * change: the same pins on the same cells, so it fits every socket the baseline does.
     */
    public static LimbShape torsoGaunt() {
        return torso("corpunk:torso_gaunt", TORSO_GAUNT_FRONT);
    }

    private static LimbShape torso(String id, List<String> front) {
        return LimbShape.of(id, ShapeParser.fromLayers(List.of(front, TORSO_BACK)), new Voxel(1, 5, 1),
                List.of(
                        new ConnectorCell("neck", new Voxel(1, 5, 1), new Voxel(0, 1, 0),
                                BusKind.NERVE, PinKind.NEUTRAL, GAUGE, 2, TORSO_TAGS),
                        new ConnectorCell("shoulder_l", new Voxel(0, 5, 1), new Voxel(-1, 0, 0),
                                BusKind.NERVE, PinKind.FEMALE, GAUGE, 2, TORSO_TAGS),
                        new ConnectorCell("shoulder_r", new Voxel(3, 5, 1), new Voxel(1, 0, 0),
                                BusKind.NERVE, PinKind.MALE, GAUGE, 2, TORSO_TAGS),
                        new ConnectorCell("spine", new Voxel(1, 0, 1), new Voxel(0, -1, 0),
                                BusKind.STRUCTURE, PinKind.NEUTRAL, GAUGE, 1, TORSO_TAGS),
                        new ConnectorCell("aorta", new Voxel(2, 0, 0), new Voxel(0, -1, 0),
                                BusKind.VESSEL, PinKind.NEUTRAL, GAUGE, 4, TORSO_TAGS)),
                8, Set.of());
    }

    /**
     * The hand LimDN authored for the observation pass, now on the same footing as the arms: authored once,
     * mirrored by code. {@code forbidden_orientations} is carried over verbatim - the two orientations that
     * put the palm through the forearm are a fact about the geometry, not about which side it is on.
     */
    public static LimbShape hand(boolean left) {
        String side = left ? "l" : "r";
        PinKind outer = left ? PinKind.FEMALE : PinKind.MALE;
        List<List<String>> layers = List.of(HAND_SIDE, HAND_CORE);
        return LimbShape.of("corpunk:hand_" + (left ? "left" : "right"),
                ShapeParser.fromLayers(layers), new Voxel(1, 2, 1), List.of(
                        new ConnectorCell("wrist_" + side, new Voxel(1, 2, 1), new Voxel(0, 1, 0),
                                BusKind.STRUCTURE, outer, GAUGE, 1, ARM_TAGS),
                        new ConnectorCell("hand_" + side + "_nerve", new Voxel(1, 2, 1), new Voxel(0, 1, 0),
                                BusKind.NERVE, outer, GAUGE, 2, ARM_TAGS)),
                8, Set.of(3, 7));
    }

    /**
     * @param left which side this copy is; the geometry is shared, only the connector pins are mirrored
     */
    public static LimbShape arm(boolean left) {
        String side = left ? "l" : "r";
        PinKind outer = left ? PinKind.MALE : PinKind.FEMALE;
        PinKind inner = outer.other();
        List<List<String>> layers = List.of(ARM_SIDE, ARM_CORE, ARM_SIDE);
        return LimbShape.of("corpunk:arm_" + (left ? "left" : "right"),
                ShapeParser.fromLayers(layers), new Voxel(1, 6, 1), List.of(
                        new ConnectorCell("shoulder_" + side, new Voxel(1, 6, 1), new Voxel(0, 1, 0),
                                BusKind.NERVE, outer, GAUGE, 2, ARM_TAGS),
                        new ConnectorCell("elbow_" + side, new Voxel(1, 2, 1), new Voxel(0, -1, 0),
                                BusKind.STRUCTURE, inner, GAUGE, 1, ARM_TAGS),
                        new ConnectorCell("brachial_" + side, new Voxel(1, 0, 1), new Voxel(0, -1, 0),
                                BusKind.VESSEL, outer, GAUGE, 4, ARM_TAGS)));
    }
}

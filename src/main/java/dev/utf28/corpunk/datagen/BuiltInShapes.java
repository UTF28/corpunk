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

    public static List<LimbShape> all() {
        return List.of(arm(true), arm(false), hand(true), hand(false));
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

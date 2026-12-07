package dev.utf28.corpunk.core.anatomy;

import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbId;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The last rung of the ladder: a mob no datapack described still has meat on it, and a harvest that
 * returns nothing is indistinguishable from a bug. So this never returns an empty spec.
 *
 * <p>Everything is derived from the collision box, the one number the server already knows about a
 * foreign entity type. The box is cut into bands along Y and each band becomes a limb whose hit box is
 * the band, so the parts tile the body without gaps - which is what {@code LimbHitMapper} needs to
 * answer "what did I just hit" for an entity nobody authored.
 *
 * <p>The fractions were tuned against {@code data/corpunk/anatomy/corpunk/generic_humanoid.json} on
 * purpose: at the player's own 0.6x1.9x0.6 box a procedural biped reproduces the authored hit boxes and
 * masses, so a mob yields the same limbs whether it is described by a pack or guessed from its AABB.
 *
 * <p>Deterministic by construction - no random, no clock, no registry access. Two servers that agree on
 * the entity type must agree on the spec, because limb shape digests end up in saved NBT.
 */
public final class FallbackFactory {

    /** Id prefix for generated specs, so a dump can never be mistaken for a file on disk. */
    public static final String ID_PREFIX = "corpunk:procedural/";

    /** The authored humanoid's box, which every derived mass is scaled from. */
    public static final double REFERENCE_WIDTH = 0.6;
    public static final double REFERENCE_HEIGHT = 1.9;
    public static final double REFERENCE_DEPTH = 0.6;

    public static final String PLAN_BIPED = "biped";
    public static final String PLAN_QUADRUPED = "quadruped";
    public static final String PLAN_BLOB = "blob";

    private static final double TALL_ENOUGH_TO_STAND = 1.2;
    /**
     * A cow is 0.9 wide and 1.4 tall, so the ratio that separates "stands up" from "stands on four"
     * has to clear 1.56; a player is 3.17 and an iron golem 1.93. Anything between them gets legs,
     * which is the safer guess: four named legs can still be harvested, two missing arms cannot.
     */
    private static final double SLENDER_ENOUGH_TO_STAND = 1.8;
    private static final double TOO_SHORT_FOR_LEGS = 0.5;

    /** A collision box in blocks; Minecraft boxes are square in X/Z, so depth is usually width. */
    public record Box(double width, double height, double depth) {

        public static Box of(double width, double height, double depth) {
            return new Box(atLeast(width), atLeast(height), atLeast(depth));
        }

        /** Zero-sized entity dimensions exist; a band with a zero radius can never be hit. */
        private static double atLeast(double v) {
            return Double.isFinite(v) && v > 0.05 ? v : 0.05;
        }

        public double envelope() {
            return width * height * depth;
        }

        /**
         * How much heavier this body is than the authored one. Volume rather than height: a cow is not
         * tall, but it is solid, and its legs have to carry it.
         */
        public double massScale() {
            return envelope() / (REFERENCE_WIDTH * REFERENCE_HEIGHT * REFERENCE_DEPTH);
        }

        public int voxels(double blocks, int maxEdge) {
            return Math.max(1, Math.min((int) Math.round(blocks * AnatomySpec.VOXELS_PER_BLOCK),
                    Math.max(1, maxEdge)));
        }
    }

    private FallbackFactory() {
    }

    /** Which body plan a box implies. A wrong guess is harmless: every plan yields a usable body. */
    public static String planFor(Box box) {
        double girth = Math.max(box.width(), box.depth());
        if (box.height() >= TALL_ENOUGH_TO_STAND && box.height() / girth >= SLENDER_ENOUGH_TO_STAND) {
            return PLAN_BIPED;
        }
        return box.height() >= TOO_SHORT_FOR_LEGS ? PLAN_QUADRUPED : PLAN_BLOB;
    }

    /**
     * @param entityTypeId e.g. {@code minecraft:cow}; only used to name the spec in a dump
     * @param maxEdge      the configured grid limit, applied to the derived cavity
     */
    public static AnatomySpec procedural(String entityTypeId, Box box, int maxEdge) {
        String plan = planFor(box);
        List<AnatomySpec.LimbSpec> parts = switch (plan) {
            case PLAN_QUADRUPED -> quadruped(box);
            case PLAN_BLOB -> blob(box);
            default -> biped(box);
        };
        Band torso = torsoBand(plan);
        List<Integer> dims = List.of(box.voxels(torso.rx() * 2 * box.width(), maxEdge),
                box.voxels(torso.ry() * 2 * box.height(), maxEdge),
                box.voxels(torso.rz() * 2 * box.depth(), maxEdge));
        return new AnatomySpec(AnatomySpec.CURRENT_SCHEMA, idFor(entityTypeId, plan), Integer.MAX_VALUE,
                Set.of(), null, "", dims, List.of("torso_core"), parts);
    }

    /** A generated id stays traceable to the entity it describes. */
    public static String idFor(String entityTypeId, String plan) {
        if (entityTypeId == null || entityTypeId.isBlank()) return ID_PREFIX + "unknown/" + plan;
        return ID_PREFIX + entityTypeId.trim().toLowerCase(Locale.ROOT).replace(':', '/');
    }

    /**
     * Head 0.80-1.00, torso 0.40-0.80, legs 0.00-0.40, arms beside the torso. Nothing here is rounded to
     * a voxel: hit boxes are continuous, and {@code ShapeBaker} is what produces cells.
     */
    private static List<AnatomySpec.LimbSpec> biped(Box b) {
        List<AnatomySpec.LimbSpec> out = new ArrayList<>();
        out.add(part(b, BodySocket.HEAD, "corpunk:head", new Band(0, 0.90, 0, 0.33, 0.10, 0.33), 2.4, 0.95, 0.55));
        out.add(part(b, BodySocket.TORSO, "corpunk:torso", new Band(0, 0.60, 0, 0.50, 0.20, 0.33), 14.0, 0.60, 0.90));
        out.add(part(b, BodySocket.ARM_L, "corpunk:left_arm", new Band(-0.52, 0.62, 0, 0.27, 0.21, 0.27),
                3.1, 0.42, 0.30));
        out.add(part(b, BodySocket.ARM_R, "corpunk:right_arm", new Band(0.52, 0.62, 0, 0.27, 0.21, 0.27),
                3.1, 0.42, 0.30));
        out.add(part(b, BodySocket.LEG_L, "corpunk:left_leg", new Band(-0.20, 0.20, 0, 0.27, 0.20, 0.27),
                4.6, 0.50, 0.40));
        out.add(part(b, BodySocket.LEG_R, "corpunk:right_leg", new Band(0.20, 0.20, 0, 0.27, 0.20, 0.27),
                4.6, 0.50, 0.40));
        return out;
    }

    /**
     * Four legs, head at the front. Local <b>+Z is the direction the entity faces</b>, the same
     * convention {@code LimbHitMapper} rotates world hit points into. The front pair is named legs
     * rather than arms because a cow's do not hold anything, and an item called "front left leg" is
     * worth more to a player than one called "left arm" that came off a cow.
     */
    private static List<AnatomySpec.LimbSpec> quadruped(Box b) {
        List<AnatomySpec.LimbSpec> out = new ArrayList<>();
        out.add(part(b, BodySocket.HEAD, "corpunk:head", new Band(0, 0.72, 0.30, 0.34, 0.28, 0.20), 3.0, 0.90, 0.55));
        out.add(part(b, BodySocket.TORSO, "corpunk:torso", new Band(0, 0.55, 0, 0.48, 0.24, 0.42), 12.0, 0.55, 0.90));
        out.add(part(b, BodySocket.of("leg_fl"), "corpunk:front_left_leg",
                new Band(-0.34, 0.16, 0.30, 0.16, 0.16, 0.16), 2.8, 0.50, 0.40));
        out.add(part(b, BodySocket.of("leg_fr"), "corpunk:front_right_leg",
                new Band(0.34, 0.16, 0.30, 0.16, 0.16, 0.16), 2.8, 0.50, 0.40));
        out.add(part(b, BodySocket.of("leg_bl"), "corpunk:back_left_leg",
                new Band(-0.34, 0.16, -0.30, 0.16, 0.16, 0.16), 3.2, 0.50, 0.40));
        out.add(part(b, BodySocket.of("leg_br"), "corpunk:back_right_leg",
                new Band(0.34, 0.16, -0.30, 0.16, 0.16, 0.16), 3.2, 0.50, 0.40));
        return out;
    }

    /** Slimes and chickens: a body with a face and nothing to detach. */
    private static List<AnatomySpec.LimbSpec> blob(Box b) {
        List<AnatomySpec.LimbSpec> out = new ArrayList<>();
        out.add(part(b, BodySocket.HEAD, "corpunk:head", new Band(0, 0.75, 0.20, 0.40, 0.25, 0.40), 1.2, 0.90, 0.40));
        out.add(part(b, BodySocket.TORSO, "corpunk:torso", new Band(0, 0.25, 0, 0.48, 0.25, 0.48), 4.0, 0.45, 0.70));
        return out;
    }

    private static Band torsoBand(String plan) {
        return switch (plan) {
            case PLAN_QUADRUPED -> new Band(0, 0.55, 0, 0.48, 0.24, 0.42);
            case PLAN_BLOB -> new Band(0, 0.25, 0, 0.48, 0.25, 0.48);
            default -> new Band(0, 0.60, 0, 0.50, 0.20, 0.33);
        };
    }

    /**
     * Limb geometry as fractions of the collision box, so a 3-block giant comes out proportional instead
     * of a stretched player. Centres are signed: {@code x < 0} is the entity's own left.
     *
     * @param x centre as a fraction of width, z centre as a fraction of depth
     * @param y centre as a fraction of height
     */
    private record Band(double x, double y, double z, double rx, double ry, double rz) {
    }

    /**
     * @param authoredMass the {@code generic_humanoid} figure for this role, before the body is scaled
     */
    private static AnatomySpec.LimbSpec part(Box b, BodySocket socket, String limb, Band band,
                                            double authoredMass, double nerve, double vessel) {
        String path = limb.substring(limb.indexOf(':') + 1);
        List<Double> centre = List.of(round(band.x() * b.width()), round(band.y() * b.height()),
                round(band.z() * b.depth()));
        List<Double> radius = List.of(keep(band.rx() * b.width()), keep(band.ry() * b.height()),
                keep(band.rz() * b.depth()));
        double mass = Math.max(0.2, round(authoredMass * b.massScale()));
        return new AnatomySpec.LimbSpec(LimbId.parse(limb), socket, "", List.of("collision"),
                AnatomySpec.VOXELS_PER_BLOCK, List.of(), null, centre, radius,
                Map.of("corpunk:mass", mass, "corpunk:nerve_density", nerve,
                        "corpunk:vessel_caliber", vessel, "corpunk:mana_conduit", 0.0),
                Set.of("corpunk:limb", "corpunk:flesh", "corpunk:" + path), AnatomySpec.RollSpec.fixed());
    }

    /** Two decimals: enough to place a hit box, few enough that a dump stays readable. */
    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static double keep(double v) {
        return Math.max(0.05, round(v));
    }
}

package dev.utf28.corpunk.datagen;

import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbId;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The body plans the mod ships, as data in code rather than as JSON text in the repository.
 *
 * <p>Two things make a generator worth it here. The paired limbs are mirrors: an arm's hit box is the other
 * arm's with the sign of {@code x} flipped, and writing both halves by hand is how a zombie ends up with a
 * left arm heavier than its right. And the attribute rows repeat, so each limb is described once and the
 * generated JSON stays a build artifact that {@code runData} can prove reproducible.
 *
 * <p>The numbers are the ones the hand-written files carried into B2 and B3, deliberately unchanged: a
 * datagen commit that also retunes hit boxes would move {@code /corpunk identify} results in the same diff.
 */
public final class BuiltInAnatomies {

    public static final String MASS = "corpunk:mass";
    public static final String NERVE = "corpunk:nerve_density";
    public static final String VESSEL = "corpunk:vessel_caliber";
    public static final String MANA = "corpunk:mana_conduit";

    /** The order attributes are printed in, so a rerun does not reshuffle a committed file. */
    static final List<String> ATTRIBUTE_ORDER = List.of(MASS, NERVE, VESSEL, MANA);

    private static final String LIMB_TAG = "corpunk:limb";
    private static final String FLESH_TAG = "corpunk:flesh";
    private static final String UNDEAD_TAG = "corpunk:undead";

    private BuiltInAnatomies() {
    }

    /** {@code comparePriority} is ascending, so the specific spec is listed first and the general one last. */
    public static List<AnatomySpec> all() {
        List<AnatomySpec> out = new ArrayList<>(3);
        out.add(husk());
        out.add(zombie());
        out.add(genericHumanoid());
        return out;
    }

    /** What a villager, a player or any other upright humanoid is made of. */
    public static AnatomySpec genericHumanoid() {
        List<AnatomySpec.LimbSpec> parts = new ArrayList<>();
        parts.add(Part.of("head", BodySocket.HEAD)
                .vanilla("root.head", "root.hat")
                .hit(0.0, 1.7, 0.0, 0.2, 0.2, 0.2)
                .stats(2.4, 0.95, 0.55, 0.35)
                .tags("corpunk:sensitive")
                .build());
        parts.add(Part.of("torso", BodySocket.TORSO)
                .vanilla("root.body")
                .hit(0.0, 1.0, 0.0, 0.3, 0.45, 0.2)
                .stats(14.0, 0.6, 0.9, 0.2)
                .tags("corpunk:core")
                .build());
        parts.addAll(mirror(Part.of("left_arm", BodySocket.ARM_L)
                .vanilla("root.left_arm")
                .hit(-0.31, 1.28, 0.0, 0.16, 0.36, 0.16)
                .stats(3.1, 0.42, 0.3, 0.05)
                .tags("corpunk:arm")
                .build()));
        parts.addAll(mirror(Part.of("left_leg", BodySocket.LEG_L)
                .vanilla("root.left_leg")
                .hit(-0.12, 0.38, 0.0, 0.16, 0.38, 0.16)
                .stats(4.6, 0.5, 0.4, 0.05)
                .tags("corpunk:leg")
                .build()));
        return new AnatomySpec(AnatomySpec.CURRENT_SCHEMA, "corpunk:generic_humanoid", 100, Set.of(),
                "#corpunk:humanoid", "", List.of(4, 7, 3), List.of("torso_core"), parts);
    }

    /** Undead share the humanoid frame with different meat: denser arms, more mana, and a rolled skull. */
    public static AnatomySpec zombie() {
        List<AnatomySpec.LimbSpec> parts = new ArrayList<>();
        parts.add(Part.of("left_arm", BodySocket.ARM_L)
                .vanilla("root.left_arm")
                .gecko("left_arm")
                .shape("corpunk:arm_left")
                .hit(-0.31, 1.28, 0.0, 0.16, 0.36, 0.16)
                .stats(3.4, 0.31, 0.18, 0.22)
                .tags("corpunk:arm")
                .undead()
                .build());
        parts.add(Part.of("right_arm", BodySocket.ARM_R)
                .vanilla("root.right_arm")
                .gecko("right_arm")
                .shape("corpunk:arm_right")
                .hit(0.31, 1.28, 0.0, 0.16, 0.36, 0.16)
                .stats(3.4, 0.31, 0.18, 0.22)
                .tags("corpunk:arm")
                .undead()
                .build());
        // No authored hit box, so the ellipsoid the loader defaults to, written down instead of implied.
        parts.add(Part.of("head", BodySocket.HEAD)
                .vanilla("root.head", "root.hat")
                .gecko("head")
                .stats(2.4, 0.88, 0.4, 0.6)
                .tags("corpunk:sensitive")
                .undead()
                .roll(new AnatomySpec.RollSpec("fixed", "corpunk:undead_skull",
                        Map.of(MANA, List.of(0.4, 0.9))))
                .build());
        // The first limb a player harvests and installs, so it is the one with a baked shape: a torso
        // drawn from the collision ellipsoid would not show which way round it was installed.
        parts.add(Part.of("torso", BodySocket.TORSO)
                .vanilla("root.body")
                .gecko("body")
                .shape("corpunk:torso")
                .hit(0.0, 1.0, 0.0, 0.3, 0.45, 0.2)
                .stats(12.8, 0.45, 0.62, 0.35)
                .tags("corpunk:core")
                .undead()
                .build());
        return new AnatomySpec(AnatomySpec.CURRENT_SCHEMA, "corpunk:zombie", 10,
                new TreeSet<>(List.of("minecraft:zombie", "minecraft:husk", "minecraft:zombie_villager")),
                "#corpunk:undead_humanoid", "corpunk:generic_humanoid", List.of(5, 8, 4),
                List.of("torso_core"), parts);
    }

    /**
     * A husk is a zombie that dried out, so it declares one part and inherits the rest: the cavity, the
     * arms, the head and the legs all come from {@code corpunk:zombie}. Its torso is a limb of its own
     * rather than the zombie's with different numbers, because a second {@code shape.ref} for
     * {@code corpunk:torso} would leave the preset table - which is keyed by limb id - unable to say which
     * geometry an unidentified torso starts from.
     */
    public static AnatomySpec husk() {
        List<AnatomySpec.LimbSpec> parts = new ArrayList<>();
        parts.add(Part.of("torso_gaunt", BodySocket.TORSO)
                .vanilla("root.body")
                .gecko("body")
                .shape("corpunk:torso_gaunt")
                .hit(0.0, 1.0, 0.0, 0.3, 0.45, 0.2)
                .stats(9.6, 0.3, 0.4, 0.5)
                .tags("corpunk:core")
                .undead()
                .build());
        return new AnatomySpec(AnatomySpec.CURRENT_SCHEMA, "corpunk:husk", 5,
                new TreeSet<>(List.of("minecraft:husk")), null, "corpunk:zombie", List.of(0, 0, 0),
                List.of("torso_core"), parts);
    }

    /**
     * The right-hand twin of a left-side part: the same half-extents, the same numbers, and the centre
     * mirrored across the body's midline. Feeding it a part already on the right would double the flip.
     */
    private static List<AnatomySpec.LimbSpec> mirror(AnatomySpec.LimbSpec left) {
        String path = left.limb().path();
        if (!path.startsWith("left_")) {
            throw new IllegalArgumentException("mirror() expects a left_* limb, got " + path);
        }
        List<String> vanilla = new ArrayList<>(left.modelVanilla().size());
        for (String part : left.modelVanilla()) vanilla.add(part.replace(".left_", ".right_"));
        Set<String> tags = new TreeSet<>();
        for (String tag : left.tags()) tags.add(tag.replace("left_", "right_"));
        String shapeRef = left.shapeRef() == null ? "" : left.shapeRef().replace("left", "right");
        String gecko = left.modelGeckolib() == null ? null : left.modelGeckolib().replace("left_", "right_");
        List<Double> center = List.of(-left.hitCenter().get(0), left.hitCenter().get(1),
                left.hitCenter().get(2));
        AnatomySpec.LimbSpec right = new AnatomySpec.LimbSpec(
                LimbId.parse("corpunk:" + path.replace("left_", "right_")), mirrorSocket(left.socket()),
                shapeRef, new ArrayList<>(left.derive()), left.voxelsPerBlock(), vanilla, gecko, center,
                left.hitRadius(), left.baseAttributes(), tags, left.roll());
        return List.of(left, right);
    }

    private static BodySocket mirrorSocket(BodySocket socket) {
        return switch (socket.id()) {
            case "arm_l" -> BodySocket.ARM_R;
            case "arm_r" -> BodySocket.ARM_L;
            case "leg_l" -> BodySocket.LEG_R;
            case "leg_r" -> BodySocket.LEG_L;
            case "hand_l" -> BodySocket.HAND_R;
            case "hand_r" -> BodySocket.HAND_L;
            case "foot_l" -> BodySocket.FOOT_R;
            case "foot_r" -> BodySocket.FOOT_L;
            default -> throw new IllegalArgumentException("socket " + socket.id() + " has no twin");
        };
    }

    /**
     * Fluent shim over {@link AnatomySpec.LimbSpec} so a body reads as a table. The record stays immutable;
     * this object only lives while one part is being described.
     */
    private static final class Part {

        private final String path;
        private final BodySocket socket;
        private final Set<String> tags = new TreeSet<>(Set.of(LIMB_TAG, FLESH_TAG));
        private List<String> vanilla = List.of();
        private String gecko;
        private String shapeRef = "";
        private List<String> derive = List.of("collision");
        private List<Double> center = List.of(0.0, 0.0, 0.0);
        private List<Double> radius = List.of(0.2, 0.4, 0.2);
        private Map<String, Double> attributes = Map.of();
        private AnatomySpec.RollSpec roll = AnatomySpec.RollSpec.fixed();

        private Part(String path, BodySocket socket) {
            this.path = path;
            this.socket = socket;
        }

        static Part of(String path, BodySocket socket) {
            return new Part(path, socket);
        }

        Part vanilla(String... partPaths) {
            this.vanilla = List.of(partPaths);
            return this;
        }

        Part gecko(String bone) {
            this.gecko = bone;
            return this;
        }

        /** A part with a baked shape reads its geometry from the shape table, not from the hit ellipsoid. */
        Part shape(String ref) {
            this.shapeRef = ref;
            this.derive = List.of("collision", "render_model");
            return this;
        }

        Part hit(double cx, double cy, double cz, double rx, double ry, double rz) {
            this.center = List.of(cx, cy, cz);
            this.radius = List.of(rx, ry, rz);
            return this;
        }

        Part stats(double mass, double nerve, double vessel, double mana) {
            Map<String, Double> out = new LinkedHashMap<>();
            out.put(MASS, mass);
            out.put(NERVE, nerve);
            out.put(VESSEL, vessel);
            out.put(MANA, mana);
            this.attributes = out;
            return this;
        }

        Part tags(String... extra) {
            this.tags.addAll(List.of(extra));
            return this;
        }

        Part undead() {
            this.tags.add(UNDEAD_TAG);
            return this;
        }

        Part roll(AnatomySpec.RollSpec roll) {
            this.roll = roll;
            return this;
        }

        AnatomySpec.LimbSpec build() {
            return new AnatomySpec.LimbSpec(LimbId.parse("corpunk:" + path), socket, shapeRef, derive,
                    AnatomySpec.VOXELS_PER_BLOCK, vanilla, gecko, center, radius, attributes, tags, roll);
        }
    }
}

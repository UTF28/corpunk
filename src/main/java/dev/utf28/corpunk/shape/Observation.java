package dev.utf28.corpunk.shape;

import dev.utf28.corpunk.core.shape.ShapeBakeMath;
import dev.utf28.corpunk.core.volume.Voxel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What a model <em>is</em>, as observed: bones, their cubes in root space, and the geometric
 * relations that can be derived from that alone. Nothing in here names a body part.
 *
 * <p>That is the whole point. Third-party models are a moving target — bone names differ per
 * author, and some of them ship obfuscated — so names are treated as identity, never as evidence.
 * Pairing, clustering and the staleness digests below are computed from geometry only, which means
 * they keep working on a model nobody has seen before, and a rename cannot silently change an
 * answer.
 */
public record Observation(String entityType, String modelClass, Backend backend, PoseSource poseSource,
                          List<BoneSample> bones) {

    /** How the cubes were reached. {@link #NONE} is a real answer, not an exception. */
    public enum Backend {
        /** {@code HierarchicalModel.root()} walked with {@code ModelPart.visit} — bone paths included. */
        HIERARCHICAL,
        /**
         * {@code ModelPart} fields of a flat {@code EntityModel}, scanned at every visibility and up
         * the whole class hierarchy — the quadruped family hides its bones in {@code protected}
         * fields. Field names are a weak hint only.
         */
        FLAT_MODEL_FIELDS,
        /** No renderer, no model, or no accessible root: fall back to collision. */
        NONE
    }

    /**
     * Which pose the cubes were sampled at. {@link #INITIAL_POSE} is the authored rest pose and is
     * the only one whose geometry is stable across frames; {@link #LIVE_POSE} means the model never
     * recorded an initial pose, so {@code resetPose()} would have collapsed every bone onto the
     * origin and the animated pose was the honest choice.
     */
    public enum PoseSource {
        INITIAL_POSE,
        LIVE_POSE,
        NOT_SAMPLED
    }

    /**
     * Pitch used for pairing arithmetic. Eight to the block, because vanilla models are authored in
     * 1/16-block units and four-to-the-block cannot represent a 1/16 slab at all: {@code GoatModel}'s
     * horns are one model unit apart in the rest pose, which at pitch 1/4 rasterised to two cells on
     * one side and one on the other, capping their IoU at 0.5 and losing the pair. At 1/8 both horns
     * land on the same four cells. Nothing bakes at this pitch — it only compares.
     */
    public static final int PAIRING_VOXELS_PER_BLOCK = 8;

    /** IoU at which two bones are called a mirrored pair. Below this, they are not — no fuzzy middle ground. */
    public static final float MIRROR_IOU_MIN = 0.75F;

    /**
     * The band below {@link #MIRROR_IOU_MIN} that is still reported, as {@link #nearMirrorPairs()}
     * rather than as a pair. A sloppy third-party model whose "left" and "right" are off by a voxel
     * should show up as a near miss a human can read, not as silence indistinguishable from a
     * genuinely unilateral bone.
     */
    public static final float NEAR_MIRROR_IOU_MIN = 0.5F;

    /** Gap, in blocks, that still counts as "these two bones touch". */
    public static final float CONTACT_EPS = 0.015625F;

    /**
     * How much two bones may already share <em>without</em> mirroring and still count as a left/right
     * pair. Above this they are an overlay — {@code PlayerModel}'s {@code hat} sits exactly on
     * {@code head}, and reporting that as a mirror would make every humanoid look like it has two
     * extra of whatever the armour layer covers.
     */
    public static final float OVERLAY_IOU_MAX = 0.5F;

    public Observation {
        List<BoneSample> sorted = new ArrayList<>(bones);
        sorted.sort(Comparator.comparing(BoneSample::path));
        bones = List.copyOf(sorted);
    }

    /** A bone pair whose geometry is a mirror image of each other across {@code x = 0}. */
    public record MirrorPair(String a, String b, float iou) {
    }

    /** A bone pair that shares space, i.e. a candidate joint. */
    public record ContactPair(String a, String b, float overlap) {
    }

    public int cubeCount() {
        int n = 0;
        for (BoneSample b : bones) n += b.cubeCount();
        return n;
    }

    /** Union of every solid cube. {@code null} for an observation with no geometry. */
    public BoneBox bounds() {
        List<BoneBox> all = new ArrayList<>();
        for (BoneSample b : bones) all.addAll(b.solidBoxes());
        if (all.isEmpty()) return null;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (BoneBox x : all) {
            minX = Math.min(minX, x.minX());
            minY = Math.min(minY, x.minY());
            minZ = Math.min(minZ, x.minZ());
            maxX = Math.max(maxX, x.maxX());
            maxY = Math.max(maxY, x.maxY());
            maxZ = Math.max(maxZ, x.maxZ());
        }
        return new BoneBox("", -1, minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * Geometry-only digest. A mod that renames {@code left_arm} to {@code armL} keeps this value, so
     * a spec written against the old name is not "stale" — only real shape drift is.
     */
    public String geometryDigest() {
        List<String> keys = new ArrayList<>();
        for (BoneSample b : bones) {
            for (BoneBox x : b.solidBoxes()) keys.add(x.geometryKey());
        }
        return fnv1a64(keys);
    }

    /** Digest that <em>does</em> include bone paths: catches a restructured hierarchy. */
    public String pathDigest() {
        List<String> keys = new ArrayList<>();
        for (BoneSample b : bones) {
            for (BoneBox x : b.solidBoxes()) keys.add(b.path() + "@" + x.geometryKey());
        }
        return fnv1a64(keys);
    }

    private static String fnv1a64(List<String> sortedKeys) {
        List<String> keys = new ArrayList<>(sortedKeys);
        java.util.Collections.sort(keys);
        StringBuilder sb = new StringBuilder(keys.size() * 24);
        for (String k : keys) sb.append(k).append(';');
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < sb.length(); i++) {
            h ^= sb.charAt(i);
            h *= 0x100000001b3L;
        }
        // Locale.ROOT for the same reason LimbShape.digest() uses it: digits are not ASCII everywhere.
        return String.format(Locale.ROOT, "%016x", h);
    }

    /** Cells this bone occupies, mirrored across the sagittal plane. */
    private static Set<Voxel> occupied(BoneSample sample, boolean mirror) {
        Set<Voxel> out = new TreeSet<>();
        for (BoneBox b : sample.solidBoxes()) {
            BoneBox x = mirror ? b.mirroredX() : b;
            double[][] pair = x.asBlockPair();
            Set<Voxel> cells = ShapeBakeMath.voxelizeBox(pair[0], pair[1], PAIRING_VOXELS_PER_BLOCK);
            if (cells.isEmpty()) {
                // Centre-in-box is honest for chunky bones, but a chicken wing 1/16 block thick can
                // fall entirely between two cell centres. An empty set reads as "this bone is
                // nowhere", which would silently cancel a real left/right pair.
                out.add(centreCell(pair[0], pair[1], PAIRING_VOXELS_PER_BLOCK));
                continue;
            }
            out.addAll(cells);
        }
        return out;
    }

    /** The single cell holding the middle of a box, so thin geometry still lands somewhere. */
    private static Voxel centreCell(double[] min, double[] max, int voxelsPerBlock) {
        return new Voxel(
                (int) Math.floor((min[0] + max[0]) / 2.0 * voxelsPerBlock),
                (int) Math.floor((min[1] + max[1]) / 2.0 * voxelsPerBlock),
                (int) Math.floor((min[2] + max[2]) / 2.0 * voxelsPerBlock));
    }

    /**
     * Bones that are mirror images of each other. The count of legs, arms or eyes falls out of this
     * without naming anything, and it works on a model nobody has catalogued.
     */
    public List<MirrorPair> mirrorPairs() {
        List<MirrorPair> out = new ArrayList<>();
        for (MirrorPair p : mirrorScores()) {
            if (p.iou() >= MIRROR_IOU_MIN) out.add(p);
        }
        return out;
    }

    /**
     * Pairs that look bilateral but fall short of {@link #MIRROR_IOU_MIN}. Not a pair, not nothing:
     * the difference between "this model has one horn" and "my pairing rule cannot see this horn"
     * is only recoverable if the near miss is reported somewhere.
     */
    public List<MirrorPair> nearMirrorPairs() {
        List<MirrorPair> out = new ArrayList<>();
        for (MirrorPair p : mirrorScores()) {
            if (p.iou() < MIRROR_IOU_MIN) out.add(p);
        }
        return out;
    }

    /** Every candidate pair, scored, above the reporting floor, with overlays already removed. */
    private List<MirrorPair> mirrorScores() {
        Map<String, Set<Voxel>> seen = new TreeMap<>();
        for (BoneSample b : bones) seen.put(b.path(), occupied(b, false));
        List<MirrorPair> out = new ArrayList<>();
        List<String> paths = new ArrayList<>(seen.keySet());
        for (int i = 0; i < paths.size(); i++) {
            for (int j = i + 1; j < paths.size(); j++) {
                BoneSample a = bone(paths.get(i));
                BoneSample b = bone(paths.get(j));
                if (a == null || b == null) continue;
                Set<Voxel> rawA = seen.get(paths.get(i));
                Set<Voxel> rawB = seen.get(paths.get(j));
                if (iou(rawA, rawB) > OVERLAY_IOU_MAX) continue;
                float score = iou(occupied(a, true), rawB);
                if (score >= NEAR_MIRROR_IOU_MIN) out.add(new MirrorPair(paths.get(i), paths.get(j), score));
            }
        }
        out.sort(Comparator.comparing(MirrorPair::a).thenComparing(MirrorPair::b));
        return out;
    }

    /** Bones that touch, with the shared volume. Empty overlap means the pair is not a joint. */
    public List<ContactPair> contactPairs() {
        List<ContactPair> out = new ArrayList<>();
        for (int i = 0; i < bones.size(); i++) {
            for (int j = i + 1; j < bones.size(); j++) {
                BoneSample a = bones.get(i);
                BoneSample b = bones.get(j);
                float overlap = 0.0F;
                for (BoneBox x : a.solidBoxes()) {
                    for (BoneBox y : b.solidBoxes()) overlap += x.overlapWith(y, CONTACT_EPS);
                }
                if (overlap > 0.0F) out.add(new ContactPair(a.path(), b.path(), overlap));
            }
        }
        out.sort(Comparator.comparing(ContactPair::a).thenComparing(ContactPair::b));
        return out;
    }

    /**
     * Connected components of the contact graph. A quadruped's body arrives as one cluster per
     * attached group, and a model whose bones are all disjoint arrives as one cluster per bone —
     * both are facts about the model, not failures.
     *
     * <p>A bone with no cubes of its own is not a component. Hinge nodes like {@code FrogModel}'s
     * {@code left_hand} carry geometry for their children but no meat, and counting each of them as
     * a loose piece would report a frog as six disconnected lumps instead of one.
     */
    public List<List<String>> clusters() {
        Map<String, List<String>> adjacency = new TreeMap<>();
        for (BoneSample b : bones) {
            if (!b.solidBoxes().isEmpty()) adjacency.put(b.path(), new ArrayList<>());
        }
        for (ContactPair c : contactPairs()) {
            adjacency.get(c.a()).add(c.b());
            adjacency.get(c.b()).add(c.a());
        }
        Set<String> pool = new LinkedHashSet<>(adjacency.keySet());
        List<List<String>> out = new ArrayList<>();
        for (String start : new ArrayList<>(pool)) {
            if (!pool.remove(start)) continue;
            List<String> component = new ArrayList<>();
            List<String> stack = new ArrayList<>();
            stack.add(start);
            component.add(start);
            while (!stack.isEmpty()) {
                String current = stack.remove(stack.size() - 1);
                for (String next : adjacency.getOrDefault(current, List.of())) {
                    if (pool.remove(next)) {
                        component.add(next);
                        stack.add(next);
                    }
                }
            }
            component.sort(Comparator.naturalOrder());
            out.add(List.copyOf(component));
        }
        out.sort(Comparator.comparing((List<String> l) -> l.get(0)));
        return out;
    }

    public BoneSample bone(String path) {
        for (BoneSample b : bones) {
            if (b.path().equals(path)) return b;
        }
        return null;
    }

    private static float iou(Set<Voxel> a, Set<Voxel> b) {
        if (a.isEmpty() || b.isEmpty()) return 0.0F;
        int intersection = 0;
        for (Voxel v : a) {
            if (b.contains(v)) intersection++;
        }
        int union = a.size() + b.size() - intersection;
        return union == 0 ? 0.0F : (float) intersection / union;
    }

    /**
     * Raw dump, for {@code /corpunk probe}. Every number here is measured, not summarised: the
     * convention questions (which way is down, which side is left) are settled by reading this
     * against a known model instead of by trusting a tutorial.
     */
    public String describe(int voxelsPerBlock) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("entity_type=").append(entityType).append('\n');
        sb.append("model_class=").append(modelClass).append('\n');
        sb.append("backend=").append(backend).append(" pose_source=").append(poseSource).append('\n');
        sb.append("bones=").append(bones.size()).append(" cubes=").append(cubeCount()).append('\n');
        sb.append("geometry_digest=").append(geometryDigest()).append('\n');
        sb.append("path_digest=").append(pathDigest()).append('\n');
        BoneBox box = bounds();
        if (box != null) {
            sb.append(String.format(Locale.ROOT, "bounds=[%.4f,%.4f,%.4f -> %.4f,%.4f,%.4f] size=%.4f x %.4f x %.4f blocks",
                    box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ(),
                    box.width(), box.height(), box.depth()));
            sb.append(String.format(Locale.ROOT, "  (at vpb=%d that is %d x %d x %d cells)%n",
                    voxelsPerBlock,
                    Math.round(box.width() * voxelsPerBlock),
                    Math.round(box.height() * voxelsPerBlock),
                    Math.round(box.depth() * voxelsPerBlock)));
        } else {
            sb.append("bounds=none\n");
        }
        for (BoneSample b : bones) {
            BoneBox bb = b.bounds();
            sb.append("  ").append(b.path());
            if (b.hidden()) sb.append(" [hidden]");
            if (bb == null) {
                sb.append(String.format(Locale.ROOT, "  cubes=%d  no solid geometry%n", b.cubeCount()));
                continue;
            }
            sb.append(String.format(Locale.ROOT,
                    "  cubes=%d  min=[%.4f,%.4f,%.4f] max=[%.4f,%.4f,%.4f]  size=[%.4f,%.4f,%.4f]  vol=%.6f%n",
                    b.cubeCount(), bb.minX(), bb.minY(), bb.minZ(), bb.maxX(), bb.maxY(), bb.maxZ(),
                    bb.width(), bb.height(), bb.depth(), b.volume()));
            for (BoneBox x : b.boxes()) {
                sb.append(String.format(Locale.ROOT, "      cube %d [%.4f,%.4f,%.4f -> %.4f,%.4f,%.4f]%n",
                        x.cubeIndex(), x.minX(), x.minY(), x.minZ(), x.maxX(), x.maxY(), x.maxZ()));
            }
        }
        List<MirrorPair> mirrors = mirrorPairs();
        sb.append("mirror_pairs=").append(mirrors.size()).append('\n');
        for (MirrorPair m : mirrors) {
            sb.append(String.format(Locale.ROOT, "  %s <-> %s iou=%.3f%n", m.a(), m.b(), m.iou()));
        }
        List<MirrorPair> near = nearMirrorPairs();
        sb.append("near_mirror_pairs=").append(near.size()).append('\n');
        for (MirrorPair m : near) {
            sb.append(String.format(Locale.ROOT, "  %s <-> %s iou=%.3f  (below %.2f, reported as a near miss)%n",
                    m.a(), m.b(), m.iou(), MIRROR_IOU_MIN));
        }
        List<ContactPair> contacts = contactPairs();
        sb.append("contacts=").append(contacts.size()).append('\n');
        for (ContactPair c : contacts) {
            sb.append(String.format(Locale.ROOT, "  %s -- %s overlap=%.6f%n", c.a(), c.b(), c.overlap()));
        }
        List<List<String>> clusterList = clusters();
        sb.append("clusters=").append(clusterList.size()).append('\n');
        for (List<String> c : clusterList) {
            sb.append("  ").append(String.join(" ", c)).append('\n');
        }
        return sb.toString();
    }

    public static Observation empty(String entityType, String modelClass, Backend backend) {
        return new Observation(entityType, modelClass, backend, PoseSource.NOT_SAMPLED, List.of());
    }
}

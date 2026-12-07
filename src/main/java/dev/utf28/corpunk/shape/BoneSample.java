package dev.utf28.corpunk.shape;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Everything one bone contributes: its cubes, in root space, plus the two flags that say whether
 * the renderer would actually draw them.
 *
 * <p>{@code path} is the accumulated bone path from {@code ModelPart.visit}, joined with {@code /}
 * (that separator is vanilla's, not ours — {@code PartPath} in the anatomy JSON uses dots). It is an
 * identity for grouping and nothing more: no code here reads it for meaning.
 */
public record BoneSample(String path, List<BoneBox> boxes, boolean visible, boolean skipDraw) {

    public BoneSample {
        List<BoneBox> sorted = new ArrayList<>(boxes);
        sorted.sort(Comparator.comparingInt(BoneBox::cubeIndex).thenComparing(BoneBox::geometryKey));
        boxes = List.copyOf(sorted);
    }

    public static BoneSample of(String path, List<BoneBox> boxes, boolean visible, boolean skipDraw) {
        return new BoneSample(path, boxes, visible, skipDraw);
    }

    public int cubeCount() {
        return boxes.size();
    }

    /** True when the renderer would emit no pixels for this bone this frame. */
    public boolean hidden() {
        return !visible || skipDraw;
    }

    /** Union of this bone's cubes; {@code null} when the bone has no geometry at all. */
    public BoneBox bounds() {
        List<BoneBox> solid = solidBoxes();
        if (solid.isEmpty()) return null;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (BoneBox b : solid) {
            minX = Math.min(minX, b.minX());
            minY = Math.min(minY, b.minY());
            minZ = Math.min(minZ, b.minZ());
            maxX = Math.max(maxX, b.maxX());
            maxY = Math.max(maxY, b.maxY());
            maxZ = Math.max(maxZ, b.maxZ());
        }
        return new BoneBox(path, -1, minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** Cubes with non-zero extent; a zero-thickness cube carries no volume and must not skew an IoU. */
    public List<BoneBox> solidBoxes() {
        List<BoneBox> out = new ArrayList<>(boxes.size());
        for (BoneBox b : boxes) {
            if (!b.isEmpty()) out.add(b);
        }
        return out;
    }

    /** Sum of cube volumes. Overlapping cubes are counted twice, which is what a rendered limb does too. */
    public float volume() {
        float v = 0.0F;
        for (BoneBox b : solidBoxes()) v += b.volume();
        return v;
    }

    public BoneSample mirroredX() {
        List<BoneBox> out = new ArrayList<>(boxes.size());
        for (BoneBox b : boxes) out.add(b.mirroredX());
        return new BoneSample(path, out, visible, skipDraw);
    }

    @Override
    public String toString() {
        BoneBox b = bounds();
        return path + " (" + boxes.size() + " cubes" + (hidden() ? ", hidden" : "")
                + (b == null ? ")"
                : String.format(Locale.ROOT, ", %.3f x %.3f x %.3f blocks",
                b.width(), b.height(), b.depth()) + ")");
    }
}

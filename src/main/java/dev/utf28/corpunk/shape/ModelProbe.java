package dev.utf28.corpunk.shape;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.utf28.corpunk.shape.Observation.Backend;
import dev.utf28.corpunk.shape.Observation.PoseSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;

/**
 * Reads a rendered model as geometry. Client-only, because bones only exist once a model layer has
 * been baked — and it restores every pose it touches, since a probe that leaves a model mid-reset
 * corrupts the next frame.
 *
 * <p>Two facts decide the arithmetic, both measured out of 1.20.1 rather than assumed:
 * <ul>
 *   <li>{@code ModelPart.Cube} stores its bounds in 1/16-block <em>model units</em> while
 *       {@code translateAndRotate} divides the pivot by 16, so a cube must be divided by 16 before
 *       the pose matrix is applied. Skipping that lands every bone 16x too far from the origin.</li>
 *   <li>{@code PartDefinition.bake} calls {@code setInitialPose} then {@code loadPose}, so a baked
 *       model does carry an authored rest pose and {@code resetPose()} is safe. A model assembled in
 *       code with {@code new ModelPart(...)} + {@code setPos} does not — its initial pose is
 *       {@code PartPose.ZERO}, and resetting it would stack every bone on the origin. That case is
 *       detected and sampled live instead.</li>
 * </ul>
 *
 * <p>GeckoLib is not handled here on purpose: it is {@code compileOnly} in this project (ADR-0006),
 * so a direct reference would be a {@code NoClassDefFoundError} in {@code runClient}. Such a model
 * arrives as {@link Backend#NONE} and the caller falls back to collision.
 */
public final class ModelProbe {

    private ModelProbe() {
    }

    /** Observe whatever the renderer currently uses for this entity. */
    public static Observation probe(Entity entity) {
        String typeId = typeId(entity);
        EntityRenderer<?> renderer;
        try {
            renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity);
        } catch (RuntimeException e) {
            return Observation.empty(typeId, "renderer-unavailable", Backend.NONE);
        }
        if (!(renderer instanceof LivingEntityRenderer<?, ?> living)) {
            return Observation.empty(typeId, renderer.getClass().getName(), Backend.NONE);
        }
        return probeModel(typeId, living.getModel());
    }

    /**
     * Deliberately not a valid id when the type has no key: a mod that builds an {@code EntityType}
     * without registering it must show up as unattributable rather than borrow some namespace.
     */
    private static String typeId(Entity entity) {
        ResourceLocation key = EntityType.getKey(entity.getType());
        return key == null ? "unregistered:" + entity.getClass().getName() : key.toString();
    }

    /** The half that needs no world, so a test can hand it a baked model without a client. */
    public static Observation probeModel(String typeId, EntityModel<?> model) {
        String modelClass = model.getClass().getName();
        if (model instanceof HierarchicalModel hierarchical) {
            ModelPart root = hierarchical.root();
            if (root == null) return Observation.empty(typeId, modelClass, Backend.NONE);
            List<ModelPart> parts = descendants(root);
            boolean restIsAuthored = hasAuthoredRestPose(parts);
            List<BoneSample> samples = withPosesRestored(parts, restIsAuthored,
                    () -> capture(root, ""));
            return new Observation(typeId, modelClass, Backend.HIERARCHICAL,
                    restIsAuthored ? PoseSource.INITIAL_POSE : PoseSource.LIVE_POSE, samples);
        }
        List<NamedPart> flat = outermost(flatParts(model));
        if (flat.isEmpty()) return Observation.empty(typeId, modelClass, Backend.NONE);
        List<ModelPart> parts = new ArrayList<>();
        for (NamedPart np : flat) parts.addAll(descendants(np.part()));
        boolean restIsAuthored = hasAuthoredRestPose(parts);
        List<BoneSample> samples = withPosesRestored(parts, restIsAuthored, () -> {
            List<BoneSample> out = new ArrayList<>();
            Set<ModelPart> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            // Each field is its own tree. A part reachable from two fields is captured once, or the
            // digests would count its cubes twice.
            for (NamedPart np : flat) {
                if (!seen.add(np.part())) continue;
                out.addAll(capture(np.part(), np.name()));
            }
            return out;
        });
        return new Observation(typeId, modelClass, Backend.FLAT_MODEL_FIELDS,
                restIsAuthored ? PoseSource.INITIAL_POSE : PoseSource.LIVE_POSE, samples);
    }

    private record NamedPart(String name, ModelPart part) {
    }

    /**
     * Drop a field whose part already sits inside another field's tree.
     *
     * <p>{@code WolfModel} is the reason this exists: it keeps {@code real_head} as a child of
     * {@code head} <em>and</em> as its own field. Capturing both writes the same cubes twice, once
     * with the parent's rest pose applied and once without, so the wolf arrives as two disconnected
     * clusters whose digests change every time Minecraft reshuffles a hinge.
     */
    private static List<NamedPart> outermost(List<NamedPart> fields) {
        List<NamedPart> out = new ArrayList<>();
        for (NamedPart candidate : fields) {
            boolean insideAnother = false;
            for (NamedPart other : fields) {
                if (other.part() == candidate.part()) continue;
                for (ModelPart reached : other.part().getAllParts().toList()) {
                    if (reached == candidate.part()) {
                        insideAnother = true;
                        break;
                    }
                }
                if (insideAnother) break;
            }
            if (!insideAnother) out.add(candidate);
        }
        return out;
    }

    private static List<NamedPart> flatParts(EntityModel<?> model) {
        List<NamedPart> out = new ArrayList<>();
        Set<String> usedNames = new HashSet<>();
        // Declared fields of every class up the hierarchy, not getFields(): the quadruped family
        // (cow, wolf, chicken — most vanilla animals) keeps its bones in *protected* fields and
        // throws the baked root away, so a public-only scan returns nothing and the whole species
        // falls to collision fallback. Minecraft loads as an unnamed module, so setAccessible is
        // permitted; a model that refuses is simply not observed, never guessed about.
        for (Class<?> owner = model.getClass(); owner != null && owner != Object.class; owner = owner.getSuperclass()) {
            for (Field field : owner.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || !ModelPart.class.equals(field.getType())) continue;
                if (!field.canAccess(model)) {
                    try {
                        field.setAccessible(true);
                    } catch (RuntimeException e) {
                        continue;
                    }
                }
                Object value;
                try {
                    value = field.get(model);
                } catch (IllegalAccessException | RuntimeException e) {
                    // A field we cannot read is not a bone; nothing downstream may guess about it.
                    continue;
                }
                // Most-derived wins: a subclass that shadows a bone name is the one the renderer uses.
                if (value instanceof ModelPart part && usedNames.add(field.getName())) {
                    out.add(new NamedPart(field.getName(), part));
                }
            }
        }
        return out;
    }

    private static List<ModelPart> descendants(ModelPart root) {
        return new ArrayList<>(root.getAllParts().toList());
    }

    /**
     * A rest pose worth sampling is one the baker authored. If no part records a non-zero initial
     * pose, {@code resetPose()} would collapse the model onto the origin, so the live pose is the
     * only honest reading.
     */
    private static boolean hasAuthoredRestPose(List<ModelPart> parts) {
        for (ModelPart part : parts) {
            PartPose initial = part.getInitialPose();
            if (initial == null) continue;
            if (initial.x != 0.0F || initial.y != 0.0F || initial.z != 0.0F
                    || initial.xRot != 0.0F || initial.yRot != 0.0F || initial.zRot != 0.0F) {
                return true;
            }
        }
        return false;
    }

    /** Capture, then put the model back exactly as found — {@code loadPose} resets scale, so scale is saved too. */
    private static List<BoneSample> withPosesRestored(List<ModelPart> parts, boolean neutralise,
                                                      Supplier<List<BoneSample>> capture) {
        Map<ModelPart, PartPose> savedPoses = new IdentityHashMap<>();
        Map<ModelPart, float[]> savedScales = new IdentityHashMap<>();
        for (ModelPart part : parts) {
            savedPoses.put(part, part.storePose());
            savedScales.put(part, new float[]{part.xScale, part.yScale, part.zScale});
        }
        try {
            if (neutralise) {
                for (ModelPart part : parts) part.resetPose();
            }
            return capture.get();
        } finally {
            for (ModelPart part : parts) {
                PartPose pose = savedPoses.get(part);
                if (pose != null) part.loadPose(pose);
                float[] scale = savedScales.get(part);
                if (scale != null) {
                    part.xScale = scale[0];
                    part.yScale = scale[1];
                    part.zScale = scale[2];
                }
            }
        }
    }

    private static List<BoneSample> capture(ModelPart root, String prefix) {
        Map<String, List<BoneBox>> byPath = new TreeMap<>();
        PoseStack poseStack = new PoseStack();
        Vector3f scratch = new Vector3f();
        root.visit(poseStack, (pose, visitPath, cubeIndex, cube) -> {
            Matrix4f matrix = pose.pose();
            float[] corners = new float[24];
            int i = 0;
            for (float x : new float[]{cube.minX, cube.maxX}) {
                for (float y : new float[]{cube.minY, cube.maxY}) {
                    for (float z : new float[]{cube.minZ, cube.maxZ}) {
                        scratch.set(x / BoneBox.MODEL_UNITS_PER_BLOCK,
                                y / BoneBox.MODEL_UNITS_PER_BLOCK,
                                z / BoneBox.MODEL_UNITS_PER_BLOCK);
                        matrix.transformPosition(scratch);
                        corners[i++] = scratch.x;
                        corners[i++] = scratch.y;
                        corners[i++] = scratch.z;
                    }
                }
            }
            byPath.computeIfAbsent(label(prefix, visitPath), k -> new ArrayList<>())
                    .add(BoneBox.ofCubeCorners(label(prefix, visitPath), cubeIndex, corners));
        });

        List<BoneSample> out = new ArrayList<>(byPath.size());
        for (Map.Entry<String, List<BoneBox>> entry : byPath.entrySet()) {
            ModelPart part = resolve(root, unprefix(prefix, entry.getKey()));
            boolean visible = part == null || part.visible;
            boolean skipDraw = part != null && part.skipDraw;
            out.add(BoneSample.of(entry.getKey(), entry.getValue(), visible, skipDraw));
        }
        return out;
    }

    private static String label(String prefix, String visitPath) {
        if (prefix.isEmpty()) return visitPath;
        return visitPath.isEmpty() ? prefix : prefix + "/" + visitPath;
    }

    private static String unprefix(String prefix, String label) {
        if (prefix.isEmpty()) return label;
        return label.equals(prefix) ? "" : label.substring(prefix.length() + 1);
    }

    /**
     * Walk the tree by the {@code /}-joined path {@code visit} reported. Used only to read the
     * visibility flags back off the part — never to decide what a bone means.
     */
    private static ModelPart resolve(ModelPart root, String path) {
        if (path.isEmpty()) return root;
        ModelPart current = root;
        for (String segment : path.split("/")) {
            if (current == null || !current.hasChild(segment)) return null;
            current = current.getChild(segment);
        }
        return current;
    }
}

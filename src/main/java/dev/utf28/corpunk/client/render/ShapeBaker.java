package dev.utf28.corpunk.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.shape.BakeBox;
import dev.utf28.corpunk.core.shape.BakeProvenance;
import dev.utf28.corpunk.core.shape.LimbBake;
import dev.utf28.corpunk.core.shape.RigidTransform;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.anatomy.EntityAnatomyProbe;
import dev.utf28.corpunk.shape.BakeOutcome;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Reads the volume a limb actually occupies off a live model, so a zombie's arm is not guessed at.
 *
 * <p>Client only: a dedicated server has no renderers, which is exactly why the bake is a tool that
 * produces a file rather than a step that runs at load. The server's copy of the truth is the committed
 * JSON, and {@code ShapeProvider} is the route for shapes that stay in code.
 *
 * <p>Everything that decides cells lives in {@link LimbBake}. What is left here is the awkward part:
 * vanilla stores cube geometry in model units with Y pointing down, and its pose stack accumulates part
 * offsets in blocks, so the two frames have to be reconciled before a voxel is chosen.
 */
public final class ShapeBaker {

    /** Model space is Y-down, so this converts both the cubes and their accumulated pose. */
    private static final RigidTransform FLIP = RigidTransform.scale(1, -1, 1);
    private static final double UNITS_PER_BLOCK = 16.0;
    /** Long enough for a stalled frame, short enough that a dead client is not an operator's problem. */
    private static final long RENDER_WAIT_SECONDS = 3L;

    private ShapeBaker() {
    }

    /**
     * @param via  {@code render_model} to insist on the model, {@code collision} to insist on the hit box,
     *             or anything else to follow the order the limb's own {@code derive} list declares
     * @param xRotDeg bake rotations for the resolved part, in degrees; the definition pose is used when null
     */
    public static BakeOutcome bake(Entity entity, AnatomySpec.LimbSpec spec, String via, double[] xRotDeg) {
        String requested = via == null || via.isBlank() ? firstChoice(spec) : via.trim();
        if (BakeOutcome.VIA_MODEL.equals(requested)) {
            BakeOutcome model = bakeFromModel(entity, spec, xRotDeg);
            return model.ok() ? model : model.retain(hitBox(entity, spec));
        }
        if (BakeOutcome.VIA_COLLISION.equals(requested)) {
            BakeOutcome box = hitBox(entity, spec);
            return box.ok() ? box : box.retain(bakeFromModel(entity, spec, xRotDeg));
        }
        return BakeOutcome.failed("derive source '" + requested + "' is not one of collision / render_model");
    }

    private static String firstChoice(AnatomySpec.LimbSpec spec) {
        List<String> derive = spec.derive();
        for (String candidate : List.of("render_model", "collision")) {
            if (derive.contains(candidate)) return candidate;
        }
        return "collision";
    }

    /** The limb's hit box, which the server already trusts for hit detection. Always available. */
    private static BakeOutcome hitBox(Entity entity, AnatomySpec.LimbSpec spec) {
        return BakeOutcome.fromHitBox(spec, entityType(entity));
    }

    /**
     * Every cube the part and its children draw, posed by its definition rather than by whatever
     * animation frame the entity happens to be in. A shape that changed with the mob's swing could not be
     * committed, and two players could not agree on it.
     */
    public static BakeOutcome bakeFromModel(Entity entity, AnatomySpec.LimbSpec spec, double[] xRotDeg) {
        List<String> paths = spec.modelVanilla();
        if (paths.isEmpty()) {
            return BakeOutcome.failed("limb " + spec.limb().asString() + " declares no vanilla model path");
        }
        EntityRenderer<?> renderer;
        try {
            renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity);
        } catch (RuntimeException e) {
            return BakeOutcome.failed("no renderer is registered for " + entityType(entity));
        }
        if (!(renderer instanceof RenderLayerParent<?, ?> parent)) {
            return BakeOutcome.failed("the renderer for " + entityType(entity) + " does not expose a model");
        }
        if (!(parent.getModel() instanceof HierarchicalModel<?> model)) {
            return BakeOutcome.failed("the model for " + entityType(entity) + " has no root part");
        }
        List<BakeBox> boxes = new ArrayList<>();
        double[] pivot = null;
        String usedPath = null;
        for (String path : paths) {
            Geometry geometry = onRenderThread(model, path, xRotDeg);
            if (geometry == null || geometry.boxes().isEmpty()) continue;
            boxes.addAll(geometry.boxes());
            if (pivot == null) pivot = geometry.pivot();
            usedPath = path;
        }
        if (boxes.isEmpty()) {
            return BakeOutcome.failed("no part of " + entityType(entity) + " answered to " + paths
                    + ", so there is nothing to bake");
        }
        try {
            BakeProvenance from = BakeProvenance.model(entityType(entity), usedPath, poseLabel(xRotDeg));
            LimbShape shape = LimbBake.bake(from.shapeId(), boxes, pivot, spec.voxelsPerBlock());
            return new BakeOutcome(shape, BakeOutcome.VIA_MODEL, boxes.size(), null, from);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return BakeOutcome.failed("model bake of " + usedPath + " failed: " + e.getMessage());
        }
    }

    /** One dotted path against one model; empty geometry rather than an error when the part is absent. */
    private static Geometry read(HierarchicalModel<?> model, String dotted, double[] xRotDeg) {
        Optional<ModelPart> resolved = PartPath.parse(dotted).resolve(model);
        if (resolved.isEmpty()) return new Geometry(List.of(), null);
        return geometry(resolved.get(), xRotDeg);
    }

    /**
     * Model parts belong to the render thread, which may be mid-animation while this command runs on the
     * server thread. A shape committed from a half-written pose would differ from the same command a tick
     * later, so the read happens where it is safe and the server thread only waits. A client that is not
     * ticking (a frozen or loading window) times out, and the caller falls back to the hit box.
     */
    private static Geometry onRenderThread(HierarchicalModel<?> model, String dotted, double[] xRotDeg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return null;
        if (mc.isSameThread()) return read(model, dotted, xRotDeg);
        try {
            return mc.submit(() -> read(model, dotted, xRotDeg)).get(RENDER_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException | TimeoutException e) {
            return null;
        }
    }

    /** Cubes plus the joint they hang from, read in the part's own frame. */
    private static Geometry geometry(ModelPart part, double[] xRotDeg) {
        List<ModelPart> subtree = new ArrayList<>();
        part.getAllParts().forEach(subtree::add);
        if (!subtree.contains(part)) subtree.add(part);
        List<PartPose> saved = new ArrayList<>(subtree.size());
        for (ModelPart each : subtree) saved.add(each.storePose());
        List<BakeBox> boxes = new ArrayList<>();
        double[][] pivot = new double[1][];
        try {
            for (ModelPart each : subtree) each.resetPose();
            if (xRotDeg != null) {
                part.setRotation((float) Math.toRadians(xRotDeg[0]), (float) Math.toRadians(xRotDeg[1]),
                        (float) Math.toRadians(xRotDeg[2]));
            }
            part.visit(new PoseStack(), (pose, name, index, cube) -> {
                float[] matrix = new float[16];
                pose.pose().get(matrix);
                RigidTransform posed = blockFrame(RigidTransform.fromColumnMajor(matrix));
                boxes.add(new BakeBox(corner(cube.minX, cube.minY, cube.minZ),
                        corner(cube.maxX, cube.maxY, cube.maxZ), posed));
                if (pivot[0] == null && name.isEmpty()) pivot[0] = posed.translation();
            });
        } finally {
            for (int i = 0; i < subtree.size(); i++) subtree.get(i).loadPose(saved.get(i));
        }
        return new Geometry(boxes, pivot[0]);
    }

    /** Model units to blocks, with Y pointing up so a hand ends up where a hand belongs. */
    private static double[] corner(float x, float y, float z) {
        return new double[]{x / UNITS_PER_BLOCK, -y / UNITS_PER_BLOCK, z / UNITS_PER_BLOCK};
    }

    /** Same transform, read from the other side of the axis flip: {@code FLIP * model * FLIP}. */
    private static RigidTransform blockFrame(RigidTransform modelSpace) {
        return FLIP.then(modelSpace).then(FLIP);
    }

    private static String poseLabel(double[] xRotDeg) {
        if (xRotDeg == null) return BakeProvenance.POSE_DEFINITION;
        return String.format(java.util.Locale.ROOT, "%.1f,%.1f,%.1f", xRotDeg[0], xRotDeg[1], xRotDeg[2]);
    }

    private static String entityType(Entity entity) {
        return EntityAnatomyProbe.idOf(entity.getType());
    }

    private record Geometry(List<BakeBox> boxes, double[] pivot) {
    }
}

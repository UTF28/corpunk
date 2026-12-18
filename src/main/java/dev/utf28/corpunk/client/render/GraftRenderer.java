package dev.utf28.corpunk.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.anatomy.AnatomyIndex;
import dev.utf28.corpunk.anatomy.EntityAnatomyProbe;
import dev.utf28.corpunk.body.S2CLimbState;
import dev.utf28.corpunk.body.SocketFit;
import dev.utf28.corpunk.client.ClientBodyMirror;
import dev.utf28.corpunk.core.anatomy.AnatomySpec;
import dev.utf28.corpunk.core.limb.BodySocket;
import dev.utf28.corpunk.core.limb.LimbInstance;
import dev.utf28.corpunk.core.volume.LimbShape;
import dev.utf28.corpunk.core.volume.Voxel;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Draws what a body replaced: the vanilla part disappears, the limb's own voxels appear in its place.
 *
 * <p>Four rules, and each one is a case where the obvious code would be wrong.
 *
 * <ul>
 *   <li><b>A native socket is left alone.</b> The host still has its own part, so hiding it would delete a
 *       limb the mod never touched. Only a mounted limb or a socket whose own part was taken off is hidden.</li>
 *   <li><b>An unknown replacement hides nothing.</b> The shape tables are the server's, and a client that
 *       never received them cannot draw the limb - but it must not turn "I cannot see the new part" into
 *       "the host lost an arm". The original stays visible until the shape is known.</li>
 *   <li><b>Hidden parts are restored, not shown.</b> The previous {@code visible} / {@code skipDraw} pair is
 *       remembered, because another mod may have had its own reason to hide that part this frame.</li>
 *   <li><b>A replacement is drawn only where its host part was hidden.</b> Two things in one place is worse
 *       than one: a path this model does not expose means the limb is neither hidden nor drawn, so the host
 *       keeps its own part instead of z-fighting with a box nothing made room for.</li>
 * </ul>
 *
 * <p>Both hooks see the same pose - the dispatcher's, which is a translation and nothing else - so the
 * body's own yaw is applied here. Boxes are drawn in the frame the anatomy's {@code hit_box} was authored
 * in: blocks, y up from the feet, after the yaw and before the model's own flip.
 *
 * <p>Deliberately not a mixin and not GeckoLib: this is the vanilla render path, so a host with no optional
 * prerequisites still shows a grafted limb.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class GraftRenderer {

    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(CP.MODID, "textures/entity/limb_placeholder.png");

    /**
     * Overlay parts that belong to a part by name. A player model draws a jacket over the body and a sleeve
     * over each arm; hiding only the base part would leave the overlay floating where the limb used to be.
     */
    private static final Map<String, List<String>> COMPANIONS = Map.of(
            "head", List.of("hat"),
            "body", List.of("jacket"),
            "leftArm", List.of("leftSleeve"),
            "rightArm", List.of("rightSleeve"),
            "leftLeg", List.of("leftPants"),
            "rightLeg", List.of("rightPants"));

    private static final Logger LOG = LogUtils.getLogger();

    private static final List<Hidden> HIDDEN = new ArrayList<>();

    /** Sockets whose host part really was hidden this frame; Post draws these and nothing else. */
    private static final List<BodySocket> REPLACED = new ArrayList<>();

    /** One warning per model and path: a path that resolves to nothing is otherwise a silent no-op. */
    private static final Set<String> UNRESOLVED = new HashSet<>();

    private GraftRenderer() {
    }

    private record Hidden(ModelPart part, boolean visible, boolean skipDraw) {
    }

    @SubscribeEvent
    public static void onPre(RenderLivingEvent.Pre<LivingEntity, EntityModel<LivingEntity>> event) {
        // A Post that never fired - a cancelled render, an exception between the two - would otherwise
        // leave a part invisible for the rest of the session.
        restore();
        REPLACED.clear();
        LivingEntity entity = event.getEntity();
        S2CLimbState state = ClientBodyMirror.body(entity.getUUID());
        if (state == null) return;
        AnatomySpec spec = specOf(entity);
        if (spec == null) return;
        EntityModel<?> model = event.getRenderer().getModel();
        for (BodySocket socket : state.declaredSockets()) {
            AnatomySpec.LimbSpec part = spec.bySocket(socket);
            if (part == null) continue;
            LimbInstance limb = state.limbAt(socket);
            boolean missing = state.missing().contains(socket.id());
            if (limb == null && !missing) continue;
            if (limb != null && SocketFit.shapeOf(limb) == null) continue;
            if (hide(model, part.modelVanilla())) REPLACED.add(socket);
        }
    }

    @SubscribeEvent
    public static void onPost(RenderLivingEvent.Post<LivingEntity, EntityModel<LivingEntity>> event) {
        List<BodySocket> replaced = List.copyOf(REPLACED);
        REPLACED.clear();
        restore();
        LivingEntity entity = event.getEntity();
        S2CLimbState state = ClientBodyMirror.body(entity.getUUID());
        if (state == null || replaced.isEmpty()) return;
        AnatomySpec spec = specOf(entity);
        if (spec == null) return;
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffers = event.getMultiBufferSource();
        int light = event.getPackedLight();
        float bodyRot = Mth.rotLerp(event.getPartialTick(), entity.yBodyRotO, entity.yBodyRot);
        for (BodySocket socket : replaced) {
            AnatomySpec.LimbSpec part = spec.bySocket(socket);
            if (part == null) continue;
            LimbInstance limb = state.limbAt(socket);
            if (limb == null) continue;
            LimbShape shape = SocketFit.shapeOf(limb);
            if (shape == null) continue;
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(180.0F - bodyRot));
            draw(pose, buffers, light, shape, part.hitCenter());
            pose.popPose();
        }
    }

    private static AnatomySpec specOf(LivingEntity entity) {
        AnatomyIndex.Result anatomy = EntityAnatomyProbe.detect(entity);
        return anatomy.spec();
    }

    /** @return whether anything on the model was actually hidden for these paths */
    private static boolean hide(EntityModel<?> model, List<String> paths) {
        boolean hidden = false;
        for (String path : paths) {
            List<String> segments = PartPath.parse(path).segments();
            if (segments.isEmpty()) continue;
            String last = segments.get(segments.size() - 1);
            Optional<ModelPart> part = resolve(model, segments);
            if (part.isPresent()) {
                hide(part.get());
                hidden = true;
            }
            for (String companion : COMPANIONS.getOrDefault(camel(last), List.of())) {
                Optional<ModelPart> overlay = named(model, companion);
                if (overlay.isPresent()) {
                    hide(overlay.get());
                    hidden = true;
                }
            }
        }
        if (!hidden && !paths.isEmpty()) reportUnresolved(model, paths);
        return hidden;
    }

    private static void reportUnresolved(EntityModel<?> model, List<String> paths) {
        String type = model == null ? "no model" : model.getClass().getName();
        if (!UNRESOLVED.add(type + paths)) return;
        LOG.warn("[corpunk] {} does not expose {}, so a limb grafted there is neither hidden nor drawn",
                type, paths);
    }

    private static void hide(ModelPart part) {
        for (Hidden hidden : HIDDEN) {
            if (hidden.part == part) return;
        }
        HIDDEN.add(new Hidden(part, part.visible, part.skipDraw));
        // Both flags: something in a model's animation may reset `visible` between here and the draw,
        // and `skipDraw` still keeps the cubes off screen.
        part.visible = false;
        part.skipDraw = true;
    }

    private static void restore() {
        for (Hidden hidden : HIDDEN) {
            hidden.part.visible = hidden.visible;
            hidden.part.skipDraw = hidden.skipDraw;
        }
        HIDDEN.clear();
    }

    /**
     * A dotted anatomy path to a live {@link ModelPart}: walked down a hierarchical root when the model
     * has one, otherwise the last segment is looked up as a single part.
     */
    private static Optional<ModelPart> resolve(EntityModel<?> model, List<String> segments) {
        if (model == null || segments.isEmpty()) return Optional.empty();
        if (model instanceof HierarchicalModel<?> hierarchical) {
            Optional<ModelPart> walked = walk(hierarchical.root(), segments);
            if (walked.isPresent()) return walked;
        } else {
            Optional<ModelPart> root = field(model, "root");
            if (root.isPresent()) {
                Optional<ModelPart> walked = walk(root.get(), segments);
                if (walked.isPresent()) return walked;
            }
        }
        return named(model, segments.get(segments.size() - 1));
    }

    /**
     * One part by name, in the order that survives leaving the dev workspace.
     *
     * <p>Vanilla's own parts come first and are read <em>through the field</em>. The production jar is
     * reobfuscated, so at runtime a {@code HumanoidModel} has no field called {@code body} at all - only
     * {@code f_102810_} - and looking one up by name finds nothing outside the dev workspace. That was not
     * a missing limb, it was an invisible one: the host kept its own part while the limb was drawn on top
     * of it, which is what tearing looks like.
     *
     * <p>Names are still tried afterwards, because a modded model's fields are its own and are not
     * reobfuscated, and a hierarchical model's bone names are model data rather than code.
     */
    private static Optional<ModelPart> named(EntityModel<?> model, String authored) {
        if (model == null || authored.isEmpty()) return Optional.empty();
        String camel = camel(authored);
        Optional<ModelPart> vanilla = vanilla(model, camel);
        if (vanilla.isPresent()) return vanilla;
        if (model instanceof HierarchicalModel<?> hierarchical) {
            Optional<ModelPart> child = hierarchical.getAnyDescendantWithName(authored);
            if (child.isPresent()) return child;
            Optional<ModelPart> camelChild = hierarchical.getAnyDescendantWithName(camel);
            if (camelChild.isPresent()) return camelChild;
        }
        Optional<ModelPart> direct = field(model, authored);
        return direct.isPresent() ? direct : field(model, camel);
    }

    /**
     * The parts vanilla spells in a fixed set of public fields. A humanoid model is not hierarchical and
     * throws its baked root away, so its parts are reachable only through these - which is exactly why
     * they have to be referenced rather than named.
     */
    private static Optional<ModelPart> vanilla(EntityModel<?> model, String camel) {
        if (model instanceof PlayerModel<?> player) {
            Optional<ModelPart> overlay = switch (camel) {
                case "jacket" -> Optional.of(player.jacket);
                case "leftSleeve" -> Optional.of(player.leftSleeve);
                case "rightSleeve" -> Optional.of(player.rightSleeve);
                case "leftPants" -> Optional.of(player.leftPants);
                case "rightPants" -> Optional.of(player.rightPants);
                default -> Optional.empty();
            };
            if (overlay.isPresent()) return overlay;
        }
        if (model instanceof HumanoidModel<?> humanoid) {
            return switch (camel) {
                case "head" -> Optional.of(humanoid.head);
                case "hat" -> Optional.of(humanoid.hat);
                case "body" -> Optional.of(humanoid.body);
                case "leftArm" -> Optional.of(humanoid.leftArm);
                case "rightArm" -> Optional.of(humanoid.rightArm);
                case "leftLeg" -> Optional.of(humanoid.leftLeg);
                case "rightLeg" -> Optional.of(humanoid.rightLeg);
                default -> Optional.empty();
            };
        }
        return Optional.empty();
    }

    private static Optional<ModelPart> walk(ModelPart from, List<String> segments) {
        ModelPart current = from;
        for (String segment : segments) {
            if (current == null || !current.hasChild(segment)) return Optional.empty();
            current = current.getChild(segment);
        }
        return Optional.ofNullable(current);
    }

    private static Optional<ModelPart> field(Object owner, String name) {
        for (Class<?> type = owner.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                if (!ModelPart.class.isAssignableFrom(field.getType())) continue;
                field.setAccessible(true);
                if (field.get(owner) instanceof ModelPart part) return Optional.of(part);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // A model that does not expose that part simply has nothing to hide here.
            }
        }
        return Optional.empty();
    }

    private static String camel(String authored) {
        if (authored.indexOf('_') < 0) return authored;
        StringBuilder out = new StringBuilder(authored.length());
        boolean upper = false;
        for (int i = 0; i < authored.length(); i++) {
            char c = authored.charAt(i);
            if (c == '_') {
                upper = true;
                continue;
            }
            out.append(upper ? Character.toUpperCase(c) : c);
            upper = false;
        }
        return out.toString();
    }

    /** One box per occupied cell, centred on the part's hit box. */
    private static void draw(PoseStack pose, MultiBufferSource buffers, int light, LimbShape shape,
                             List<Double> center) {
        double unit = 1.0D / Math.max(1, shape.voxelsPerBlock());
        double x0 = center.get(0) - shape.width() * unit / 2.0D;
        double y0 = center.get(1) - shape.height() * unit / 2.0D;
        double z0 = center.get(2) - shape.depth() * unit / 2.0D;
        VertexConsumer consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        PoseStack.Pose last = pose.last();
        float size = (float) unit;
        for (Voxel cell : shape.cells()) {
            float minX = (float) (x0 + cell.x() * unit);
            float minY = (float) (y0 + cell.y() * unit);
            float minZ = (float) (z0 + cell.z() * unit);
            box(consumer, last, minX, minY, minZ, minX + size, minY + size, minZ + size, light);
        }
    }

    private static void box(VertexConsumer consumer, PoseStack.Pose pose,
                            float x0, float y0, float z0, float x1, float y1, float z1, int light) {
        quad(consumer, pose, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, 0.0F, 0.0F, -1.0F, light);
        quad(consumer, pose, x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1, 0.0F, 0.0F, 1.0F, light);
        quad(consumer, pose, x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1, -1.0F, 0.0F, 0.0F, light);
        quad(consumer, pose, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, 1.0F, 0.0F, 0.0F, light);
        quad(consumer, pose, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, 0.0F, -1.0F, 0.0F, light);
        quad(consumer, pose, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, 0.0F, 1.0F, 0.0F, light);
    }

    private static void quad(VertexConsumer consumer, PoseStack.Pose pose,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz,
                             float nx, float ny, float nz, int light) {
        vertex(consumer, pose, ax, ay, az, 0.0F, 1.0F, nx, ny, nz, light);
        vertex(consumer, pose, bx, by, bz, 1.0F, 1.0F, nx, ny, nz, light);
        vertex(consumer, pose, cx, cy, cz, 1.0F, 0.0F, nx, ny, nz, light);
        vertex(consumer, pose, dx, dy, dz, 0.0F, 0.0F, nx, ny, nz, light);
    }

    private static void vertex(VertexConsumer consumer, PoseStack.Pose pose, float x, float y, float z,
                               float u, float v, float nx, float ny, float nz, int light) {
        consumer.vertex(pose.pose(), x, y, z).color(255, 255, 255, 255).uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                .normal(pose.normal(), nx, ny, nz).endVertex();
    }
}

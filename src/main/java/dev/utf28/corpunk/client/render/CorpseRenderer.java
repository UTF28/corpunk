package dev.utf28.corpunk.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.utf28.corpunk.core.decay.DecayModel;
import dev.utf28.corpunk.corpse.CorpseEntity;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;

import java.util.Objects;

/**
 * The M1 placeholder: the body's collision box, drawn as an outline tinted by how rotten it is.
 *
 * <p>This is deliberately a box and not a model. The plan's rendering rule is that a limb's <em>visual</em>
 * footprint comes from its baked volume, and until a corpse has limbs attached to it the only honest claim the
 * client can make about a body is where it is and how much of it is left. The box is drawn from
 * {@link CorpseEntity#getBoundingBox()}, the same number the ledger's rows are priced against, so the outline
 * a player sees and the space the mod reserves for grafting cannot disagree.
 *
 * <p>The GeckoLib/EntityModel path arrives with the assembly work; this class is the fallback that makes a
 * corpse visible - and therefore testable - in a world with no optional prerequisites installed, which the
 * plan requires.
 */
public final class CorpseRenderer extends EntityRenderer<CorpseEntity> {

    /** Never bound: the outline goes through {@link RenderType#lines()}, which reads no texture. */
    private static final ResourceLocation TEXTURE =
            Objects.requireNonNull(ResourceLocation.tryParse("corpunk:textures/entity/corpse.png"));

    public CorpseRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.0F;
        this.shadowStrength = 0.0F;
    }

    /**
     * No interpolation. A body's position is the grave, and the interpolated pair {@code (xo, getX())} is the
     * one place the outline could end up a fraction off the box the server is pricing the corpse inside.
     */
    @Override
    public void render(CorpseEntity corpse, float yaw, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        AABB box = corpse.getBoundingBox();
        float[] tint = tintFor(corpse.stageAt(corpse.level().getGameTime()));
        pose.pushPose();
        // The incoming pose already carries (entity - camera); subtracting the entity puts the box's own
        // world coordinates back on screen instead of doubling the offset.
        pose.translate(-corpse.getX(), -corpse.getY(), -corpse.getZ());
        LevelRenderer.renderLineBox(pose, buffers.getBuffer(RenderType.lines()), box,
                tint[0], tint[1], tint[2], 1.0F);
        pose.popPose();
        super.render(corpse, yaw, partialTick, pose, buffers, light);
    }

    /**
     * Stage to colour, chosen so a player can read rot at a glance from across a room: living tissue greens
     * down through yellow to a grey husk, and an unpriced curve is magenta because that is a datapack problem
     * somebody should notice rather than a corpse doing what it was told.
     */
    static float[] tintFor(DecayModel.Stage stage) {
        if (stage == null) return new float[]{1.0F, 0.0F, 1.0F};
        return switch (stage) {
            case FRESH -> new float[]{0.35F, 0.85F, 0.45F};
            case WILTING -> new float[]{0.85F, 0.78F, 0.25F};
            case SPOILED -> new float[]{0.85F, 0.45F, 0.18F};
            case DESICCATED -> new float[]{0.55F, 0.52F, 0.50F};
        };
    }

    @Override
    public ResourceLocation getTextureLocation(CorpseEntity corpse) {
        return TEXTURE;
    }
}

package dev.utf28.corpunk.client;

import dev.utf28.corpunk.CP;
import dev.utf28.corpunk.client.render.CorpseRenderer;
import dev.utf28.corpunk.corpse.CorpseEntity;
import dev.utf28.corpunk.registry.ModEntities;
import net.minecraft.world.entity.EntityType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Where corpunk's entity renderers are declared, and the only client class the mod bus is told about.
 *
 * <p>{@code value = Dist.CLIENT} is the guard, not a comment: the loader skips a dist-filtered subscriber on
 * a dedicated server, so nothing in this class - or reachable through {@link CorpseRenderer} - is ever loaded
 * where {@code com.mojang.blaze3d} does not exist. A manual {@code bus.register(...)} in the entry point
 * would not give that guarantee, which is why this is an annotated subscriber and not another line in
 * {@code Corpunk}.
 *
 * <p>Registration goes through Forge's event rather than {@code EntityRenderDispatcher} because the
 * dispatcher's renderer map has no public setter on 1.20.1 (verified: {@code getRenderer} reads a private map,
 * and nothing writes it from outside). {@code registerEntityRenderer} is the supported door, and it lets a
 * later GeckoLib-backed renderer replace the placeholder by registering the same type.
 */
@Mod.EventBusSubscriber(modid = CP.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientEntities {

    private ClientEntities() {
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        EntityType<CorpseEntity> corpse = ModEntities.corpseType();
        if (corpse == null) return;
        event.registerEntityRenderer(corpse, CorpseRenderer::new);
    }
}

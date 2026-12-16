package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.play.RollingToyEntity;
import io.github.longshou.mcyukkuri.registry.ModEntities;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Renders a {@link RollingToyEntity} spinning smoothly about its sphere centre one radius above the ground. */
public final class RollingToyRenderer extends EntityRenderer<RollingToyEntity> {
    public RollingToyRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = .18f;
    }

    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.ROLLING_TOY.get(), RollingToyRenderer::new);
    }

    @Override public ResourceLocation getTextureLocation(RollingToyEntity entity) {
        return MCYukkuri.id("textures/props/yarn_ball.png");
    }

    @Override public void render(RollingToyEntity entity, float yaw, float partialTick, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        var stack = entity.toy();
        if (stack.isEmpty()) return;
        String name = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        if (!PropModels.has(name)) return;
        float radius = PropModels.height(name) * .5f;
        shadowRadius = Math.max(.12f, radius * .9f);
        pose.pushPose();
        // Translate center to y=radius, apply world-space roll, then center the mesh around (0,0,0) before rotation.
        pose.translate(0, radius, 0);
        pose.mulPose(entity.interpolatedRoll(partialTick));
        PropModels.center(name, pose, false);
        PropModels.render(name, Integer.MAX_VALUE, pose, buffers, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
        super.render(entity, yaw, partialTick, pose, buffers, light);
    }
}

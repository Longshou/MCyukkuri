package io.github.longshou.mcyukkuri.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.longshou.mcyukkuri.MCYukkuri;
import io.github.longshou.mcyukkuri.registry.ModEntities;
import io.github.longshou.mcyukkuri.social.PlacedTreasureEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** A kept treasure drawn as its item picture laid flat on the floor, the way an item frame shows it on a wall. */
public final class PlacedTreasureRenderer extends EntityRenderer<PlacedTreasureEntity> {
    private static final float SIZE = .4f;

    public PlacedTreasureRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = 0; }

    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.PLACED_TREASURE.get(), PlacedTreasureRenderer::new);
    }

    @Override public ResourceLocation getTextureLocation(PlacedTreasureEntity treasure) {
        return MCYukkuri.id("textures/entity/marisa/neutral.png");
    }

    @Override public void render(PlacedTreasureEntity treasure, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        var stack = treasure.item();
        if (stack.isEmpty()) return;
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(180 - yaw));
        pose.mulPose(Axis.XP.rotationDegrees(-90));
        pose.translate(0, 0, .015);
        pose.scale(SIZE, SIZE, SIZE);
        Minecraft.getInstance().getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY, pose,
                buffers, treasure.level(), treasure.getId());
        pose.popPose();
        super.render(treasure, yaw, partial, pose, buffers, light);
    }
}

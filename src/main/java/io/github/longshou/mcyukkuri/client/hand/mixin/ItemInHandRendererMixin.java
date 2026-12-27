package io.github.longshou.mcyukkuri.client.hand.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.client.PlayerHandPoseClient;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws one or two plain vanilla first-person arms while holding, squeezing or pointing at a yukkuri. */
@Mixin(ItemInHandRenderer.class)
abstract class ItemInHandRendererMixin {
    @Shadow @Final private EntityRenderDispatcher entityRenderDispatcher;

    @Inject(method = "renderHandsWithItems", at = @At("HEAD"), cancellable = true)
    private void mcyukkuri$renderHands(float partialTicks, PoseStack poseStack, MultiBufferSource.BufferSource buffer,
            LocalPlayer player, int combinedLight, CallbackInfo ci) {
        if (player == null) return;
        var renderer = (PlayerRenderer) entityRenderDispatcher.getRenderer(player);
        if (PlayerHandPoseClient.renderFirstPerson(player, partialTicks, poseStack, buffer, combinedLight, renderer)) {
            ci.cancel();
        }
    }
}

package io.github.longshou.mcyukkuri.client.hand.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.longshou.mcyukkuri.client.PlayerHandPoseClient;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A cloth that lies on the body it wipes is not in the player's hand as well. */
@Mixin(ItemInHandLayer.class)
abstract class ItemInHandLayerHandMixin {
    @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
    private void mcyukkuri$clothAway(LivingEntity entity, ItemStack stack, ItemDisplayContext context, HumanoidArm arm, PoseStack pose,
            MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (entity instanceof Player player && !stack.isEmpty() && PlayerHandPoseClient.clothAway(player)) ci.cancel();
    }
}

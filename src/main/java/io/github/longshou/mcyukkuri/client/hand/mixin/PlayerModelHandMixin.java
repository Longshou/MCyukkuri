package io.github.longshou.mcyukkuri.client.hand.mixin;

import io.github.longshou.mcyukkuri.client.PlayerHandPoseClient;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Poses plain vanilla player arms (and sleeves) in third person while holding, squeezing or pointing at a yukkuri. */
@Mixin(PlayerModel.class)
abstract class PlayerModelHandMixin {
    @Shadow @Final public ModelPart leftSleeve;
    @Shadow @Final public ModelPart rightSleeve;

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void mcyukkuri$poseHands(LivingEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks,
            float netHeadYaw, float headPitch, CallbackInfo ci) {
        if (entity instanceof Player player) {
            PlayerHandPoseClient.applyThirdPerson(player, (HumanoidModel<?>) (Object) this, rightSleeve, leftSleeve,
                    netHeadYaw, headPitch, ageInTicks);
        }
    }
}

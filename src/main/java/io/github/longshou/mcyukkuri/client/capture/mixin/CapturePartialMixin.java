package io.github.longshou.mcyukkuri.client.capture.mixin;

import io.github.longshou.mcyukkuri.client.capture.MuseumCapture;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A lockstep capture draws every frame at the end of its tick, never between two ticks. */
@Mixin(DeltaTracker.Timer.class)
abstract class CapturePartialMixin {
    @Inject(method = "getGameTimeDeltaPartialTick", at = @At("HEAD"), cancellable = true)
    private void pinPartial(boolean ignoreFreeze, CallbackInfoReturnable<Float> cir) {
        if (MuseumCapture.pinned()) cir.setReturnValue(1.0F);
    }
}

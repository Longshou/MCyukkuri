package io.github.longshou.mcyukkuri.client.capture.mixin;

import java.util.UUID;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.PlayerSkin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Players in recordings wear the wide Steve skin; the one drawn from the scripted owner's id has a grey artificial arm that looks like a fault in the film. */
@Mixin(DefaultPlayerSkin.class)
abstract class CaptureSkinMixin {
    @Shadow @Final private static PlayerSkin[] DEFAULT_SKINS;
    private static final int WIDE_STEVE = 15;

    @Inject(method = "get(Ljava/util/UUID;)Lnet/minecraft/client/resources/PlayerSkin;", at = @At("HEAD"), cancellable = true)
    private static void plainSkin(UUID id, CallbackInfoReturnable<PlayerSkin> cir) {
        if (Boolean.getBoolean("mcyukkuri.capture")) cir.setReturnValue(DEFAULT_SKINS[WIDE_STEVE]);
    }
}

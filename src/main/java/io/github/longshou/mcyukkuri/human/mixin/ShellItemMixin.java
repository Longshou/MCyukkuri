package io.github.longshou.mcyukkuri.human.mixin;

import io.github.longshou.mcyukkuri.headwear.ShellItems;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemEntity.class)
abstract class ShellItemMixin {
    @Inject(method = "hurt", at = @At("HEAD"), cancellable = true)
    private void mcyukkuri$shellItemHurt(DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        Boolean handled = ShellItems.hurt((ItemEntity) (Object) this, source, amount);
        if (handled != null) cir.setReturnValue(handled);
    }
}

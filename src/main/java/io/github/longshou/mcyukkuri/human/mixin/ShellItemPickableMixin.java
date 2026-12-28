package io.github.longshou.mcyukkuri.human.mixin;

import io.github.longshou.mcyukkuri.headwear.ShellItems;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class ShellItemPickableMixin {
    @Inject(method = "isPickable", at = @At("HEAD"), cancellable = true)
    private void mcyukkuri$shellItemPickable(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ItemEntity self && !self.isRemoved() && ShellItems.isShellItem(self)) {
            cir.setReturnValue(true);
        }
    }
}

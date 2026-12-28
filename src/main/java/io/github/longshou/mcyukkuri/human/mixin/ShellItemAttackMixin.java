package io.github.longshou.mcyukkuri.human.mixin;

import io.github.longshou.mcyukkuri.headwear.ShellItems;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Routes attack packets on dropped marisa_shell items into ShellItems instead of vanilla's invalid-entity disconnect. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class ShellItemAttackMixin {
    @Shadow public ServerPlayer player;

    @Inject(
        method = "handleInteract(Lnet/minecraft/network/protocol/game/ServerboundInteractPacket;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/game/ServerboundInteractPacket;dispatch(Lnet/minecraft/network/protocol/game/ServerboundInteractPacket$Handler;)V"
        ),
        cancellable = true
    )
    private void mcyukkuri$attackShellItem(ServerboundInteractPacket packet, CallbackInfo ci) {
        if (!(packet.getTarget(player.serverLevel()) instanceof ItemEntity item) || !ShellItems.isShellItem(item)) return;
        boolean[] attack = { false };
        packet.dispatch(new ServerboundInteractPacket.Handler() {
            @Override public void onInteraction(InteractionHand hand) {}
            @Override public void onInteraction(InteractionHand hand, Vec3 location) {}
            @Override public void onAttack() { attack[0] = true; }
        });
        if (!attack[0]) return;
        ShellItems.strike(player, item);
        ci.cancel();
    }
}

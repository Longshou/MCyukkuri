package io.github.longshou.mcyukkuri.interaction;

import io.github.longshou.mcyukkuri.life.FoodTable;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Lets a player gently lay a single food portion onto a dry flat surface or leaf (Sneak + Right-click top face).
 * Skips BlockItems so vanilla planting and block placement keep working unchanged, and skips interactive containers.
 */
public final class FoodLaying {
    private FoodLaying() {}

    public static void used(PlayerInteractEvent.RightClickBlock event) {
        var player = event.getEntity();
        if (!player.isSecondaryUseActive() || event.getFace() != Direction.UP) return;
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty() || stack.getItem() instanceof BlockItem || !FoodTable.recognized(stack)) return;
        if (FoodTable.entry(stack).waste()) return;
        var level = event.getLevel();
        var base = event.getPos();
        var surface = level.getBlockState(base);
        var above = base.above();
        if (!surface.isFaceSturdy(level, base, Direction.UP) && !(surface.getBlock() instanceof LeavesBlock)) return;
        if (!level.getBlockState(above).canBeReplaced() || !level.getFluidState(above).isEmpty()) return;
        if (level.isClientSide) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            return;
        }
        if (!(level instanceof ServerLevel server)) return;
        Vec3 at = new Vec3(above.getX() + 0.5, above.getY() + 0.08, above.getZ() + 0.5);
        ItemStack one = stack.copyWithCount(1);
        ItemEntity laid = new ItemEntity(server, at.x, at.y, at.z, one);
        laid.setDeltaMovement(Vec3.ZERO);
        laid.setPickUpDelay(10);
        laid.setThrower(player);
        if (!server.addFreshEntity(laid)) return;
        if (!player.getAbilities().instabuild) stack.shrink(1);
        server.playSound(null, above, SoundEvents.ITEM_FRAME_PLACE, SoundSource.PLAYERS, 0.5f, 1.15f);
        GameplayLog.event(player, "interaction", "food laid item={} at={} surface={} drop={}",
                one.getItem(), above.toShortString(), surface.getBlock(), laid.getUUID());
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.CONSUME);
    }
}

package io.github.longshou.mcyukkuri.play;

import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;

/** A round toy in hand (yarn ball or glass marble): right-click a supported floor to set it down as a {@link RollingToyEntity}. */
public final class RollingToyItem extends Item {
    public RollingToyItem(Item.Properties properties) { super(properties); }

    @Override public InteractionResult useOn(UseOnContext context) {
        var level = context.getLevel();
        var clicked = context.getClickedPos();
        var spot = level.getBlockState(clicked).canBeReplaced() && level.getFluidState(clicked).isEmpty()
                ? clicked : clicked.relative(context.getClickedFace());
        var below = spot.below();
        var floor = level.getBlockState(below).getCollisionShape(level, below);
        if (floor.isEmpty() || !level.getBlockState(spot).canBeReplaced() || !level.getFluidState(spot).isEmpty()) {
            return InteractionResult.FAIL;
        }
        if (level.isClientSide) return InteractionResult.SUCCESS;
        var at = new Vec3(spot.getX() + .5, below.getY() + floor.max(Direction.Axis.Y), spot.getZ() + .5);
        var placed = RollingToyEntity.place((ServerLevel) level, context.getItemInHand().copyWithCount(1), at, Vec3.ZERO);
        if (placed == null) return InteractionResult.FAIL;
        var player = context.getPlayer();
        if (player == null || !player.getAbilities().instabuild) context.getItemInHand().shrink(1);
        return InteractionResult.CONSUME;
    }
}

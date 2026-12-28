package io.github.longshou.mcyukkuri.pet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Where a pointing player's finger rests on the ground. The server decides by it and the client draws its ring there, so both read this one ray. */
public final class PointingAim {
    private PointingAim() {}

    /** The stand spot under the crosshair, beside a wall it hits; null in open air and under a ceiling. */
    public static PointingMath.Spot spot(Player owner, double halfWidth) {
        if (!(owner.pick(PointingMath.POINT_REACH, 1, false) instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;
        var face = hit.getDirection();
        var at = hit.getLocation();
        var offset = PointingMath.offsetFromHit(at.x, at.y, at.z, face.getStepX(), face.getStepY(), face.getStepZ(), halfWidth);
        if (offset == null || face == Direction.UP) return offset;
        var level = owner.level();
        var probe = BlockPos.containing(offset.x(), offset.y(), offset.z());
        for (int down = 0; down <= 2; down++) {
            var check = probe.below(down);
            var shape = level.getBlockState(check).getCollisionShape(level, check);
            if (!shape.isEmpty()) return new PointingMath.Spot(offset.x(), check.getY() + shape.max(Direction.Axis.Y), offset.z());
        }
        return offset;
    }
}

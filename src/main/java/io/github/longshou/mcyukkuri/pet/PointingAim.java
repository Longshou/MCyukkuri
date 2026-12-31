package io.github.longshou.mcyukkuri.pet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import java.util.Comparator;

/** Where a pointing player's finger rests on the ground. The server decides by it and the client draws its ring there, so both read this one ray. */
public final class PointingAim {
    /** How near the finger's line or its resting place a small lying thing counts as the one that is meant (blocks). */
    private static final double MEANT = .35, AT_FINGER = .7;

    private PointingAim() {}

    /** The chest or barrel the finger rests on, or null. */
    static BlockPos box(Player owner) {
        return owner.pick(PointingMath.POINT_REACH, 1, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && Tidying.isBox(owner.level(), hit.getBlockPos()) ? hit.getBlockPos() : null;
    }

    /** The lying thing the finger rests on: the one its line passes, or the nearest at the place it points to; null when there is none. */
    static ItemEntity thing(Player owner, Vec3 spot) {
        var eye = owner.getEyePosition();
        var line = new AABB(eye, spot).inflate(1);
        return owner.level().getEntitiesOfClass(ItemEntity.class, line, thing -> thing.isAlive() && (thing.position().distanceTo(spot) <= AT_FINGER
                        || thing.getBoundingBox().inflate(MEANT).clip(eye, owner.pick(PointingMath.POINT_REACH, 1, false).getLocation()).isPresent()))
                .stream().min(Comparator.comparingDouble(thing -> thing.position().distanceToSqr(spot))).orElse(null);
    }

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

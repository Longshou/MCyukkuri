package io.github.longshou.mcyukkuri.life;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.entity.presentation.FaceRules;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.WeatherReaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/**
 * General recovery for a ground body stranded on an elevated ledge (fountain rim, wall top, narrow shelf):
 * after idling without progress while stalled, fleeing flood water, or hungry, it hops or slides down to a
 * safe dry lower landing within two blocks, and calls for help only when no safe drop exists.
 */
final class LedgeEscape {
    private static final int CHECK_EVERY = 40;
    private static final int HUNGRY_WAIT = 120;
    private static final int STALLED_WAIT = 240;
    private static final double MIN_DROP = 0.5;
    private static final double MAX_SAFE_DROP = 2.0;

    private final YukkuriEntity entity;
    private BlockPos anchor;
    private long anchorSince;
    private long nextTry;

    LedgeEscape(YukkuriEntity entity) {
        this.entity = entity;
    }

    void tick() {
        long now = entity.level().getGameTime();
        if (entity.tickCount % CHECK_EVERY != 0) return;
        if (!eligible()) {
            anchor = null;
            return;
        }
        BlockPos pos = entity.blockPosition();
        if (anchor == null || anchor.distSqr(pos) > 1) {
            anchor = pos.immutable();
            anchorSince = now;
            return;
        }
        long stayed = now - anchorSince;
        boolean navStalled = entity.getNavigation() instanceof YukkuriGroundNavigation nav && nav.isDone() && entity.getNavigation().isStuck();
        boolean flood = entity.status().reactions().weather().stage() == WeatherReaction.Stage.FLOOD;
        boolean hungry = entity.life().nutrition() < 40 && entity.life().mealTicks() == 0;
        if (!(hungry && stayed >= HUNGRY_WAIT || (navStalled || flood) && stayed >= STALLED_WAIT)) return;
        if (now < nextTry || !onLedge(pos)) return;

        nextTry = now + 80;
        Vec3 exit = findSafeDrop(pos);
        if (exit != null) {
            double drop = entity.getY() - exit.y;
            Vec3 toward = exit.subtract(entity.position()).multiply(1, 0, 1);
            double dist = toward.length();
            if (dist < 0.01) return;
            double speed = Math.min(BodyAbility.of(entity).hopSpeed(), Math.max(0.16, dist * 0.14));
            Vec3 horiz = toward.scale(speed / dist);
            // Hop over a lip for deeper drops; step/slide briskly for a 1-block rim.
            double lift = drop > 1.05 ? 0.30 : 0.18;
            String cause = drop > 1.05 ? "ledge_escape_hop" : "ledge_escape_slide";
            entity.getNavigation().stop();
            entity.getLookControl().setLookAt(exit.x, exit.y, exit.z);
            Motor.velocity(entity, new Vec3(horiz.x, Math.max(lift, entity.getDeltaMovement().y), horiz.z), cause);
            GameplayLog.limited(entity, "life", "ledge.escape", 160,
                    "{} from={} to={} drop={} stayed={} nutrition={}",
                    cause, entity.position(), exit, String.format(java.util.Locale.ROOT, "%.2f", drop), stayed, Math.round(entity.life().nutrition()));
            return;
        }
        // Last resort: trapped high with no safe landing within two blocks.
        entity.showReaction("cry", "afraid", FaceRules.Tier.MEDIUM);
        GameplayLog.limited(entity, "life", "ledge.help", 400,
                "stranded on ledge with no safe drop at={} stayed={} nutrition={}", pos.toShortString(), stayed, Math.round(entity.life().nutrition()));
    }

    private boolean eligible() {
        if (!entity.onGround() || entity.isPassenger() || entity.inert() || entity.coldStiff()
                || entity.life().isSleeping() || entity.isInWaterOrBubble()
                || entity.profile().dangerToYukkuri() || entity.life().mealTicks() > 0
                || Pin.predatorHeld(entity) != null) return false;
        return !entity.family().active() && !entity.woundComfort().active() && !entity.leafSwaddle().active();
    }

    /** True when at least two horizontal sides drop half a block or more below the current feet level. */
    private boolean onLedge(BlockPos pos) {
        double feetY = entity.getY();
        int drops = 0;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos side = pos.relative(dir);
            if (!entity.level().hasChunkAt(side)) continue;
            double top = surfaceTop(side, pos.getY());
            if (feetY - top >= MIN_DROP) drops++;
        }
        return drops >= 2;
    }

    private Vec3 findSafeDrop(BlockPos pos) {
        Vec3 best = null;
        double bestDist = Double.MAX_VALUE;
        for (int radius = 1; radius <= 2; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    BlockPos col = pos.offset(dx, 0, dz);
                    if (!entity.level().hasChunkAt(col)) continue;
                    double landingY = surfaceTop(col, pos.getY());
                    double drop = entity.getY() - landingY;
                    if (drop < MIN_DROP || drop > MAX_SAFE_DROP) continue;
                    Vec3 at = new Vec3(col.getX() + 0.5, landingY, col.getZ() + 0.5);
                    BlockPos landBlock = BlockPos.containing(at);
                    if (!entity.level().getFluidState(landBlock).isEmpty()) continue;
                    if (!entity.level().getFluidState(landBlock.below()).isEmpty()) continue;
                    if (!SurfaceApproach.supported(entity, at)) continue;
                    if (!entity.level().noCollision(entity, entity.getBoundingBox().move(at.subtract(entity.position())))) continue;
                    double d = entity.position().distanceToSqr(at);
                    if (d < bestDist) {
                        bestDist = d;
                        best = at;
                    }
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    private double surfaceTop(BlockPos column, int feetBlockY) {
        var level = entity.level();
        for (int y = feetBlockY; y >= feetBlockY - 3; y--) {
            BlockPos below = new BlockPos(column.getX(), y - 1, column.getZ());
            var shape = level.getBlockState(below).getCollisionShape(level, below);
            if (!shape.isEmpty()) {
                return below.getY() + shape.max(Direction.Axis.Y);
            }
        }
        return feetBlockY - 4.0;
    }
}

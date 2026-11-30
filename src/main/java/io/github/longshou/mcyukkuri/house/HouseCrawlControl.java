package io.github.longshou.mcyukkuri.house;

import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Motor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.Vec3;

/** Navigation retains its target and collision handling while the contact gait pauses. */
public final class HouseCrawlControl extends MoveControl {
    private final YukkuriEntity entity;
    private double lastRequestedSpeed;

    public double lastRequestedSpeed() { return lastRequestedSpeed; }

    public HouseCrawlControl(YukkuriEntity entity) {
        super(entity);
        this.entity = entity;
    }

    @Override public void tick() {
        // Direct goal movement uses this control too, after navigation has finished its last node.
        if (operation == Operation.MOVE_TO && entity.onGround() && !entity.isInWaterOrBubble()) {
            var dry = SurfaceApproach.dryAim(entity, new Vec3(wantedX, entity.getY(), wantedZ));
            wantedX = dry.x;
            wantedZ = dry.z;
        }
        boolean wanted = hasWanted();
        boolean moving = operation == Operation.MOVE_TO;
        // A body walks along its facing while it turns at its own rate: on a brink (part of it over water) it turns on the spot first,
        // or the old facing carries it off the edge before it faces its way.
        if (moving && entity.onGround() && !entity.isInWaterOrBubble() && SurfaceApproach.overWater(entity)) {
            float toward = (float) (Mth.atan2(wantedZ - entity.getZ(), wantedX - entity.getX()) * Mth.RAD_TO_DEG) - 90;
            if (Math.abs(Mth.wrapDegrees(toward - entity.yBodyRotO)) > Encounter.TURN_FIRST) {
                entity.setSpeed(0);
                Motor.face(entity, toward);
                return;
            }
        }
        double footTop = Double.NaN;
        boolean blockedByHigherTarget = false;
        if (moving) {
            BlockPos foot = entity.blockPosition();
            VoxelShape shape = entity.level().getBlockState(foot).getCollisionShape(entity.level(), foot);
            if (!shape.isEmpty()) footTop = shape.max(Direction.Axis.Y) + foot.getY();
            double dx = wantedX - entity.getX(), dz = wantedZ - entity.getZ();
            blockedByHigherTarget = wantedY - entity.getY() > entity.maxUpStep()
                    && dx * dx + dz * dz < Math.max(1.0F, entity.getBbWidth());
        }
        double requested = speedModifier;
        speedModifier = BodyAbility.groundModifier(entity, requested);
        // Vanilla consumes this value for both forward input and acceleration.
        if (moving || operation == Operation.JUMPING)
            speedModifier *= Math.sqrt(entity.species().stride(requested));
        super.tick();
        speedModifier = requested;
        // Low rims (nests) are crossed by ordinary step-up collision; vanilla would jump on every tick inside them.
        if (moving && operation == Operation.JUMPING && !Double.isNaN(footTop) && !blockedByHigherTarget) {
            double rise = footTop - entity.getY();
            if (rise > 0 && rise <= entity.maxUpStep()) {
                operation = Operation.WAIT;
                if (entity.getJumpControl() instanceof YukkuriJumpControl jump) jump.cancel();
            }
        }
        boolean crawl = wanted && operation != Operation.JUMPING && entity.onGround()
                && entity.canCrawlNow()
                && (!entity.childhood().canJump() || entity.body().footBurned() || entity.body().weak() || entity.house().wantsCrawl()
                || entity.life().wantsCrawl() || entity.treasure().wantsCrawl());
        // On a host's surface the host walk owns the crawl (Walk); here only the ground gait.
        if (!entity.isPassenger()) entity.syncCrawl(crawl);
        lastRequestedSpeed = moving && !crawl ? requested : 0;
        if (crawl) Motor.face(entity, entity.getYRot());
    }

    @Override protected float rotlerp(float from, float to, float maxTurn) {
        return Motor.turnYaw(entity, to);
    }
}

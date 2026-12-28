package io.github.longshou.mcyukkuri.house;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.geom.Gait;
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
    /** A direct step or a crawl shuffles over its last few centimetres ({@link Motor#ahead}): no turn for them. */
    private boolean shuffles;

    public double lastRequestedSpeed() { return lastRequestedSpeed; }

    public HouseCrawlControl(YukkuriEntity entity) {
        super(entity);
        this.entity = entity;
    }

    @Override public void tick() {
        // Direct goal movement uses this control too, after navigation has finished its last node.
        if (operation == Operation.MOVE_TO && entity.onGround() && !entity.isInWaterOrBubble()) {
            var dry = SurfaceApproach.shoreAim(entity, new Vec3(wantedX, entity.getY(), wantedZ));
            wantedX = dry.x;
            wantedZ = dry.z;
        }
        boolean wanted = hasWanted();
        boolean moving = operation == Operation.MOVE_TO;
        double footTop = Double.NaN, toward = Double.NaN, left = 0;
        boolean blockedByHigherTarget = false;
        if (moving) {
            BlockPos foot = entity.blockPosition();
            VoxelShape shape = entity.level().getBlockState(foot).getCollisionShape(entity.level(), foot);
            if (!shape.isEmpty()) footTop = shape.max(Direction.Axis.Y) + foot.getY();
            double dx = wantedX - entity.getX(), dz = wantedZ - entity.getZ();
            blockedByHigherTarget = wantedY - entity.getY() > entity.maxUpStep()
                    && dx * dx + dz * dz < Math.max(1.0F, entity.getBbWidth());
            left = Math.sqrt(dx * dx + dz * dz);
            if (speedModifier > 0 && dx * dx + dz * dz > MIN_SPEED_SQR) toward = Mth.atan2(dz, dx) * Mth.RAD_TO_DEG - 90;
        }
        double requested = speedModifier;
        shuffles = moving && left <= Walk.STAND_ARRIVED && (requested <= 0 || entity.isCrawling());
        speedModifier = BodyAbility.groundModifier(entity, requested);
        // Vanilla consumes this value for both forward input and acceleration.
        if (moving || operation == Operation.JUMPING)
            speedModifier *= Math.sqrt(entity.species().stride(requested));
        super.tick();
        speedModifier = requested;
        double facing = 1;
        if (!Double.isNaN(toward)) {
            Motor.stepped(entity);
            // A body goes where it faces: it steps out as far as it already faces its way and turns meanwhile, so a turn is a curve and not
            // a stop, and no point is circled.
            if (entity.onGround() && !entity.isInWaterOrBubble()) {
                double error = toward - entity.getYRot();
                facing = entity.horizontalCollision ? Gait.blockedFacingShare(error) : Gait.facingShare(error, left);
                entity.setSpeed((float) (entity.getSpeed() * facing));
            }
        }
        // Low rims (nests) are crossed by ordinary step-up collision; vanilla would jump on every tick inside them.
        // A direct Motor.step (requested == 0) drives horizontal motion itself and must not trigger vanilla's tall-shape jump (e.g. a waterer jar).
        // Nor does a body leap before it faces its leap.
        if (moving && operation == Operation.JUMPING && (facing < .6 || !blockedByHigherTarget
                && (requested == 0 || (!Double.isNaN(footTop) && footTop - entity.getY() > 0 && footTop - entity.getY() <= entity.maxUpStep())))) {
            operation = Operation.WAIT;
            if (entity.getJumpControl() instanceof YukkuriJumpControl jump) jump.cancel();
        }
        boolean crawl = wanted && operation != Operation.JUMPING && entity.onGround()
                && entity.canCrawlNow()
                && (!entity.childhood().canJump() || entity.body().footBurned() || entity.body().weak() || entity.house().wantsCrawl()
                || entity.life().wantsCrawl() || entity.treasure().wantsCrawl());
        // On a host's surface the host walk owns the crawl (Walk); here only the ground gait.
        if (!entity.isPassenger()) entity.syncCrawl(crawl);
        // Preserve the last gait pace across a 1-tick coast/re-path (requested == 0 while still moving); clear on crawl, new speed, or standstill.
        lastRequestedSpeed = crawl ? 0 : moving && requested > 0 ? requested
                : entity.getDeltaMovement().horizontalDistanceSqr() > 0.000001 ? lastRequestedSpeed : 0;
    }

    @Override protected float rotlerp(float from, float to, float maxTurn) {
        return shuffles ? from : Motor.swingYaw(entity, to);
    }
}

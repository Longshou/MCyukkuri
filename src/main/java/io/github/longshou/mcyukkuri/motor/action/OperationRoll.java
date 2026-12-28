package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.motor.geom.BodyRollMath;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Ground rolling pushed by a player after laying a body down (or directly), driven through the motor owner.
 * Respects rolling friction, slopes (downhill accelerates, uphill slows), gravity over drops and solid walls (stops cleanly
 * instead of grinding or slipping).
 */
public final class OperationRoll implements Action {
    public static final String ID = "operation_roll";
    private static final double PUSH_SPEED = 0.13;
    private static final double MAX_SPEED = 0.24;
    private static final double FRICTION = 0.96;
    private static final double AIR_DRAG = 0.99;
    private static final double STOP_SPEED = 0.01;
    private static final double GRAVITY = 0.08;
    private static final double STICK_DOWN = -0.08;
    /** Maximum step height a ground roll may climb (slabs/stairs fit; full 1-block walls block instead of invoking STEP_HEIGHT=1.0). */
    private static final double MAX_ROLL_STEP = 0.55;

    private final LivingEntity operator;
    private final float heading;
    private final int sign;
    private final Vec3 travelDir;
    private double speed = PUSH_SPEED;
    private double vy;
    private double prevY = Double.NaN;
    private double lastGroundY = Double.NaN;
    private boolean wasGrounded;
    private int ticks;
    private int blockedTicks;

    public OperationRoll(LivingEntity operator, float heading, int sign) {
        this.operator = operator;
        this.heading = heading;
        this.sign = sign >= 0 ? 1 : -1;
        double rad = Math.toRadians(heading);
        this.travelDir = new Vec3(-Math.sin(rad) * this.sign, 0, Math.cos(rad) * this.sign);
    }

    public OperationRoll(LivingEntity operator) {
        this(operator, BodyRollMath.headingYaw(operator.getLookAngle().x, operator.getLookAngle().z), 1);
    }

    public float heading() { return heading; }
    public int sign() { return sign; }

    @Override public String id() { return ID; }

    @Override public Feasibility check(YukkuriEntity body) {
        if (!body.isAlive() || body.isPassenger() || body.isInWaterOrBubble() || body.isOnFire())
            return Feasibility.of(Reason.NO_SUPPORT, 0, "roll_unsupported");
        if (!operator.isAlive() || operator.level() != body.level())
            return Feasibility.of(Reason.TARGET_GONE, 0, "operator_gone");
        return Feasibility.pass();
    }

    @Override public void start(YukkuriEntity body) {
        body.getNavigation().stop();
        prevY = body.getY();
        wasGrounded = body.onGround();
        lastGroundY = wasGrounded ? body.getY() : Double.NaN;
        vy = body.getDeltaMovement().y;
    }

    @Override public Progress tick(YukkuriEntity body) {
        if (!body.isAlive() || body.isPassenger() || body.isInWaterOrBubble() || body.isOnFire())
            return Outcome.of(Reason.NO_SUPPORT, 0, "roll_unsupported");
        if (!operator.isAlive() || operator.level() != body.level())
            return Outcome.of(Reason.TARGET_GONE, 0, "operator_gone");
        ticks++;
        if (Double.isNaN(prevY)) prevY = body.getY();
        boolean grounded = body.onGround();
        if (grounded) {
            double dy = body.getY() - prevY;
            if (!wasGrounded && !Double.isNaN(lastGroundY) && body.getY() < lastGroundY - 0.05) {
                speed = Math.min(MAX_SPEED, speed + Math.min(0.08, (lastGroundY - body.getY()) * 0.16));
            } else if (dy < -0.005) {
                speed = Math.min(MAX_SPEED, speed + Math.min(0.06, -dy * 0.35));
            } else if (dy > 0.005) {
                speed = Math.max(0.0, speed - dy * 0.45);
            } else {
                speed *= FRICTION;
            }
            lastGroundY = body.getY();
            vy = STICK_DOWN;
        } else {
            vy = Math.max(-0.78, (vy - GRAVITY) * 0.98);
            speed *= AIR_DRAG;
        }
        wasGrounded = grounded;
        prevY = body.getY();
        var step = travelDir.scale(speed);
        var box = body.getBoundingBox();
        boolean wallAhead = !body.level().noCollision(body, box.move(step.x, 0, step.z))
                && !body.level().noCollision(body, box.move(step.x, MAX_ROLL_STEP, step.z));
        if (wallAhead && speed > 0.015) {
            speed *= 0.2;
            if (++blockedTicks >= 2) return Outcome.of(Reason.NO_PROGRESS, speed, "hit_wall");
            return new Running(body.operations().rollRemaining(), TravelMode.CONSUMED);
        }
        var before = body.position();
        Motor.move(body, step.add(0, vy, 0), ID);
        double horizMoved = body.position().subtract(before).horizontalDistance();
        if (body.horizontalCollision && horizMoved < speed * 0.25 && speed > 0.015) {
            speed *= 0.2;
            if (++blockedTicks >= 2) return Outcome.of(Reason.NO_PROGRESS, speed, "hit_wall");
        } else {
            blockedTicks = 0;
        }
        if (body.onGround() && speed < STOP_SPEED && ticks >= 8) return new Outcome.Done("stopped");
        return new Running(body.operations().rollRemaining(), TravelMode.CONSUMED);
    }

    @Override public String startDetail() {
        return "operator=" + operator.getUUID() + " heading=" + Math.round(heading) + " sign=" + sign;
    }
}

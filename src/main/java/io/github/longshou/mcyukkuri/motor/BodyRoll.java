package io.github.longshou.mcyukkuri.motor;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.component.SyncSlot;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.motor.geom.BodyRollMath;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * Shared server-authoritative body roll and knock-tumble controller.
 *
 * <p>Serves both player-driven rolling ({@link io.github.longshou.mcyukkuri.interaction.OperationLife.Pose#ROLL}) and
 * physical knock-tumbles (e.g. {@link io.github.longshou.mcyukkuri.predator.PredatorPlay} wing swats):
 * axis-aligned rolling along the true world travel heading, airborne tumble spin, soft-bun landing squash and small
 * first-contact rebound, ground roll-out, and a smooth damped righting settle onto the nearest upright multiple of 360°
 * with zero snap discontinuity.
 */
public final class BodyRoll {
    /** Compact synced snapshot for 60 FPS client interpolation; empty when inactive. */
    public static final SyncSlot<CompoundTag> STATE = new SyncSlot<>(EntityDataSerializers.COMPOUND_TAG, CompoundTag::new);

    private enum Mode { NONE, OPERATION, KNOCK_TUMBLE, SETTLING }

    private final YukkuriEntity entity;
    private Mode mode = Mode.NONE;
    private boolean knockOrigin;
    private String cause = "";
    private float angle;
    private float prevAngle;
    private float heading;
    private float angularVel;
    private float squash = 1f;
    private float squashVel;
    private double rollSpeed;
    private double prevVy;
    private Vec3 prevPos = Vec3.ZERO;
    private boolean wasOnGround;
    private int ticks;
    private int groundRollTicks;
    private int bounces;
    private float settleStart;
    private float settleTarget;
    private int settleTick;
    private int settleDuration;

    public BodyRoll(YukkuriEntity entity) {
        this.entity = entity;
    }

    /** True while rolling, tumbling, or smoothly righting back to upright. */
    public boolean active() { return mode != Mode.NONE; }

    /** True while in a physical knock-tumble or its righting tail (pauses flee steering and walk/run clips). */
    public boolean tumbling() { return mode == Mode.KNOCK_TUMBLE || (mode == Mode.SETTLING && knockOrigin); }

    /** Current cumulative forward roll angle in degrees. */
    public float angle() { return angle; }

    /** Current world roll heading yaw in degrees. */
    public float heading() { return heading; }

    /**
     * Begin a physical knock-tumble along the horizontal component of {@code launch} (airborne spin, first landing
     * squash/bounce, decaying ground roll-out, and damped upright settle).
     */
    public void startKnockTumble(Vec3 launch, String cause) {
        if (entity.level().isClientSide || !entity.isAlive() || entity.body().dying()) return;
        if (entity.isInWaterOrBubble() || entity.isPassenger()) return;
        double horiz = launch == null ? 0.0 : Math.hypot(launch.x, launch.z);
        float nextHeading = horiz > 1e-4 ? BodyRollMath.headingYaw(launch.x, launch.z) : entity.getYRot();
        boolean continuing = mode != Mode.NONE;
        this.mode = Mode.KNOCK_TUMBLE;
        this.knockOrigin = true;
        this.cause = cause == null ? "" : cause;
        this.heading = nextHeading;
        if (!continuing) {
            this.angle = 0f;
            this.prevAngle = 0f;
        }
        this.angularVel = BodyRollMath.airSpinRate(horiz, entity.getBbWidth());
        this.rollSpeed = Math.min(0.38, Math.max(0.14, horiz * 0.45));
        this.prevVy = launch == null ? 0.0 : launch.y;
        this.prevPos = entity.position();
        this.wasOnGround = false;
        this.ticks = 0;
        this.groundRollTicks = 0;
        this.bounces = 0;
        this.squash = 1.0f;
        this.squashVel = -0.04f;
        entity.getNavigation().stop();
        GameplayLog.event(entity, "motor", "body tumble started cause={} heading={} speed={} airSpin={}",
                this.cause, Math.round(heading), String.format(Locale.ROOT, "%.3f", horiz),
                String.format(Locale.ROOT, "%.1f", angularVel));
        sync();
    }

    /** Drive one tick of player-operated rolling ({@code OperationLife.Pose.ROLL}) along world heading {@code headingYaw}. */
    public void driveOperationRoll(float headingYaw, float deltaAngle, boolean onGround) {
        if (entity.level().isClientSide) return;
        if (mode != Mode.OPERATION) {
            mode = Mode.OPERATION;
            knockOrigin = false;
            cause = "operation_roll";
            ticks = 0;
            bounces = 0;
            if (Math.abs(angle) < 1e-3f) {
                angle = 0f;
                prevAngle = 0f;
            }
        }
        ticks++;
        heading = headingYaw;
        prevAngle = angle;
        angle += deltaAngle;
        angularVel = deltaAngle;
        squash = onGround
                ? 0.965f - 0.02f * (float) Math.abs(Math.sin(Math.toRadians(angle)))
                : 1.0f;
        squashVel = 0f;
        sync();
    }

    /** Smoothly ease from the current roll angle to the nearest upright multiple of 360° instead of snapping. */
    public void beginSettle() {
        if (mode == Mode.NONE || mode == Mode.SETTLING) return;
        mode = Mode.SETTLING;
        settleStart = angle;
        settleTarget = BodyRollMath.nearestUprightTarget(angle, angularVel);
        settleDuration = BodyRollMath.settleDuration(settleStart, settleTarget);
        settleTick = 0;
        angularVel = 0f;
        sync();
    }

    /** Immediately clear roll state (death, removal, water entry, predator hold, or clean settle completion). */
    public void stop(String reason) {
        if (mode == Mode.NONE) return;
        if (knockOrigin) {
            GameplayLog.event(entity, "motor", "body tumble settled cause={} reason={} ticks={} turns={} bounces={}",
                    cause, reason, ticks, String.format(Locale.ROOT, "%.2f", Math.abs(angle) / 360f), bounces);
        }
        mode = Mode.NONE;
        knockOrigin = false;
        cause = "";
        angle = prevAngle = heading = angularVel = 0f;
        squash = 1f;
        squashVel = 0f;
        rollSpeed = prevVy = 0;
        ticks = groundRollTicks = bounces = settleTick = settleDuration = 0;
        entity.syncComponentData(STATE, new CompoundTag());
    }

    public void tick() {
        if (!(entity.level() instanceof ServerLevel) || mode == Mode.NONE) return;
        if (!entity.isAlive() || entity.body().dying() || entity.isInWaterOrBubble() || entity.isOnFire()
                || entity.isPassenger() || Pin.heldTicks(entity) >= 0 || ParentCarry.predatorHeldTicks(entity) >= 0) {
            stop("interrupted");
            return;
        }
        if (mode == Mode.OPERATION) {
            if (!entity.contactPose().equals("ROLL")) beginSettle();
            return;
        }
        if (mode == Mode.KNOCK_TUMBLE) {
            tickKnockTumble();
            return;
        }
        tickSettle();
    }

    private void tickKnockTumble() {
        ticks++;
        prevAngle = angle;
        Vec3 pos = entity.position();
        double moved = pos.subtract(prevPos).horizontalDistance();
        boolean grounded = entity.onGround();
        var sq = BodyRollMath.stepSquashSpring(squash, squashVel);
        squash = sq.squash();
        squashVel = sq.velocity();

        if (!grounded) {
            angle += angularVel;
            angularVel = BodyRollMath.decayAirSpin(angularVel);
            prevVy = Math.min(prevVy, entity.getDeltaMovement().y);
            double hv = entity.getDeltaMovement().horizontalDistance();
            if (hv > 0.04) rollSpeed = Math.min(0.36, hv * 0.65);
            if (ticks >= 36) beginSettle();
            wasOnGround = false;
            prevPos = pos;
            sync();
            return;
        }

        // First touch down after airborne flight: bun impact squash and optional small rebound bounce.
        if (!wasOnGround) {
            double impact = Math.max(0.12, -prevVy);
            squash = Math.min(squash, BodyRollMath.impactSquash(impact));
            squashVel = -0.03f;
            float bounceY = BodyRollMath.bounceUpSpeed(impact, bounces);
            bounces++;
            if (bounceY > 0f && rollSpeed > 0.08 && ticks < 18 && !entity.horizontalCollision) {
                rollSpeed = Math.min(0.28, rollSpeed * 0.72);
                double rad = Math.toRadians(heading);
                Motor.takeoff(entity, new Vec3(-Math.sin(rad) * rollSpeed, bounceY, Math.cos(rad) * rollSpeed), "body_tumble_bounce");
                angularVel = Math.max(12f, BodyRollMath.tumbleGroundRollDelta(rollSpeed, entity.getBbWidth()));
                angle += angularVel;
                wasOnGround = false;
                prevVy = bounceY;
                prevPos = pos;
                sync();
                return;
            }
        }

        // Ground roll-out with smooth horizontal decay; stops cleanly on wall collision.
        groundRollTicks++;
        if (entity.horizontalCollision) {
            squash = Math.min(squash, 0.86f);
            squashVel = -0.02f;
            wasOnGround = true;
            prevPos = pos;
            prevVy = 0;
            beginSettle();
            return;
        }
        if (rollSpeed > 0.035 && groundRollTicks <= 12) {
            rollSpeed *= 0.80;
            double rad = Math.toRadians(heading);
            Motor.velocity(entity, new Vec3(-Math.sin(rad) * rollSpeed, entity.getDeltaMovement().y, Math.cos(rad) * rollSpeed), "body_tumble_roll");
        }
        float delta = BodyRollMath.tumbleGroundRollDelta(Math.max(moved, rollSpeed * 0.75), entity.getBbWidth());
        angle += delta;
        angularVel = delta;
        wasOnGround = true;
        prevPos = pos;
        prevVy = 0;
        if (rollSpeed <= 0.04 || groundRollTicks >= 12 || ticks >= 34) {
            beginSettle();
            return;
        }
        sync();
    }

    private void tickSettle() {
        ticks++;
        settleTick++;
        prevAngle = angle;
        float u = Math.min(1f, (float) settleTick / Math.max(1, settleDuration));
        angle = BodyRollMath.settleAngle(settleStart, settleTarget, u);
        var sq = BodyRollMath.stepSquashSpring(squash, squashVel);
        squash = sq.squash();
        squashVel = sq.velocity();
        if (settleTick >= settleDuration && ((Math.abs(squash - 1f) < 0.008f && Math.abs(squashVel) < 0.008f)
                || settleTick >= settleDuration + 6)) {
            stop("upright");
            return;
        }
        sync();
    }

    private void sync() {
        var tag = new CompoundTag();
        tag.putBoolean("On", true);
        tag.putFloat("A", angle);
        tag.putFloat("P", prevAngle);
        tag.putFloat("H", heading);
        tag.putFloat("S", squash);
        entity.syncComponentData(STATE, tag);
    }
}

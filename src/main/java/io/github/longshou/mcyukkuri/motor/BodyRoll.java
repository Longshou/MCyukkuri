package io.github.longshou.mcyukkuri.motor;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.component.SyncSlot;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.motor.action.Pin;
import io.github.longshou.mcyukkuri.motor.geom.Ballistic;
import io.github.longshou.mcyukkuri.motor.geom.BodyRollMath;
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
 * external knock-downs (e.g. {@link io.github.longshou.mcyukkuri.predator.PredatorPlay} wing swats):
 * axis-aligned rolling along the true world travel heading; for a knock-down, an airborne tumble aimed at the supine pose at
 * relative yaw 180 (face up, base toward the body's facing), a grounded settle onto that pose, then the authored
 * sequence (supine slide, N-1 failed struggle cycles chosen from the body's stats, the successful get-up, and the braid
 * straightening a wide hat the lying body pushed back). A player-driven
 * roll still settles to the nearest upright multiple of 360°.
 */
public final class BodyRoll {
    /** Compact synced snapshot for 60 FPS client interpolation; empty when inactive. */
    public static final SyncSlot<CompoundTag> STATE = new SyncSlot<>(EntityDataSerializers.COMPOUND_TAG, CompoundTag::new);

    private enum Mode { NONE, OPERATION, KNOCK_TUMBLE, KNOCK_SETTLE, SETTLING, SUPINE }
    private enum Supine { SLIDE, STRUGGLE, GETUP, STRAIGHTEN }

    /** Supine slide speed decay per tick (the server owns the ground travel; the clip rests by 0.90 s). */
    private static final double SLIDE_FRICTION = 0.80;
    /** Below this horizontal speed (blocks/tick) the slide has stopped. */
    private static final double SLIDE_STOP = 0.01;
    /** Hard bound on the airborne/settle approach so a knocked body can never stay in it forever. */
    private static final int KNOCK_MAX_TICKS = 120;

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
    private int ticks;
    private int bounces;
    private float settleStart;
    private float settleTarget;
    private int settleTick;
    private int settleDuration;
    private float knockYawTarget;
    private int attempts;
    private Supine supine;
    private int supineTicks;
    private int struggleTicks;

    public BodyRoll(YukkuriEntity entity) {
        this.entity = entity;
    }

    /** True while rolling, tumbling, settling, or in a supine knock-down. */
    public boolean active() { return mode != Mode.NONE; }

    /** True while a knocked body is tumbling, settling onto its back, or getting up (pauses flee steering and walk/run clips). */
    public boolean tumbling() {
        return mode == Mode.KNOCK_TUMBLE || mode == Mode.KNOCK_SETTLE || mode == Mode.SUPINE
                || (mode == Mode.SETTLING && knockOrigin);
    }

    /**
     * True while a knocked body lies on its back (settling onto it, sliding, struggling or getting up): its own walking
     * input is dead, only the hit's slide impulse and outside forces move it.
     */
    public boolean lying() { return mode == Mode.KNOCK_SETTLE || mode == Mode.SUPINE; }

    /** Current cumulative forward roll angle in degrees. */
    public float angle() { return angle; }

    /** Current world roll heading yaw in degrees. */
    public float heading() { return heading; }

    /**
     * Launch only if the body can still tumble at contact. Returns the actual launch or null if refused.
     * Begin an external knock-down along the sweep: airborne tumble toward the supine
     * pose, a grounded settle that finishes the visible turn and body yaw, then the supine slide, stat-chosen struggle
     * cycles and get-up. The attempt count N is drawn once here and never re-rolled during the sequence.
     */
    public Vec3 startKnockTumble(YukkuriEntity from, Vec3 sweep, String cause) {
        if (entity.level().isClientSide || !entity.isAlive() || entity.body().dying()) return null;
        if (entity.isInWaterOrBubble() || entity.isPassenger()) return null;
        Vec3 launch = Motor.toss(from, entity, sweep, cause);
        if (mode == Mode.SUPINE) entity.releaseKnockdown();
        boolean continuing = mode != Mode.NONE && mode != Mode.OPERATION;
        double horiz = launch.horizontalDistance();
        float nextHeading = horiz > 1e-4 ? BodyRollMath.headingYaw(launch.x, launch.z) : entity.getYRot();
        this.mode = Mode.KNOCK_TUMBLE;
        this.knockOrigin = true;
        this.cause = cause == null ? "" : cause;
        this.heading = nextHeading;
        this.knockYawTarget = BodyRollMath.wrapDegrees(nextHeading + 180f);
        if (!continuing) this.angle = 0f;
        this.prevAngle = this.angle;
        this.settleTarget = BodyRollMath.supineTarget(this.angle);
        var temperament = entity.life().personality().temperament();
        float roll = entity.getRandom().nextFloat();
        double might = entity.species().traits().might();
        double health = entity.body().healthRatio();
        double energy = entity.life().energy() / 100.0;
        double timid = temperament.timid();
        double whiny = temperament.attached();
        this.attempts = BodyRollMath.knockdownAttempts(roll, might, health, energy, timid, whiny);
        double airTicks = Math.max(1.0, Math.ceil(Ballistic.airTicks(launch.y, 0)));
        this.angularVel = this.settleTarget > this.angle
                ? BodyRollMath.knockSpinRate(this.settleTarget - this.angle, airTicks) : 0f;
        this.rollSpeed = Math.min(0.38, Math.max(0.14, horiz * 0.45));
        this.ticks = 0;
        this.bounces = 0;
        this.squash = 1.0f;
        this.squashVel = -0.04f;
        this.supine = null;
        this.supineTicks = 0;
        this.struggleTicks = 0;
        this.settleTick = 0;
        this.settleDuration = 0;
        entity.getNavigation().stop();
        Motor.face(entity, knockYawTarget);
        GameplayLog.event(entity, "motor",
                "body tumble started cause={} heading={} speed={} airSpin={} attempts={} might={} health={} energy={} timid={} whiny={} roll={}",
                this.cause, Math.round(heading), String.format(Locale.ROOT, "%.3f", horiz),
                String.format(Locale.ROOT, "%.1f", angularVel), attempts,
                String.format(Locale.ROOT, "%.2f", might), String.format(Locale.ROOT, "%.2f", health),
                String.format(Locale.ROOT, "%.2f", energy), String.format(Locale.ROOT, "%.2f", timid),
                String.format(Locale.ROOT, "%.2f", whiny), String.format(Locale.ROOT, "%.2f", roll));
        sync();
        return launch;
    }

    /**
     * Begin a player-operated roll at an exact starting angle (90° when handed over from {@code SUPINE}, 0° from standing)
     * so frame 0 matches the prior orientation with zero snap.
     */
    public void startOperationRoll(float headingYaw, float startAngle) {
        if (entity.level().isClientSide) return;
        if (mode == Mode.SUPINE) entity.releaseKnockdown();
        mode = Mode.OPERATION;
        knockOrigin = false;
        cause = "operation_roll";
        ticks = 0;
        bounces = 0;
        supine = null;
        heading = headingYaw;
        angle = prevAngle = startAngle;
        angularVel = 0f;
        squash = 1f;
        squashVel = 0f;
        sync();
    }

    /** Drive one tick of player-operated rolling ({@code OperationLife.Pose.ROLL}) along world heading {@code headingYaw}. */
    public void driveOperationRoll(float headingYaw, float deltaAngle, boolean onGround) {
        if (entity.level().isClientSide) return;
        if (mode != Mode.OPERATION) {
            if (mode == Mode.SUPINE) entity.releaseKnockdown();
            mode = Mode.OPERATION;
            knockOrigin = false;
            cause = "operation_roll";
            ticks = 0;
            bounces = 0;
            supine = null;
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

    /** Immediately clear roll state (death, removal, water entry, predator hold, interruption, or clean completion). */
    public void stop(String reason) {
        if (mode == Mode.NONE) return;
        if (knockOrigin) {
            GameplayLog.event(entity, "motor", "body tumble settled cause={} reason={} ticks={} turns={} bounces={}",
                    cause, reason, ticks, String.format(Locale.ROOT, "%.2f", Math.abs(angle) / 360f), bounces);
        } else if ("operation_roll".equals(cause)) {
            GameplayLog.event(entity, "motor", "operation roll settled reason={} ticks={} angle={} turns={}",
                    reason, ticks, Math.round(angle), String.format(Locale.ROOT, "%.2f", angle / 360f));
        }
        boolean wasSupine = mode == Mode.SUPINE;
        mode = Mode.NONE;
        knockOrigin = false;
        cause = "";
        angle = prevAngle = heading = angularVel = 0f;
        squash = 1f;
        squashVel = 0f;
        rollSpeed = 0;
        ticks = bounces = settleTick = settleDuration = 0;
        settleStart = settleTarget = knockYawTarget = 0f;
        attempts = 0;
        supine = null;
        supineTicks = 0;
        struggleTicks = 0;
        if (wasSupine) entity.releaseKnockdown();
        entity.syncComponentData(STATE, new CompoundTag());
    }

    public void tick() {
        if (!(entity.level() instanceof ServerLevel) || mode == Mode.NONE) return;
        if (!entity.isAlive() || entity.body().dying() || entity.isInWaterOrBubble() || entity.isOnFire()
                || entity.isPassenger() || Pin.heldTicks(entity) >= 0 || ParentCarry.predatorHeldTicks(entity) >= 0) {
            stop("interrupted");
            return;
        }
        switch (mode) {
            case OPERATION -> {
                if (!entity.contactPose().equals("ROLL")) beginSettle();
            }
            case KNOCK_TUMBLE -> tickKnockTumble();
            case KNOCK_SETTLE -> tickKnockSettle();
            case SETTLING -> tickSettle();
            case SUPINE -> tickSupine();
            case NONE -> {}
        }
    }

    private void tickKnockTumble() {
        ticks++;
        prevAngle = angle;
        Motor.face(entity, knockYawTarget);
        var sq = BodyRollMath.stepSquashSpring(squash, squashVel);
        squash = sq.squash();
        squashVel = sq.velocity();
        if (!entity.onGround()) {
            angle += angularVel;
            angularVel = BodyRollMath.decayAirSpin(angularVel);
            double hv = entity.getDeltaMovement().horizontalDistance();
            if (hv > 0.04) rollSpeed = Math.min(0.38, Math.max(rollSpeed, hv));
            if (ticks >= 36) {
                beginKnockSettle();
                return;
            }
            sync();
            return;
        }
        beginKnockSettle();
    }

    /** Finish the visible turn onto the back, the body yaw and the squash exactly on the ground before handing off. */
    private void beginKnockSettle() {
        if (mode == Mode.KNOCK_SETTLE) return;
        mode = Mode.KNOCK_SETTLE;
        settleStart = angle;
        settleTick = 0;
        angularVel = 0f;
        int angleTicks = Math.abs(settleTarget - settleStart) < 0.01f
                ? 1 : BodyRollMath.settleDuration(settleStart, settleTarget);
        if (Math.abs(settleTarget - settleStart) < 0.01f) {
            angle = settleStart = settleTarget;
        }
        double yawError = Math.abs(BodyRollMath.wrapDegrees(knockYawTarget - entity.bodyYaw()));
        double turn = Math.max(1.0, BodyAbility.of(entity).turnRate());
        int yawTicks = (int) Math.ceil(yawError / turn);
        settleDuration = Math.max(angleTicks, yawTicks);
        sync();
    }

    private void tickKnockSettle() {
        ticks++;
        settleTick++;
        Motor.face(entity, knockYawTarget);
        prevAngle = angle;
        float u = Math.min(1f, (float) settleTick / Math.max(1, settleDuration));
        angle = BodyRollMath.settleAngle(settleStart, settleTarget, u);
        var sq = BodyRollMath.stepSquashSpring(squash, squashVel);
        squash = sq.squash();
        squashVel = sq.velocity();
        boolean yawAligned = Math.abs(BodyRollMath.wrapDegrees(knockYawTarget - entity.bodyYaw())) < 1e-3f;
        boolean squashSettled = (Math.abs(squash - 1f) < 0.008f && Math.abs(squashVel) < 0.008f)
                || settleTick >= settleDuration + 6;
        if (settleTick >= settleDuration && yawAligned && squashSettled && entity.onGround()) {
            angle = prevAngle = settleTarget;
            squash = 1f;
            squashVel = 0f;
            startSupineSlide();
            return;
        }
        if (ticks >= KNOCK_MAX_TICKS) {
            stop("timeout");
            return;
        }
        sync();
    }

    /** Hand over to the authored supine slide at the exact matching pose: the clip now owns the lying orientation. */
    private void startSupineSlide() {
        mode = Mode.SUPINE;
        supine = Supine.SLIDE;
        supineTicks = 0;
        struggleTicks = 0;
        angle = prevAngle = settleTarget;
        entity.syncComponentData(STATE, new CompoundTag());
        entity.holdKnockdown(YukkuriAction.SUPINE_SLIDE);
        applySlideVelocity();
        GameplayLog.event(entity, "motor", "body supine slide start cause={} attempts={} angle={} yaw={} speed={}",
                cause, attempts, Math.round(settleTarget), Math.round(knockYawTarget),
                String.format(Locale.ROOT, "%.3f", rollSpeed));
    }

    private void tickSupine() {
        ticks++;
        supineTicks++;
        entity.getNavigation().stop();
        switch (supine) {
            case SLIDE -> {
                slideStep();
                if (supineTicks >= ClipMarkers.of(YukkuriAction.SUPINE_SLIDE.id()).length()) {
                    if (attempts > 1) beginStruggle();
                    else beginGetup();
                }
            }
            case STRUGGLE -> {
                if (supineTicks >= struggleTicks) beginGetup();
            }
            case GETUP -> {
                if (supineTicks >= ClipMarkers.of(YukkuriAction.SUPINE_GETUP.id()).length()) {
                    if (hatPushedBack()) beginStraighten();
                    else stop("recovered");
                }
            }
            case STRAIGHTEN -> {
                // She is upright again: a hit is felt at once, and the braid does not go on pulling at a hat that is gone.
                if (!hatPushedBack() || entity.hurtTime > 0) stop("interrupted");
                else if (supineTicks >= ClipMarkers.of(YukkuriAction.HAT_STRAIGHTEN.id()).length()) stop("recovered");
            }
        }
    }

    private void slideStep() {
        if (entity.horizontalCollision || rollSpeed <= SLIDE_STOP) {
            rollSpeed = 0;
            return;
        }
        rollSpeed *= SLIDE_FRICTION;
        if (rollSpeed <= SLIDE_STOP) {
            rollSpeed = 0;
            return;
        }
        applySlideVelocity();
    }

    private void applySlideVelocity() {
        double rad = Math.toRadians(heading);
        Motor.velocity(entity, new Vec3(-Math.sin(rad) * rollSpeed, entity.getDeltaMovement().y, Math.cos(rad) * rollSpeed),
                "supine_slide");
    }

    private void beginStruggle() {
        supine = Supine.STRUGGLE;
        supineTicks = 0;
        struggleTicks = ClipMarkers.of(YukkuriAction.SUPINE_STRUGGLE.id()).length() * (attempts - 1);
        entity.holdKnockdown(YukkuriAction.SUPINE_STRUGGLE);
        GameplayLog.event(entity, "motor", "body supine struggle start cause={} attempts={} failed={} ticks={}",
                cause, attempts, attempts - 1, struggleTicks);
    }

    private void beginGetup() {
        supine = Supine.GETUP;
        supineTicks = 0;
        entity.holdKnockdown(YukkuriAction.SUPINE_GETUP);
        GameplayLog.event(entity, "motor", "body supine getup start cause={} attempts={} failed={}",
                cause, attempts, attempts - 1);
    }

    /** The wide prop hat is rolled back over the crown while its wearer lies on it (pose/Overlays.basinHat); a fitted hat stays put. */
    private boolean hatPushedBack() { return entity.life().custody().worn() && entity.subspeciesKind().hatProp() != null; }

    private void beginStraighten() {
        supine = Supine.STRAIGHTEN;
        supineTicks = 0;
        entity.holdKnockdown(YukkuriAction.HAT_STRAIGHTEN);
        GameplayLog.event(entity, "motor", "body hat straighten start cause={}", cause);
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

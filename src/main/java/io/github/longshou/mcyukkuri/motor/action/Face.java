package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.MotionPose;
import io.github.longshou.mcyukkuri.motor.MotorOwner;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.surface.Floor;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import java.util.Locale;
import net.minecraft.util.Mth;

/** Turn on the spot to face {@code yaw}: at most the ability's turn rate a tick through {@link Motor#face}, so no caller keeps a turn budget, and any owner may replace it. */
public final class Face implements Action {
    public static final String ID = "face";
    /** The remaining angle that counts as arrived (degrees); a caller re-aiming must use the same threshold. */
    public static final double FACE_ARRIVED = 3;
    private static final float AWAY_SETTLED = 25f;

    /** Shared body turn away from {@code from} (or {@code degrees} off the current facing when null), at this body's turn rate. */
    public static boolean turnAway(YukkuriEntity body, Entity from, float degrees, String ownerId) {
        int side = (body.getUUID().hashCode() & 1) == 0 ? 1 : -1;
        float target;
        if (from != null && from.distanceToSqr(body) > 1e-4) {
            float straightAway = SurfaceApproach.yaw(from.position(), body.position());
            float offset = Math.max(0f, 180f - Math.abs(degrees));
            target = straightAway + side * offset;
            if (Math.abs(Mth.wrapDegrees(target - body.yBodyRot)) < AWAY_SETTLED) return false;
        } else {
            target = body.yBodyRot + side * degrees;
        }
        var turn = new Face(target);
        return body.motor().run(new MotorOwner() {
            @Override public String ownerId() { return ownerId; }
            @Override public boolean active() { return body.motor().current() == turn; }
        }, turn);
    }

    private float yaw;
    private final double tolerance;
    private double turnRate;
    private long startTick;
    /** The stroke clip she turns the hull with this tick (Paddle.strokeClip), or null while she turns on her seat. */
    private String hullStroke;
    /** Hull-turn fallback: consecutive ticks without the remaining angle closing, and the least it has been. */
    private int stalled;
    private double bestLeft = Double.MAX_VALUE;
    private static final int HULL_STALL = 8;
    private static final double HULL_GAIN = .5;

    public Face(float yaw) { this(yaw, FACE_ARRIVED); }

    public Face(float yaw, double tolerance) {
        this.yaw = yaw;
        this.tolerance = tolerance;
    }

    /** The yaw of this action, so a caller can tell whether the motor already turns where it wants. */
    public float target() { return yaw; }
    double tolerance() { return tolerance; }
    /** Update a drifting target heading in place without discarding stall progress on a moving host. */
    void retarget(float yaw) { this.yaw = yaw; }

    @Override public String id() { return ID; }

    @Override public Feasibility check(YukkuriEntity body) {
        turnRate = BodyAbility.of(body).turnRate();
        return Feasibility.pass();
    }

    @Override public void start(YukkuriEntity body) {
        turnRate = BodyAbility.of(body).turnRate();
        startTick = body.level().getGameTime();
    }

    /** Whether the turn to this yaw is admitted where the body stands (what {@link #tick} steps through, nothing
     *  written): on a host, the riders leave it room at the end of the turn, or the controlling captain's paddle can swing the hull. */
    public static boolean admitted(YukkuriEntity body, float yaw) {
        double left = Mth.wrapDegrees(yaw - body.yBodyRot);
        if (Math.abs(left) <= FACE_ARRIVED || BodyAbility.of(body).turnRate() <= 0 || !(Attach.of(body) instanceof AttachState.OnHost on)) return true;
        var host = on.host();
        return Floor.canTurn(host, body, (float) left)
                || host.entity().getControllingPassenger() == body && Paddle.toolCheck(body, host).ok();
    }

    @Override public MotionPose pose() {
        return hullStroke != null ? new MotionPose(hullStroke, startTick, true) : MotionPose.NONE;
    }
    @Override public Progress tick(YukkuriEntity body) {
        hullStroke = null;
        double left = Mth.wrapDegrees(yaw - body.yBodyRot);
        if (Math.abs(left) <= tolerance)
            return new Outcome.Done(String.format(Locale.ROOT, "yaw=%.1f", body.yBodyRot));
        // Another explicit turn already claimed body yaw this tick: do not write a second direction in travel().
        if (body.motor().facedThisTick()) return new Running(Math.abs(left), TravelMode.PASS);
        // One that gives way turns to where it steps: its own turn waits, as a walk does.
        if (body.getNavigation() instanceof YukkuriGroundNavigation ground && ground.yielding()) return new Running(Math.abs(left), TravelMode.PASS, true);
        double step = Math.min(Math.abs(left), turnRate);
        float turn = (float) Math.copySign(step, left);
        if (step > 0 && Attach.of(body) instanceof AttachState.OnHost on) {
            if (Floor.turn(on.host(), body, turn) == 0) {
                var host = on.host();
                if (host.entity().getControllingPassenger() != body || !Paddle.toolCheck(body, host).ok()
                        || !host.thrust(body, Vec3.ZERO, turn)) return Outcome.of(Reason.NO_ROOM, 0, "turn:riders");
                // The hull turn she falls back on is held by the bank (or a hull beside it): an angle that does not close is a
                // geometry refusal at once, not a stall the watchdog ends 40 ticks later.
                if (Math.abs(left) < bestLeft - HULL_GAIN) { bestLeft = Math.abs(left); stalled = 0; } else stalled++;
                if (stalled >= HULL_STALL) return Outcome.of(Reason.NO_SUPPORT, 0, "turn:blocked");
                body.life().spendEnergy(Paddle.cost(body, host));
                hullStroke = Paddle.strokeClip(body, host);
                GameplayLog.limited(body, "hat", "turn_hull", 100, "turn via_hull body={} step={}", body.getUUID(), turn);
            } else { stalled = 0; bestLeft = Double.MAX_VALUE; }
        } else if (step > 0) Motor.face(body, body.yBodyRot + turn);
        // The remaining angle is the progress: a body whose turn rate is zero never reports progress and the watchdog ends it.
        return new Running(Math.abs(left), TravelMode.CONSUMED);
    }

    @Override public String startDetail() {
        return String.format(Locale.ROOT, "to=%.1f turnRate=%.1f", yaw, turnRate);
    }
}

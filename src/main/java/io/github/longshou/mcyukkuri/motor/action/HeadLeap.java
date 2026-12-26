package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotionPose;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.motor.geom.ArcSolver;
import io.github.longshou.mcyukkuri.motor.geom.Ballistic;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.motor.surface.SeatTarget;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * A young on its parent's head leaps off it onto a seat of the hull she rides: the hop's own wind-up, a free ballistic flight that
 * is aimed each tick at where the seat is by then (the hull moves under it), and the hop's landing, ending seated on the seat with
 * the facing the caller names. The head has no way off for a young by itself otherwise, so this is its own hop from there; it
 * starts only while the seat is a free place for it and never leaves the head before that is read again at the take-off tick.
 */
public final class HeadLeap implements Action {
    public static final String ID = "head_leap";
    private static final String CLIP = YukkuriAction.HOP_LEG.id();
    private static final double TOUCH = .05, STEP = .2;
    /** Ticks it may hover over its landing place, closing on it, before the leap is given up. */
    private static final int HOVER = 8;

    private final Supplier<SeatTarget> seat;
    private final Supplier<Float> yaw;
    private final Supplier<SeatTarget> alternate;
    private List<Vec> flight;
    private Entity host;
    private Vec3 from, end;
    private float launchYaw;
    private int crouch, air, recovery, hover;
    private long startTick;
    private boolean launched, landed;

    /** {@code seat} is read afresh each tick (null: gone); {@code yaw} is the facing to land with, relative to the seat's host. */
    public HeadLeap(Supplier<SeatTarget> seat, Supplier<Float> yaw, Supplier<SeatTarget> alternate) {
        this.alternate = alternate;
        this.seat = seat;
        this.yaw = yaw;
    }

    @Override public String id() { return ID; }

    @Override public Feasibility check(YukkuriEntity body) {
        if (!(body.getVehicle() instanceof YukkuriEntity carrier) || ParentCarry.hold(carrier, body) != ParentCarry.Hold.HEAD)
            return Feasibility.of(Reason.NO_CONTACT, 0, "not_on_head");
        if (!BodyAbility.of(body).canJump()) return Feasibility.of(Reason.TOO_HIGH, 0, "cannot_jump");
        return seat.get() == null ? Feasibility.of(Reason.NO_ROOM, 0, "no_seat") : Feasibility.pass();
    }

    @Override public void start(YukkuriEntity body) {
        startTick = body.level().getGameTime();
        var target = seat.get();
        if (target != null) host = target.host().entity();
    }

    /** Whether this head-leap targets {@code targetHost}, so another parent's hull never counts it as aboard itself. */
    public boolean forHost(Entity targetHost) {
        if (targetHost == null) return false;
        if (host != null) return host == targetHost;
        var target = seat.get();
        return target != null && target.host().entity() == targetHost;
    }

    @Override public boolean airborne() { return launched && !landed; }
    @Override public boolean interruptible() { return !launched; }
    @Override public boolean brief() { return true; }

    @Override public Progress tick(YukkuriEntity body) {
        if (landed) {
            startTick = body.level().getGameTime() - Hop.landingMarker() - (Hop.recoveryTicks() - recovery);
            return --recovery > 0 ? new Running(recovery, TravelMode.CONSUMED) : new Outcome.Done("seated");
        }
        if (!launched) return crouching(body);
        return flying(body);
    }

    private Progress crouching(YukkuriEntity body) {
        if (!(body.getVehicle() instanceof YukkuriEntity carrier) || ParentCarry.hold(carrier, body) != ParentCarry.Hold.HEAD)
            return new Outcome.Interrupted("head_lost");
        var target = seat.get();
        if (target == null) return Outcome.of(Reason.NO_ROOM, 0, "seat_lost");
        host = target.host().entity();
        int takeoff = Hop.takeoffTicks();
        startTick = body.level().getGameTime() - crouch;
        if (++crouch < takeoff) return new Running(takeoff - crouch, TravelMode.CONSUMED);
        from = body.position();
        end = target.world();
        double vy = ArcSolver.vyFor(BodyAbility.of(body).hopHeight());
        double ticks = Ballistic.airTicks(vy, end.y - from.y);
        if (ticks < 2) return Outcome.of(Reason.TOO_FAR, 0, "seat_above_reach");
        flight = Ballistic.samples(new Vec(0, vy, 0), ticks);
        launchYaw = body.yBodyRot;
        ParentCarry.released(carrier, body, "head_leap");
        Motor.dismount(body, body.position(), Vec3.ZERO, "head_leap");
        Motor.takeoff(body, Vec3.ZERO, "head_leap");
        launched = true;
        GameplayLog.event(body, "move", "head leap from={} to={} airTicks={}", GameplayLog.at(from), GameplayLog.at(end), flight.size() - 1);
        return new Running(flight.size() - air, TravelMode.CONSUMED);
    }

    /** The flight keeps the take-off's horizontal line to the seat as it is now and the ballistic height, closing the gap the hull
     *  opened by landing time. */
    private Progress flying(YukkuriEntity body) {
        var target = seat.get();
        // her motion in the air can take the seat from under it: the nearest free brim place takes the landing instead
        if (target == null || !target.available(body, yaw.get())) {
            var other = alternate.get();
            if (other != null) target = other;
        }
        if (target == null) return Outcome.of(Reason.NO_ROOM, 0, "seat_lost_in_air");
        startTick = body.level().getGameTime() - Hop.landingMarker();
        end = target.world();
        int last = flight.size() - 1;
        double u = 1;
        Vec3 aim = end;
        if (air < last) {
            var sample = flight.get(++air);
            u = (double) air / last;
            double rise = flight.get(last).y();
            aim = new Vec3(from.x + (end.x - from.x) * u, from.y + sample.y() + (end.y - from.y - rise) * u, from.z + (end.z - from.z) * u);
        } else if (++hover > HOVER) return Outcome.of(Reason.NO_ROOM, 0, "seat_not_reached");
        var delta = aim.subtract(body.position());
        // a landing place that moved or changed is closed on over a few ticks, never jumped to
        if (delta.length() > STEP) delta = delta.scale(STEP / delta.length());
        float facing = target.host().entity().getYRot() + yaw.get();
        Motor.face(body, (float) (launchYaw + Mth.wrapDegrees(facing - launchYaw) * u));
        var before = body.position();
        Motor.velocity(body, delta, "head_leap");
        if (delta.y < 0) Motor.move(body, new Vec3(delta.x, 0, delta.z), "head_leap");
        Motor.move(body, delta.y < 0 ? new Vec3(0, delta.y, 0) : delta, "head_leap");
        double blocked = body.position().distanceTo(before.add(delta));
        if (blocked > TOUCH) return Outcome.of(Reason.NO_SUPPORT, blocked, "arc_blocked at=" + GameplayLog.at(body.position()));
        if (air < last) return new Running(last - air, TravelMode.CONSUMED);
        if (body.position().distanceTo(end) > TOUCH) return new Running(HOVER - hover + 1, TravelMode.CONSUMED);
        Motor.riderFacing(body, facing);
        if (!target.land(body, "head_leap")) {
            if (hover < HOVER) { hover++; return new Running(HOVER - hover + 1, TravelMode.CONSUMED); }
            return Outcome.of(Reason.NO_ROOM, 0, "seat_landing_refused");
        }
        landed = true;
        recovery = Math.max(1, Hop.recoveryTicks());
        return new Running(recovery, TravelMode.CONSUMED, true);
    }

    @Override public MotionPose pose() { return new MotionPose(CLIP, startTick, false); }

    @Override public String startDetail() { return "seat=" + (seat.get() == null ? "none" : seat.get().local()); }
}

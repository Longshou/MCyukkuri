package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotionPose;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.play.RollingToyEntity;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/** One playful body nudge against a {@link RollingToyEntity}, paced by the shared {@code push} clip. */
public final class NudgeToy implements Action {
    public static final String ID = "nudge_toy";

    private final RollingToyEntity toy;
    private final BooleanSupplier onImpact;
    private int t, impact, end;
    private long startTick;
    private boolean pushed;

    public NudgeToy(RollingToyEntity toy, BooleanSupplier onImpact) {
        this.toy = toy;
        this.onImpact = onImpact;
    }

    @Override public String id() { return ID; }

    @Override public Feasibility check(YukkuriEntity body) {
        if (!toy.isAlive() || toy.level() != body.level()) return Feasibility.of(Reason.TARGET_GONE, 0, "toy_gone");
        if (!body.onGround() || body.isPassenger() || body.isInWaterOrBubble())
            return Feasibility.of(Reason.NO_SUPPORT, 0, "dry_ground_required");
        double dist = body.position().subtract(toy.position()).horizontalDistance();
        double reach = (body.getBbWidth() + toy.getBbWidth()) * .5 + .35;
        if (dist > reach || Math.abs(body.getY() - toy.getY()) > .75)
            return Feasibility.of(Reason.NO_CONTACT, Math.max(0, dist - reach), String.format(Locale.ROOT, "dist=%.2f", dist));
        return Feasibility.pass();
    }

    @Override public void start(YukkuriEntity body) {
        int full = ClipMarkers.of(YukkuriAction.PUSH.id()).length();
        impact = Math.max(2, full / 6);
        end = Math.max(impact + 4, full / 2);
        startTick = body.level().getGameTime();
        SurfaceApproach.halt(body);
        Motor.face(body, SurfaceApproach.yaw(body.position(), toy.position()));
    }

    @Override public Progress tick(YukkuriEntity body) {
        if (!toy.isAlive() || toy.level() != body.level())
            return pushed ? new Outcome.Done("toy_removed_after_push") : Outcome.of(Reason.TARGET_GONE, 0, "toy_gone");
        if (!pushed && (!body.onGround() || body.isPassenger() || body.isInWaterOrBubble()))
            return Outcome.of(Reason.NO_SUPPORT, 0, "lost_footing");
        SurfaceApproach.halt(body);
        Motor.face(body, SurfaceApproach.yaw(body.position(), toy.position()));
        if (++t == impact) {
            double dist = body.position().subtract(toy.position()).horizontalDistance();
            double reach = (body.getBbWidth() + toy.getBbWidth()) * .5 + .45;
            if (dist > reach || Math.abs(body.getY() - toy.getY()) > .85)
                return Outcome.of(Reason.NO_CONTACT, Math.max(0, dist - reach), "toy_moved_away");
            if (!onImpact.getAsBoolean()) return Outcome.of(Reason.NO_CONTACT, 0, "push_refused");
            pushed = true;
        }
        if (t >= end) return new Outcome.Done("nudged ticks=" + t);
        return new Running(end - t, TravelMode.PASS);
    }

    @Override public MotionPose pose() { return new MotionPose(YukkuriAction.PUSH.id(), startTick, false, false); }

    @Override public String startDetail() { return "toy=" + toy.getUUID(); }

    @Override public String endDetail(Outcome outcome) { return "toy=" + toy.getUUID() + " pushed=" + pushed; }
}

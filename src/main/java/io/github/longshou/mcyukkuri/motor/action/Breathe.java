package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotionPose;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;

/** A body gets its breath back after an effort: it stands and pants, the longer the less energy and health it has left, and then stands
 *  and waits for one that still pants. Anything may call it away. */
public final class Breathe implements Action {
    public static final String ID = "breathe";
    /** The shortest and the longest (ticks) a body pants: the freshest and the most spent one. */
    private static final int FRESH = 20, SPENT = 60;

    private final long until, rested;
    private long started, now;

    /** @param until the game tick until which it pants; @param rested until which it stands there in all */
    public Breathe(long until, long rested) { this.until = until; this.rested = rested; }

    /** How long this body needs now. */
    public static int ticks(YukkuriEntity body) {
        double fit = Math.clamp(body.life().energy() / 100.0, 0, 1) * body.body().healthRatio();
        return (int) Math.round(SPENT - (SPENT - FRESH) * fit);
    }

    @Override public String id() { return ID; }

    @Override public Feasibility check(YukkuriEntity body) {
        return body.onGround() && !body.isPassenger() && !body.isInWaterOrBubble() ? Feasibility.pass() : Feasibility.of(Reason.NO_SUPPORT, 0, "not_on_floor");
    }

    @Override public void start(YukkuriEntity body) {
        started = now = body.level().getGameTime();
        SurfaceApproach.halt(body);
    }

    @Override public Progress tick(YukkuriEntity body) {
        SurfaceApproach.haltInput(body);
        now = body.level().getGameTime();
        long left = rested - now;
        return left > 0 ? new Running(left, TravelMode.PASS) : new Outcome.Done("breathed");
    }

    @Override public MotionPose pose() {
        return now < until ? new MotionPose(YukkuriAction.CATCH_BREATH.id(), started, true) : new MotionPose(YukkuriAction.IDLE.id(), until, true);
    }

    @Override public int progressWindow() { return SPENT; }

    @Override public String startDetail() { return "pants=" + (until - started) + " rested=" + (rested - started); }
}

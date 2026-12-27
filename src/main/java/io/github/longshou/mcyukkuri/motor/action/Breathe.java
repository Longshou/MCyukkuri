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
import java.util.function.BooleanSupplier;

/**
 * A body gets its breath back after an effort: it stands and pants, the clip's own face over its moods, and once it has its breath it
 * stands there as long as there is something to wait for (one that still pants). Anything may call it away.
 */
public final class Breathe implements Action {
    public static final String ID = "breathe";
    /** The shortest and the longest (ticks) a body pants: the freshest and the most spent one. */
    private static final int FRESH = 20, SPENT = 60;

    private final BooleanSupplier pants, waits;
    private long started, stood = -1, now;

    public Breathe(BooleanSupplier pants, BooleanSupplier waits) { this.pants = pants; this.waits = waits; }

    /** How long this body needs now. */
    public static int ticks(YukkuriEntity body) { return (int) Math.round(SPENT - (SPENT - FRESH) * fit(body)); }

    /** What is left of its strength, 0..1. */
    private static double fit(YukkuriEntity body) { return Math.clamp(body.life().energy() / 100.0, 0, 1) * body.body().healthRatio(); }

    /** The face of a body that is out of breath and nothing worse: no tears (`teary_pant` is for pain, fright and drowning). */
    public static String face(YukkuriEntity body) { return face(fit(body), body.life().personality().selfControl()); }

    /** The less strength is left, the heavier the eyes, until they are squeezed shut; one with self-control bears up longer. */
    static String face(double fit, double selfControl) {
        double bearing = fit + (selfControl - 50) / 400;
        return bearing >= .6 ? "winded_open" : bearing >= .3 ? "winded_heavy" : "winded_squeeze";
    }

    /** Whether this is the face of a body out of breath. */
    public static boolean pants(String face) { return face.equals("teary_pant") || face.startsWith("winded_"); }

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
        if (stood < 0 && !pants.getAsBoolean()) stood = now;
        // Standing still is what it is here for: time itself is its progress.
        return stood < 0 || waits.getAsBoolean() ? new Running(started - now, TravelMode.PASS) : new Outcome.Done("breathed");
    }

    @Override public MotionPose pose() {
        return stood < 0 ? new MotionPose(YukkuriAction.CATCH_BREATH.id(), started, true) : new MotionPose(YukkuriAction.IDLE.id(), stood, true);
    }

    @Override public String endDetail(Outcome outcome) { return "panted=" + ((stood < 0 ? now : stood) - started) + " stood=" + (stood < 0 ? 0 : now - stood); }
}

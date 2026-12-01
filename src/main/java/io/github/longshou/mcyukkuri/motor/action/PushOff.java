package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotionPose;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import java.util.Locale;
import net.minecraft.world.phys.Vec3;

/** Pole the ridden hull off the bank it lies pressed against: strokes straight away from it with her stick or braid, facing nothing
 *  (a turn on a brim stand pinned to the bank is refused, so she pushes first and turns after). Done once the hull has moved
 *  {@link #GAP} away; a hull that does not move ends it as no progress. */
public final class PushOff implements Action {
    public static final String ID = "push_off";
    /** How far the hull must move (blocks), and the most ticks it gets. */
    private static final double GAP = .6;
    private static final int LIMIT = 40;

    private final Vec3 away;
    private SurfaceHost host;
    private Vec3 from;
    private double pace;
    private int t;
    private long startTick;
    private String clip;

    /** {@code away}: the horizontal direction off the bank. */
    public PushOff(Vec3 away) {
        double length = Math.sqrt(away.x * away.x + away.z * away.z);
        this.away = length < 1E-6 ? Vec3.ZERO : new Vec3(away.x / length, 0, away.z / length);
    }

    @Override public String id() { return ID; }

    @Override public Feasibility check(YukkuriEntity body) {
        if (away.equals(Vec3.ZERO)) return Feasibility.of(Reason.NO_CONTACT, 0, "no_direction");
        if (!(Attach.of(body) instanceof AttachState.OnHost on)) return Feasibility.of(Reason.NO_SUPPORT, 0, "not_on_host");
        return Paddle.toolCheck(body, on.host());
    }

    @Override public void start(YukkuriEntity body) {
        host = ((AttachState.OnHost) Attach.of(body)).host();
        from = host.entity().position();
        startTick = body.level().getGameTime();
        clip = Paddle.strokeClip(body, host);
        pace = BodyAbility.of(body).swimSpeed() * Paddle.clipPace(clip);
    }

    @Override public MotionPose pose() { return new MotionPose(clip, startTick, true); }

    @Override public Progress tick(YukkuriEntity body) {
        if (!(Attach.of(body) instanceof AttachState.OnHost on) || on.host() != host) return Outcome.of(Reason.NO_SUPPORT, 0, "left_host");
        var moved = host.entity().position().subtract(from).multiply(1, 0, 1).dot(away);
        if (moved >= GAP) return new Outcome.Done(String.format(Locale.ROOT, "pushed=%.2f ticks=%d", moved, t));
        if (t >= LIMIT) return Outcome.of(Reason.NO_PROGRESS, 0, String.format(Locale.ROOT, "pushed=%.2f", moved));
        float cost = Paddle.cost(body, host);
        if (body.life().energy() < cost) return Outcome.of(Reason.EXHAUSTED, 0, "energy=" + body.life().energy());
        if (!host.thrust(body, away.scale(pace), 0f)) return Outcome.of(Reason.NO_SUPPORT, 0, "not_afloat");
        body.life().spendEnergy(cost);
        t++;
        return new Running(GAP - moved, TravelMode.CONSUMED);
    }

    @Override public String startDetail() { return String.format(Locale.ROOT, "away=(%.2f,%.2f) pace=%.3f", away.x, away.z, pace); }
}

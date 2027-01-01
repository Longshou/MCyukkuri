package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.RemainsEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotionPose;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.social.FarewellBalance;
import java.util.Locale;
import net.minecraft.world.phys.Vec3;

/**
 * Drags a dead relative backward by mouth in lockstep with the authored {@code drag_back} clip:
 * moves both actor and corpse backward ONLY between {@code pull..pulled} ({@code travel} body heights)
 * and {@code pull_again..pulled_again} ({@code travel_again} body heights), and rests between tugs.
 */
public final class DragRemains implements Action {
    public static final String ID = "drag_back";

    private final RemainsEntity target;
    private final double clearDistance;
    private int pullStart, pullEnd, againStart, againEnd, cycleTicks;
    private double travelPerTick, againPerTick;
    private double backX, backZ;
    private int t, stalled, capTicks;
    private long startTick;
    private Vec3 origin;

    public DragRemains(RemainsEntity target) {
        this(target, FarewellBalance.CLEAR_DISTANCE);
    }

    public DragRemains(RemainsEntity target, double clearDistance) {
        this.target = target;
        this.clearDistance = clearDistance;
    }

    @Override public String id() { return ID; }

    /**
     * How far (blocks, up to {@code far}) she can back away from {@code from} along {@code way} over dry standing ground with
     * room for {@code load}, which is wider than she is, to come along.
     */
    public static double lane(YukkuriEntity body, RemainsEntity load, Vec3 from, Vec3 way, double far) {
        Vec3 at = from;
        double clear = 0;
        while (clear < far) {
            Vec3 next = at.add(way.scale(.25));
            if (!SurfaceApproach.stands(body, next) || !SurfaceApproach.dryStep(body, at, next)
                    || !load.level().noCollision(load, load.getBoundingBox().move(way.scale(clear + .25)).deflate(.01))) break;
            at = next;
            clear += .25;
        }
        return clear;
    }

    /** The clip only moves them during its two pulls: the watchdog has to see past the rest between one cycle and the next. */
    @Override public int progressWindow() { return Math.max(40, cycleTicks + 20); }

    @Override public Feasibility check(YukkuriEntity body) {
        if (!target.isAlive() || target.level() != body.level()) return Feasibility.of(Reason.TARGET_GONE, 0, "target_gone");
        if (!body.onGround() || !target.onGround()) return Feasibility.of(Reason.NO_SUPPORT, 0, "not_grounded");
        if (body.isInWaterOrBubble() || target.isInWaterOrBubble()) return Feasibility.of(Reason.NO_SUPPORT, 0, "in_water");
        double gap = ContactGeometry.mouthGap(body, target) - ContactGeometry.GRAB_MARGIN;
        if (gap > 0.35) return Feasibility.of(Reason.NO_CONTACT, gap, String.format(Locale.ROOT, "gap=%.2f", gap));
        return Feasibility.pass();
    }

    @Override public void start(YukkuriEntity body) {
        target.recordDeathSpotIfAbsent();
        origin = target.deathSpot();
        var clip = ClipMarkers.of(body.subspecies().assetId(), ID);
        cycleTicks = Math.max(1, clip.length());
        pullStart = clip.ticks("pull", 8);
        pullEnd = Math.max(pullStart + 1, clip.ticks("pulled", 23));
        againStart = clip.ticks("pull_again", 30);
        againEnd = Math.max(againStart + 1, clip.ticks("pulled_again", 40));
        double h = Math.max(0.25, body.getBbHeight());
        double travel = clip.parameters().getOrDefault("travel", 0.3f) * h;
        double again = clip.parameters().getOrDefault("travel_again", 0.16f) * h;
        travelPerTick = travel / (pullEnd - pullStart);
        againPerTick = again / (againEnd - againStart);

        // Backward is away from what is in her mouth: whoever chose where she stands chose the way it goes.
        Vec3 away = body.position().subtract(target.position()).multiply(1, 0, 1);
        if (away.lengthSqr() < 1e-4) {
            double yawRad = Math.toRadians(body.getYRot());
            away = new Vec3(Math.sin(yawRad), 0, -Math.cos(yawRad));
        }
        Vec3 dir = away.normalize();
        backX = dir.x;
        backZ = dir.z;
        startTick = body.level().getGameTime();
        double left = Math.max(0, clearDistance - target.position().subtract(origin).horizontalDistance());
        capTicks = cycleTicks * ((int) Math.ceil(left / Math.max(.01, travel + again)) + 6);
        t = 0;
        stalled = 0;
    }

    @Override public Progress tick(YukkuriEntity body) {
        if (!target.isAlive() || target.level() != body.level()) return Outcome.of(Reason.TARGET_GONE, 0, "target_gone");
        if (!body.onGround() || body.isInWaterOrBubble() || target.isInWaterOrBubble()) {
            return Outcome.of(Reason.NO_SUPPORT, 0, "lost_ground");
        }
        double dist = target.position().subtract(origin).horizontalDistance();
        if (dist >= clearDistance) return new Outcome.Done("cleared dist=" + String.format(Locale.ROOT, "%.2f", dist));
        if (t >= capTicks) return new Outcome.Done("drag_cap dist=" + String.format(Locale.ROOT, "%.2f", dist));

        // Face the corpse while moving backward away from the death spot.
        Motor.face(body, SurfaceApproach.yaw(body.position(), target.position()));
        int phase = t % cycleTicks;
        double step = 0;
        if (phase >= pullStart && phase < pullEnd) step = travelPerTick;
        else if (phase >= againStart && phase < againEnd) step = againPerTick;
        if (step > 0) {
            double dx = backX * step, dz = backZ * step;
            Vec3 actorNext = body.position().add(dx, 0, dz);
            if (!SurfaceApproach.stands(body, actorNext) || !SurfaceApproach.dryStep(body, body.position(), actorNext)) {
                if (++stalled > 12) return Outcome.of(Reason.NO_SUPPORT, clearDistance - dist, "drag_edge");
            } else {
                Vec3 moved = Motor.move(body, new Vec3(dx, 0, dz), ID);
                if (moved.horizontalDistanceSqr() > 1e-6 && target.draggedBy(moved.x, moved.z)) {
                    stalled = 0;
                } else if (++stalled > 12) {
                    return Outcome.of(Reason.NO_PROGRESS, clearDistance - dist, "drag_blocked");
                }
            }
        }
        t++;
        return new Running(clearDistance - dist, TravelMode.PASS);
    }

    @Override public MotionPose pose() { return new MotionPose(ID, startTick, true); }

    @Override public String startDetail() {
        return String.format(Locale.ROOT, "target=%s clear=%.1f", target.getUUID(), clearDistance);
    }

    @Override public String endDetail(Outcome outcome) {
        return String.format(Locale.ROOT, "target=%s dist=%.2f", target.getUUID(),
                origin == null ? 0 : target.position().subtract(origin).horizontalDistance());
    }
}

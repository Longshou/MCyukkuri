package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotionPose;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.motor.geom.Stumble;
import java.util.Locale;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * A body shoved: it slides back on its sole ({@link Stumble}, its own footing on the ground it stands on), still facing where the shove
 * came from. A shove within its footing only rocks it back a little; a harder one throws it off its balance: it tips far back and either
 * throws itself forward again or lands on its rump. It has no feet to step with and cannot hang at such an angle, so the clip, not the
 * way, says how long it is tipped, and until it stands level again nothing else moves it or changes its face ({@link #tipped}). A wall
 * stops the slide; thrown towards a brink (water, a drop it cannot take) it sits down in front of it.
 */
public final class Stagger implements Action {
    public static final String ID = "stagger";
    /** How far (blocks) apart the way back is looked at for a brink. */
    private static final double LOOK = .25;

    private enum End {
        ROCKED(YukkuriAction.STAGGER, "level", "level"), CAUGHT(YukkuriAction.STAGGER_CATCH, "brace", "level"), SAT(YukkuriAction.STAGGER_SIT, "sit", "up");

        final YukkuriAction clip;
        final ClipMarkers.Clip marks;
        /** From when its rump or its forward throw brakes the slide, when it is level again, and when it may act. */
        final int brace, level, free;

        End(YukkuriAction clip, String brace, String free) {
            this.clip = clip;
            marks = ClipMarkers.of(clip.id());
            this.brace = marks.ticks(brace);
            level = marks.ticks("level");
            this.free = marks.ticks(free);
        }
    }

    private final Vec3 from;
    private final double speed;
    private final String look;
    private YukkuriEntity body;
    private Vec3 away, origin;
    private double footing, pace, room;
    private End end = End.ROCKED;
    private String stopped = "slid_out";
    private long started;

    /** A shove from {@code from} that sends this body off at {@code speed} blocks a step ({@link BodyAbility#shoveSpeed}). */
    public Stagger(Vec3 from, double speed) { this(from, speed, ""); }

    /** @param look the face it wears while it is tipped ("": the clip's own) */
    public Stagger(Vec3 from, double speed, String look) { this.from = from; this.speed = speed; this.look = look; }

    /** It ended on its rump, or will. */
    public boolean down() { return end == End.SAT; }

    @Override public String id() { return ID; }

    @Override public Feasibility check(YukkuriEntity body) {
        return body.onGround() && !body.isPassenger() && !body.isVehicle() && !body.isInWaterOrBubble() ? Feasibility.pass()
                : Feasibility.of(Reason.NO_SUPPORT, 0, "not_free_on_floor");
    }

    @Override public void start(YukkuriEntity body) {
        this.body = body;
        SurfaceApproach.halt(body);
        started = body.level().getGameTime();
        origin = body.position();
        Vec3 flat = origin.subtract(from).multiply(1, 0, 1);
        away = flat.lengthSqr() < 1E-6 ? body.getLookAngle().multiply(-1, 0, -1).normalize() : flat.normalize();
        footing = BodyAbility.footing(body);
        pace = Stumble.launch(speed);
        if (Stumble.thrown(speed, footing)) end = body.getRandom().nextDouble() < Stumble.fall(speed, footing) ? End.SAT : End.CAUGHT;
        room = room(Stumble.way(speed, footing, end.brace));
        if (Double.isFinite(room) && end == End.CAUGHT) end = End.SAT;
    }

    /** How far it is to a brink on its {@code way} back; infinite when the ground holds it all along. */
    private double room(double way) {
        Vec3 at = origin;
        for (double gone = 0; gone < way; gone += LOOK) {
            Vec3 next = origin.add(away.scale(Math.min(way, gone + LOOK)));
            if (!SurfaceApproach.canSteerOver(body, next) || !SurfaceApproach.dryStep(body, at, next)) return gone;
            at = next;
        }
        return Double.POSITIVE_INFINITY;
    }

    @Override public Progress tick(YukkuriEntity body) {
        if (body.isPassenger() || body.isInWaterOrBubble()) return Outcome.of(Reason.NO_SUPPORT, 0, "off_the_floor");
        int shown = shown();
        Motor.face(body, SurfaceApproach.yaw(body.position(), body.position().subtract(away)));
        if (pace > 0) slide(body, shown);
        else SurfaceApproach.haltInput(body);
        if (down() && shown == end.brace) thump(body);
        return shown >= end.marks.length() ? new Outcome.Done(end.name().toLowerCase(Locale.ROOT)) : new Running(end.marks.length() - shown, TravelMode.PASS);
    }

    private void slide(YukkuriEntity body, int shown) {
        double gone = origin.subtract(body.position()).horizontalDistance();
        if (shown > 0 && body.horizontalCollision) stop(body, "wall");
        else if (gone + pace > room) stop(body, "brink");
        else {
            SurfaceApproach.stopWalking(body);
            Motor.velocity(body, away.scale(pace).add(0, body.getDeltaMovement().y, 0), ID);
            if (shown % 3 == 0) ground(body, 2);
            pace = Stumble.brake(pace, footing, shown >= end.brace);
        }
    }

    private void stop(YukkuriEntity body, String why) {
        pace = 0;
        stopped = why;
        SurfaceApproach.halt(body);
    }

    private static void ground(YukkuriEntity body, int grains) {
        if (!(body.level() instanceof ServerLevel level) || !body.onGround()) return;
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, body.getBlockStateOn()), body.getX(), body.getY() + .05, body.getZ(),
                grains, body.getBbWidth() * .3, .02, body.getBbWidth() * .3, .05);
    }

    private static void thump(YukkuriEntity body) {
        ground(body, 8);
        body.level().playSound(null, body.getX(), body.getY(), body.getZ(), SoundEvents.SLIME_BLOCK_FALL, SoundSource.NEUTRAL, .5f, 1.1f);
    }

    private int shown() { return (int) (body.level().getGameTime() - started); }

    @Override public int tipped() { return Math.max(0, end.level - shown()); }

    @Override public String look() { return look; }

    @Override public boolean blow() { return true; }

    @Override public boolean interruptible() { return shown() >= end.free; }

    @Override public MotionPose pose() { return new MotionPose(end.clip.id(), started, false); }

    @Override public String startDetail() {
        return String.format(Locale.ROOT, "speed=%.2f footings=%.1f end=%s room=%.2f", speed, speed / footing, end.name().toLowerCase(Locale.ROOT), room);
    }

    @Override public String endDetail(Outcome outcome) {
        return String.format(Locale.ROOT, "end=%s stopped=%s moved=%.2f", end.name().toLowerCase(Locale.ROOT), stopped,
                origin.subtract(body.position()).horizontalDistance());
    }
}

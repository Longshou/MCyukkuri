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
 * A body shoved off its balance: it totters backwards step by step ({@link Stumble}, its own footing on the ground it stands on), still
 * facing where the shove came from, until it catches itself or lands on its rump. The ground has its say: a wall behind it, or a brink
 * its next step would go over (water, a drop it cannot take), sits it down there. Nobody's order moves it meanwhile.
 */
public final class Stagger implements Action {
    public static final String ID = "stagger";
    /** Where it ended: still tottering, on its feet, or on its rump (thrown, against a wall, at a brink). */
    private enum End { NONE, CAUGHT, THROWN, WALL, BRINK }

    private static final ClipMarkers.Clip REEL = ClipMarkers.of(YukkuriAction.STAGGER.id());

    private final Vec3 from;
    private final double speed;
    private YukkuriEntity body;
    private Vec3 away, origin, stepFrom;
    private double[] steps;
    private boolean falls;
    private int step, tick;
    private long poseStart;
    private End end = End.NONE;

    /** A shove from {@code from} that leaves this body {@code speed} blocks a step ({@link BodyAbility#shoveSpeed}). */
    public Stagger(Vec3 from, double speed) { this.from = from; this.speed = speed; }

    /** Still tottering: neither caught nor down. */
    public boolean reeling() { return end == End.NONE; }

    /** It ended on its rump. */
    public boolean down() { return end != End.NONE && end != End.CAUGHT; }

    @Override public String id() { return ID; }

    @Override public Feasibility check(YukkuriEntity body) {
        return body.onGround() && !body.isPassenger() && !body.isVehicle() && !body.isInWaterOrBubble() ? Feasibility.pass()
                : Feasibility.of(Reason.NO_SUPPORT, 0, "not_free_on_floor");
    }

    @Override public void start(YukkuriEntity body) {
        this.body = body;
        SurfaceApproach.halt(body);
        origin = stepFrom = body.position();
        Vec3 flat = origin.subtract(from).multiply(1, 0, 1);
        away = flat.lengthSqr() < 1E-6 ? body.getLookAngle().multiply(-1, 0, -1).normalize() : flat.normalize();
        double footing = BodyAbility.footing(body);
        steps = Stumble.steps(speed, footing);
        falls = body.getRandom().nextDouble() < Stumble.fall(speed, footing);
        // Which side it totters to first is the body's own chance.
        poseStart = body.level().getGameTime() - (body.getRandom().nextBoolean() ? stepTicks() : 0);
    }

    private static int stepTicks() { return REEL.ticks("plant"); }

    private YukkuriAction ending() { return end == End.CAUGHT ? YukkuriAction.STAGGER_CATCH : YukkuriAction.STAGGER_SIT; }

    @Override public Progress tick(YukkuriEntity body) {
        if (body.isPassenger() || body.isInWaterOrBubble()) return Outcome.of(Reason.NO_SUPPORT, 0, "off_the_floor");
        Motor.face(body, SurfaceApproach.yaw(body.position(), body.position().subtract(away)));
        if (end == End.NONE) {
            totter(body);
            if (end == End.NONE) return new Running((steps.length - step) * stepTicks() - tick + YukkuriAction.STAGGER_SIT.durationTicks(), TravelMode.PASS);
        }
        SurfaceApproach.haltInput(body);
        long shown = shown();
        if (down() && shown == ClipMarkers.of(ending().id()).ticks("sit")) thump(body);
        int length = ClipMarkers.of(ending().id()).length();
        return shown >= length ? new Outcome.Done(end.name().toLowerCase(Locale.ROOT)) : new Running(length - shown, TravelMode.PASS);
    }

    /** One tick of the way back: each step starts only over ground that will hold it, and a step that gets nowhere has met a wall. */
    private void totter(YukkuriEntity body) {
        if (tick == 0) {
            if (step == steps.length) { settle(body, falls ? End.THROWN : End.CAUGHT); return; }
            stepFrom = body.position();
            Vec3 to = stepFrom.add(away.scale(steps[step]));
            if (!SurfaceApproach.canSteerOver(body, to) || !SurfaceApproach.dryStep(body, stepFrom, to)) { settle(body, End.BRINK); return; }
        } else if (body.horizontalCollision) { settle(body, End.WALL); return; }
        SurfaceApproach.stopWalking(body);
        int length = stepTicks();
        double share = Stumble.stride((tick + 1.0) / length) - Stumble.stride((double) tick / length);
        Motor.velocity(body, away.scale(steps[step] * share).add(0, body.getDeltaMovement().y, 0), ID);
        if (++tick == length) {
            tick = 0;
            step++;
            ground(body, 2);
        }
    }

    private void settle(YukkuriEntity body, End how) {
        end = how;
        poseStart = body.level().getGameTime();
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

    private long shown() { return body.level().getGameTime() - poseStart; }

    /** Off its feet nothing else moves it; once it stands again it may act, even while it still sways. */
    @Override public boolean interruptible() {
        return !reeling() && shown() >= ClipMarkers.of(ending().id()).ticks(down() ? "up" : "caught");
    }

    @Override public MotionPose pose() {
        return end == End.NONE ? new MotionPose(YukkuriAction.STAGGER.id(), poseStart, true) : new MotionPose(ending().id(), poseStart, false);
    }

    @Override public String startDetail() {
        return String.format(Locale.ROOT, "speed=%.2f steps=%d falls=%s", speed, steps.length, falls);
    }

    @Override public String endDetail(Outcome outcome) {
        return String.format(Locale.ROOT, "end=%s steps=%d/%d moved=%.2f", end.name().toLowerCase(Locale.ROOT), step, steps.length,
                origin.subtract(stepFrom).horizontalDistance());
    }
}

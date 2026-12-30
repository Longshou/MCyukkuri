package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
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
import io.github.longshou.mcyukkuri.motor.geom.AbilityMath;
import io.github.longshou.mcyukkuri.motor.geom.ArcSolver;
import io.github.longshou.mcyukkuri.motor.geom.Ballistic;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** The charged jump: she presses low, holds it shivering, and springs higher and farther than any hop. Each spring reaches its own
 *  height within what her body makes now ({@link BodyAbility#charge}); one too weak for the way hits the face of it and she falls, and
 *  the same spot needs a rest before another try. */
public final class ChargedHop implements Action {
    public static final String ID = "charged_hop";
    private static final String CHARGE_CLIP = "brace";
    /** Degrees of the shiver in the held press, and the ticks of each half of it. */
    private static final float SHIVER = 3;
    private static final int BEAT = 2;
    /** How far (blocks) a flight step may end off its arc before it counts as hitting something, and how near the aim counts as made. */
    private static final double TOUCH = .05, MADE = .6;
    /** Ticks a fall may take before the flight is given up. */
    private static final int FALL_LIMIT = 100;

    /** How far (blocks) off the take-off a body may still be and shuffle onto it: as near as a walk there ends. */
    private static final double AT_STAND = .5;

    private final Vec3 stand, target;
    private Vec3 from;
    private boolean settled;
    private List<Vec> flight;
    private float bearing, energyBefore;
    private double rise, spring;
    private int held, full, t, air, settle, recovery;
    private boolean launched, falling, weak, missed;
    private long startTick, dismountTick = Long.MIN_VALUE;

    /** Springs from {@code stand}, the take-off the arc was verified from, to {@code target}. */
    public ChargedHop(Vec3 stand, Vec3 target) {
        this.stand = stand;
        this.target = target;
    }

    /** Whether this body, standing at {@code from}, dares and can clear the way to {@code to}: the planner's question and the take-off's. */
    public static boolean reaches(YukkuriEntity body, Vec3 from, Vec3 to) {
        return solve(body, from, to, daring(body, from)) instanceof ArcSolver.Plan;
    }

    /** The rise she dares spring for: her courage's share of the range, and only the sure part where falling short would drop her into
     *  water she cannot swim. */
    private static double daring(YukkuriEntity body, Vec3 from) {
        var charge = BodyAbility.charge(body);
        var level = body.level();
        var at = BlockPos.containing(from);
        boolean overWater = level.getFluidState(at).is(FluidTags.WATER) || level.getFluidState(at.below()).is(FluidTags.WATER);
        return overWater && !BodyAbility.swims(body) ? charge.low() : charge.daring(BodyAbility.courage(body));
    }

    private static ArcSolver.Result solve(YukkuriEntity body, Vec3 from, Vec3 to, double apex) {
        var ability = BodyAbility.of(body);
        return ArcSolver.lowest(vec(from), vec(to), apex, BodyAbility.charge(body).reach(), ability.scale(), ability.leapSpeed() * AbilityMath.CHARGE_SPEED,
                points -> Hop.sweeps(body, from, to, points), true, false);
    }

    @Override public String id() { return ID; }

    @Override public Feasibility check(YukkuriEntity body) {
        String refusal = BodyAbility.chargeRefusal(body);
        if (refusal != null) return Feasibility.of(refusal.equals("laden") || refusal.equals("near_birth") ? Reason.TOO_HEAVY : Reason.EXHAUSTED, 0, refusal);
        if (!standing(body)) return Feasibility.of(Reason.NO_SUPPORT, 0, "not_standing");
        if (!Hop.ground(body, target)) return Feasibility.of(Reason.NO_SUPPORT, 0, "ground_centre");
        if (stand.subtract(body.position()).horizontalDistance() > AT_STAND) return Feasibility.of(Reason.NO_CONTACT, 0, "not_at_stand");
        if (body.motor().leapSpent(stand, body.life().energy())) return Feasibility.of(Reason.EXHAUSTED, 0, "missed_here_unrested");
        double dare = daring(body, stand);
        if (solve(body, stand, target, dare) instanceof ArcSolver.Blocked blocked) {
            var charge = BodyAbility.charge(body);
            return Feasibility.of(blocked.kind() == ArcSolver.Kind.TOO_FAR ? Reason.TOO_FAR : Reason.TOO_HIGH, blocked.shortfall(),
                    String.format(Locale.ROOT, "dy=%.2f dare=%.2f charge=%.2f..%.2f", target.y - body.getY(), dare, charge.low(), charge.high()));
        }
        return Feasibility.pass();
    }

    private static boolean standing(YukkuriEntity body) { return body.onGround() || body.getVehicle() instanceof SurfaceHost; }

    @Override public void start(YukkuriEntity body) {
        startTick = body.level().getGameTime();
        held = ClipMarkers.of(CHARGE_CLIP).length() / 2;
        full = held + held / 2;
        bearing = SurfaceApproach.yaw(stand, target);
        settled = body.getVehicle() != null;
        rise = target.y - body.getY();
        Performances.play(body, "task.leap_charge", Facts.of(""));
    }

    @Override public Progress tick(YukkuriEntity body) {
        long now = body.level().getGameTime();
        // The level can tick a just-dismounted passenger again as a free entity in the same world tick.
        if (dismountTick == now) return new Running(flight.size(), TravelMode.CONSUMED, true);
        if (recovery > 0) return --recovery > 0 ? new Running(recovery, TravelMode.CONSUMED, true) : ended(body);
        if (!launched) {
            if (!settled) {
                double left = Motor.shuffle(body, stand, ID);
                if (left > 0) {
                    startTick = now;
                    return new Running(left, TravelMode.PASS);
                }
                settled = true;
            }
            return charge(body, now);
        }
        startTick = now - Hop.landingMarker();
        if (!falling && air < flight.size() - 1) return fly(body);
        if (air > 0 && body.onGround() || body.isInWaterOrBubble()) return land(body, now);
        if (++settle > FALL_LIMIT) return Outcome.of(Reason.NO_CONTACT, 0, "landing_contact_missing");
        return new Running(FALL_LIMIT - settle, TravelMode.PASS, true);
    }

    /** Turn to the way, press low, hold it shivering, then spring. */
    private Progress charge(YukkuriEntity body, long now) {
        float error = Mth.wrapDegrees(bearing - body.yBodyRot);
        if (t == 0 && Math.abs(error) > Face.FACE_ARRIVED) {
            float turn = (float) BodyAbility.of(body).turnRate();
            Motor.face(body, body.yBodyRot + Mth.clamp(error, -turn, turn));
            startTick = now;
            return new Running(Math.abs(error), TravelMode.CONSUMED);
        }
        startTick = now - Math.min(++t, held);
        if (t > held) Motor.face(body, bearing + ((t / BEAT & 1) == 0 ? SHIVER : -SHIVER));
        return t < full ? new Running(full - t, TravelMode.CONSUMED, true) : spring(body, now);
    }

    private Progress spring(YukkuriEntity body, long now) {
        String refusal = BodyAbility.chargeRefusal(body);
        if (refusal != null) return Outcome.of(Reason.EXHAUSTED, 0, refusal);
        if (!standing(body)) return Outcome.of(Reason.NO_SUPPORT, 0, "not_standing");
        Motor.face(body, bearing);
        from = body.position();
        energyBefore = body.life().energy();
        // The way as she dared it: the spring she actually makes goes the same push sideways, as high as it goes.
        if (!(solve(body, from, target, daring(body, from)) instanceof ArcSolver.Plan dared))
            return Outcome.of(Reason.TARGET_MOVED, 0, "way_changed_while_charging");
        spring = BodyAbility.charge(body).spring(body.getRandom().nextDouble());
        if (solve(body, from, target, spring) instanceof ArcSolver.Plan made) {
            flight = Ballistic.samples(new Vec(made.vh() * made.dir().x(), made.vy(), made.vh() * made.dir().z()), made.ticks());
        } else {
            double vy = ArcSolver.vyFor(spring);
            flight = Ballistic.samples(new Vec(dared.vh() * dared.dir().x(), vy, dared.vh() * dared.dir().z()), Ballistic.airTicks(vy, 0));
            weak = true;
        }
        body.life().spendEnergy(BodyAbility.CHARGE_COST);
        var first = flight.get(1);
        if (body.getVehicle() instanceof SurfaceHost) {
            Motor.dismount(body, from, Vec3.ZERO, ID);
            dismountTick = now;
        }
        Motor.takeoff(body, new Vec3(first.x(), first.y(), first.z()), ID);
        launched = true;
        startTick = now - Hop.takeoffTicks();
        GameplayLog.event(body, "move", "charged jump from={} to={} rise={} spring={} energy={}", GameplayLog.at(from), GameplayLog.at(target),
                String.format(Locale.ROOT, "%.2f", rise), String.format(Locale.ROOT, "%.2f", spring), String.format(Locale.ROOT, "%.1f", energyBefore));
        return dismountTick == now ? new Running(flight.size(), TravelMode.CONSUMED, true) : fly(body);
    }

    private Progress fly(YukkuriEntity body) {
        var p = flight.get(++air);
        var aim = from.add(p.x(), p.y(), p.z());
        var delta = aim.subtract(body.position());
        Motor.velocity(body, delta, ID);
        Hop.advance(body, delta, ID);
        if (body.position().distanceTo(aim) > TOUCH) {
            // It met the face of the way: from here it slides down it and falls.
            falling = true;
            Motor.velocity(body, new Vec3(0, Math.min(0, delta.y), 0), ID);
        } else if (air == flight.size() - 1) {
            // A full spring only settles onto its ground; a weak one keeps going the way it was thrown.
            Motor.velocity(body, weak ? delta : new Vec3(0, delta.y, 0), ID);
        }
        return new Running(flight.size() - air, TravelMode.CONSUMED, true);
    }

    private Progress land(YukkuriEntity body, long now) {
        recovery = Hop.recoveryTicks();
        startTick = now - Hop.landingMarker();
        // Where she comes down says whether she made it: a weak spring can still catch the lip.
        missed = body.position().distanceTo(target) > MADE;
        if (missed) {
            body.motor().missedLeap(from, energyBefore);
            Performances.play(body, "sad.leap_missed", Facts.of(""));
        }
        return new Running(recovery, TravelMode.CONSUMED, true);
    }

    private Outcome ended(YukkuriEntity body) {
        return missed ? Outcome.of(Reason.SLIPPED, Math.max(0, rise - spring), "fell_short at=" + GameplayLog.at(body.position()))
                : new Outcome.Done("at=" + GameplayLog.at(body.position()));
    }

    @Override public boolean interruptible() { return !launched; }
    @Override public boolean brief() { return true; }
    @Override public boolean airborne() { return launched && recovery == 0; }

    @Override public MotionPose pose() {
        return new MotionPose(launched ? Hop.CLIP : CHARGE_CLIP, startTick, false);
    }

    @Override public String startDetail() { return "to=" + GameplayLog.at(target) + " rise=" + String.format(Locale.ROOT, "%.2f", rise); }

    @Override public String endDetail(Outcome outcome) {
        return String.format(Locale.ROOT, "spring=%.2f airTicks=%d missed=%s", spring, air, missed);
    }

    private static Vec vec(Vec3 at) { return new Vec(at.x, at.y, at.z); }
}

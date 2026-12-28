package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.body.MouthPlacement;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.interaction.ItemContact;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotionPose;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.MouthReach;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.motor.geom.ArcSolver;
import io.github.longshou.mcyukkuri.motor.geom.Ballistic;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.Locale;
import java.util.function.Predicate;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** {@link Pick} for a thing that stands higher than the mouth: the body's own hop straight up beside it, the bite where the hop is
 *  highest, and down again with it. */
public final class HopPick implements Action {
    public static final String ID = "hop_pick";
    private static final String CLIP = Hop.CLIP;
    /** How far (blocks) the mouth may end short of the middle of the thing, up and across, and how far it leans over in the air for it. */
    private static final double UP = .12, ACROSS = .5, LEAN = .25;

    private final Pick.Source source;
    private final Predicate<ItemStack> into;
    private int crouch, air, rise, recovery;
    private long startTick;
    private Vec3 lean = Vec3.ZERO;
    private boolean launched, taken, refused;

    public HopPick(Pick.Source source, Predicate<ItemStack> into) {
        this.source = source;
        this.into = into;
    }

    /** Blocks by which this body's highest hop leaves its mouth below {@code at}; 0 or less when it gets there. */
    public static double tooHigh(YukkuriEntity body, Vec3 at) {
        if (BodyAbility.cannotSpring(body)) return Double.POSITIVE_INFINITY;
        return at.y - UP - MouthPlacement.position(body).y - BodyAbility.of(body).hopHeight();
    }

    /** Blocks by which {@code at} lies beyond the mouth from here, up or across. */
    public static double gap(YukkuriEntity body, Vec3 at) {
        return Math.max(tooHigh(body, at), at.subtract(MouthPlacement.position(body)).horizontalDistance() - ACROSS);
    }

    /** It has the thing in its mouth. */
    public boolean taken() { return taken; }

    @Override public String id() { return ID; }

    @Override public Feasibility check(YukkuriEntity body) {
        if (source.item().isEmpty()) return Feasibility.of(Reason.TARGET_GONE, 0, "item_gone");
        if (!body.onGround()) return Feasibility.of(Reason.NO_SUPPORT, 0, "not_standing");
        double high = tooHigh(body, source.at()), gap = source.gap(body);
        return high > 0 ? Feasibility.of(Reason.TOO_HIGH, high, "above_hop")
                : gap > 0 ? Feasibility.of(Reason.NO_CONTACT, gap, "item_out_of_reach") : Feasibility.pass();
    }

    @Override public void start(YukkuriEntity body) { startTick = body.level().getGameTime(); }

    @Override public boolean airborne() { return launched && recovery == 0; }
    @Override public boolean interruptible() { return !airborne(); }
    @Override public boolean brief() { return true; }

    @Override public Progress tick(YukkuriEntity body) {
        long now = body.level().getGameTime();
        if (recovery > 0) return --recovery > 0 ? new Running(recovery, TravelMode.PASS) : ended();
        if (!launched) {
            startTick = now - crouch;
            if (++crouch < Hop.takeoffTicks()) return new Running(100 - crouch, TravelMode.PASS);
            var still = check(body);
            if (!still.ok()) return Outcome.of(still.reason(), still.shortfall(), still.detail());
            double height = BodyAbility.of(body).hopHeight();
            rise = (int) Math.ceil(ArcSolver.flightTicks(height, 0) / 2);
            Vec3 across = source.at().subtract(MouthPlacement.position(body)).multiply(1, 0, 1);
            double far = Math.min(LEAN, across.length());
            lean = far < 1e-3 ? Vec3.ZERO : across.normalize().scale(Ballistic.speedFor(far, rise));
            Motor.takeoff(body, new Vec3(lean.x, ArcSolver.vyFor(height), lean.z), ID);
            launched = true;
            startTick = now - Hop.landingMarker();
            return new Running(60, TravelMode.PASS);
        }
        startTick = now - Hop.landingMarker();
        air++;
        if (!taken && !refused && body.getDeltaMovement().y <= Ballistic.GRAVITY) {
            var take = ItemContact.take(body, new Pick.Source() {
                @Override public ItemStack item() { return source.item(); }
                @Override public double gap(YukkuriEntity mouth) {
                    Vec3 off = source.at().subtract(MouthPlacement.position(mouth));
                    return Math.max(off.y - UP, off.horizontalDistance() - ACROSS);
                }
                @Override public void take() { source.take(); }
                @Override public Vec3 at() { return source.at(); }
            }, 0, into);
            taken = take == MouthReach.Take.TAKEN;
            refused = !taken;
            // Back off the edge it leaned over.
            Motor.velocity(body, new Vec3(-lean.x, body.getDeltaMovement().y, -lean.z), ID);
        }
        if (air > 1 && body.onGround() || body.isInWaterOrBubble()) {
            if (body.onGround()) Motor.velocity(body, Vec3.ZERO, ID);
            recovery = Hop.recoveryTicks();
            return new Running(recovery, TravelMode.PASS);
        }
        return air > 40 ? Outcome.of(Reason.NO_CONTACT, 0, "landing_contact_missing") : new Running(60 - air, TravelMode.PASS);
    }

    private Outcome ended() {
        return taken ? new Outcome.Done("at=" + GameplayLog.at(source.at())) : Outcome.of(Reason.NO_CONTACT, 0, "not_taken");
    }

    @Override public MotionPose pose() { return new MotionPose(CLIP, startTick, false); }

    @Override public String startDetail() { return "item=" + source.item().getItem() + " at=" + GameplayLog.at(source.at()); }

    @Override public String endDetail(Outcome outcome) { return String.format(Locale.ROOT, "airTicks=%d taken=%s", air, taken); }
}

package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.presentation.Facts;
import io.github.longshou.mcyukkuri.entity.presentation.Performances;
import io.github.longshou.mcyukkuri.family.BraidFetch;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.headwear.HatProp;
import io.github.longshou.mcyukkuri.intent.AskLedger;
import io.github.longshou.mcyukkuri.intent.Commitment;
import io.github.longshou.mcyukkuri.intent.DriveWeights;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Grab;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Paddle;
import io.github.longshou.mcyukkuri.motor.action.Release;
import io.github.longshou.mcyukkuri.motor.action.Right;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.geom.BankStand;
import io.github.longshou.mcyukkuri.motor.surface.Floor;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.ThreatReaction;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** One accepted incident: from the bank a faller within a hold's reach of a dry stand is taken straight out and set down ashore;
 *  otherwise close distance from the captain seat, then carry to an admitted seat; with no place on her hull she keeps
 *  holding it and lands the whole family ({@link Ashore#come}), so no young of hers is left on the hull. */
final class Rescue implements Intent {
    private final YukkuriEntity helper, faller;
    private final String incident;
    private final long started;
    /** The family landing the held faller went ashore with: the rescue ends with that landing, not with this one child. */
    private Ashore landing;
    /** She had the faller in her hold: one ending ashore was set down by her, not climbed out by itself. */
    private boolean held;
    /** She already left an overloadable hull to take the faller from the bank this rescue. */
    private boolean fromBank;
    /** She went into the water after her own hull because no bank stand reaches the faller or the hull: the swim is this rescue's. */
    private boolean goingIn;

    Rescue(YukkuriEntity helper, YukkuriEntity faller, String incident) {
        this.helper = helper;
        this.faller = faller;
        this.incident = incident;
        started = helper.level().getGameTime();
        // a new run after an unsuccessful one of the same accepted ask (the incident is still open): its end is told afresh
        AskLedger.server().resumed(incident, helper.getUUID());
        // The one going for the faller says so before it moves (辫子救援：招呼落水的孩子). A faller that cannot see her finds her by this
        // call, so a face she is still holding (the fright of her own climb back) does not silence it: then she calls without a new face.
        if (!Performances.play(helper, "sad.braid_rescue_offer", Facts.of("braid_rescue_offer"))) helper.speakCue("braid_rescue_offer");
        GameplayLog.event(helper, "aquatic", "rescue start faller={} incident={}", faller.getUUID(), incident);
    }

    /** Why she cannot accept this rescue, or null. A missing seat does not refuse a dependent child;
     *  the accepted rescue still needs a reachable destination and physically feasible actions. Sitting in her hull, a child she reads
     *  as sinking it once in her hold (past its capacity) is one she cannot lift from where she is: she does not call it to her. */
    static String refusal(YukkuriEntity parent, YukkuriEntity child) {
        if (child.childhood().canSail() && AquaticLife.selfReliant(child)) return "can_sail";
        var hat = AquaticLife.hat(parent);
        if (hat != null && AquaticLife.aboard(parent, hat) && hat.directLoadRead(parent, child).perceived() > 1) return "sinks_hull";
        return null;
    }

    /** Whether she has anything to reach the faller with: a hull of hers, or a bank stand it lies in reach of. Without either there is
     *  nothing to decide yet: the young may drift in to the bank, or she may get her lost hat back. */
    static boolean hasMeans(YukkuriEntity helper, YukkuriEntity faller) {
        return AquaticLife.hat(helper) != null || HatProp.usable(helper) && helper.life().custody().worn()
                || AquaticLife.ashore(helper) && bankStand(helper, faller, false) != null;
    }

    /** What a run's reach was read from: whether she sits in her hull or stands on the bank, where that is and where the faller is (four
     *  cells wide, so a cell boundary crossed back and forth is not a change). A new run is offered only for facts no failed run had. */
    static List<Object> approach(YukkuriEntity helper, YukkuriEntity faller) {
        var hat = AquaticLife.hat(helper);
        boolean aboard = hat != null && AquaticLife.aboard(helper, hat);
        var at = aboard ? hat.blockPosition() : helper.blockPosition();
        var f = faller.blockPosition();
        return List.of(aboard, AquaticLife.stick(helper), at.getX() >> 2, at.getY(), at.getZ() >> 2, f.getX() >> 2, f.getY(), f.getZ() >> 2);
    }

    String incident() { return incident; }
    YukkuriEntity faller() { return faller; }
    @Override public String id() { return "rescue"; }
    @Override public long deadline() { return started + (long) DriveWeights.of(AquaticGoal.DOMAIN, "rescue_ticks"); }
    @Override public Commitment commitment() {
        // An active rescue is already Tier.URGENT (wins at once, holds against ordinary wants and weaker urgent ones); never HARD.
        return Commitment.SOFT;
    }
    @Override public boolean satisfied() {
        return faller.isAlive() && (AquaticLife.aboard(faller, AquaticLife.hat(helper))
                || AquaticLife.ashore(faller) && (landing == null || landing.satisfied()));
    }
    @Override public List<Method> methods() {
        return List.of(Plan.of("braid_fetch", this::derive), new Plan("carry_ashore",
                () -> faller.getVehicle() != helper ? Feasibility.of(Reason.NO_CONTACT, 0, "not_held")
                        : hullHasPlace(faller) ? Feasibility.of(Reason.NO_SUPPORT, 0, "hull_has_place")
                        : Feasibility.pass(),
                Set.of(Reason.NO_ROOM, Reason.NO_SUPPORT, Reason.NO_CONTACT),
                this::carryAshore));
    }
    /** The hull can still take the faller: a real place, and room under the load rule her own choice follows. */
    private boolean hullHasPlace(YukkuriEntity faller) {
        var hat = AquaticLife.hat(helper);
        return hat != null && hat.restSpot(faller) != null && hat.loadRefusal(helper, faller) == null;
    }
    /** Her own hull in the water belongs to this rescue: a body aboard its hat is not swimming, whatever the water state says. */
    @Override public boolean ownsBodyInWater() { return goingIn || AquaticLife.aboard(helper, AquaticLife.hat(helper)); }

    private List<Supplier<Step>> derive() {
        var hat = AquaticLife.hat(helper);
        // Set down ashore already: only the family landing it went with is left, and that one ended without finishing.
        if (AquaticLife.ashore(faller)) return null;
        if (faller.getVehicle() == helper) {
            held = true;
            var destination = AquaticLife.ashore(helper) ? null : hat;
            return List.of(() -> new Step.Do(helper.family().carry().transfer(destination, new Release(faller, destination))));
        }
        if (!AquaticLife.aboard(helper, hat)) {
            // On the bank with the faller in a hold's reach of a bank stand (the Grab's own reach): she leans over and takes it out
            // there. Only one out of that reach sends her out on her hull to chase it.
            var stand = AquaticLife.ashore(helper) ? bankStand(helper, faller, false) : null;
            if (stand != null) return List.of(() -> SurfaceApproach.arrived(helper, stand) ? null : new Step.Do(Walk.stand(stand, 1)),
                    () -> new Step.Do(helper.family().carry().pickup(faller, null)));
            // An upside-down hull is righted first, then she boards and lifts from it.
            if (hat != null && hat.upsideDown()) return List.of(() -> new Step.Do(new Right(hat, "rescue")));
            // Her hull lies where no bank stand lets her hop or stroke it in: waiting at the bank for it to drift in cannot reach the
            // faller, so she goes in after it and lifts from it (the plan's own reach, not her strength, was the shortfall).
            if (hat != null && helper.childhood().canSail() && !Ferry.canBoard(helper, hat)) {
                GameplayLog.event(helper, "aquatic", "rescue goes in faller={} incident={} reason=hull_out_of_bank_reach hat_distance={} faller_distance={}",
                        faller.getUUID(), incident, Math.round(hat.distanceTo(helper) * 10) / 10.0, Math.round(helper.distanceTo(faller) * 10) / 10.0);
                goingIn = true;
                return List.of(() -> new Step.Sub(Ashore.swimOut(helper)));
            }
            return hat == null && !(HatProp.usable(helper) && helper.life().custody().worn()) ? null
                    : List.of(() -> new Step.Sub(new SetOut.Launch(helper, deadline(), false)));
        }
        // The hull would be overloaded by the faller (her own load rule, the one her choice follows): she does not lift it aboard to
        // sink the hull under both of them. Where a bank stand reaches it she goes ashore and takes it out from there.
        // Once per rescue: a bank she then could not reach from sends her back to the hull's lift, not round again.
        var read = hat.directLoadRead(helper, faller);
        if (!fromBank && !read.accepts() && bankStand(helper, faller, true) != null) {
            fromBank = true;
            GameplayLog.event(helper, "aquatic", "rescue from bank faller={} incident={} reason=hull_full", faller.getUUID(), incident);
            return List.of(Ferry.hopAshore(helper), () -> {
                        var stand = bankStand(helper, faller, false);
                        return stand == null || SurfaceApproach.arrived(helper, stand) ? null : new Step.Do(Walk.stand(stand, 1));
                    }, () -> new Step.Do(helper.family().carry().pickup(faller, null)));
        }
        // Past the hull's own capacity, where a load starts to capsize it, by her read: lifting it into her hold from the hull would
        // throw the hull over with both of them and whoever else is aboard, so from the hull this is no rescue (only a bank stand is).
        if (read.perceived() > 1) {
            GameplayLog.event(helper, "aquatic", "rescue lift refused faller={} incident={} reason=sinks_hull est={} real={}",
                    faller.getUUID(), incident, Math.round(read.perceived() * 1000) / 1000.0, Math.round(read.real() * 1000) / 1000.0);
            return null;
        }
        return Ferry.rescuePickup(helper, hat, faller);
    }

    /** A dry bank stand beside the faller's water (still or running) she can walk to, from which a hold she has for it reaches it where it is now (the
     *  reach the Grab admits: her braid upright or leaning low, else her mouth), nearest first; null when no bank stand reaches it.
     *  From her hull ({@code fromHull}) the walk there starts only after she hops ashore, so its route is read then. */
    private static Vec3 bankStand(YukkuriEntity helper, YukkuriEntity faller, boolean fromHull) {
        var holds = ParentCarry.holdsFor(helper, faller);
        boolean braid = holds.stream().anyMatch(h -> h.reach() == ContactGeometry.Reach.BRAID);
        boolean mouth = holds.stream().anyMatch(h -> h.reach() == ContactGeometry.Reach.MOUTH);
        // Check the helper's current supported footing first (e.g. if knocked onto a lily pad with the faller directly beneath her).
        var here = helper.position();
        if (!helper.isInWaterOrBubble() && SurfaceApproach.supported(helper, here)
                && ((braid && ContactGeometry.braidGap(helper, here, faller) <= 0)
                    || (mouth && ContactGeometry.inMouthReach(helper, here, faller)))) return here;
        double radius = SurfaceApproach.supportRadius(helper);
        var fallerVec = Floor.vec(faller.position());
        int edges = 0;
        double best = Double.POSITIVE_INFINITY;
        for (var edge : Waters.edges(helper, faller.position(), 2, false, p -> helper.level().getFluidState(p).is(FluidTags.WATER))) {
            var centre = edge.brink(radius);
            var normal = Floor.vec(edge.normal());
            var aligned = Floor.point(BankStand.alongFace(Floor.vec(centre), normal, fallerVec));
            var clamped = Floor.point(BankStand.nearest(Floor.vec(edge.edge()), normal, radius, fallerVec));
            edges++;
            for (var at : List.of(aligned, clamped, centre)) {
                double gap = braid ? ContactGeometry.braidGap(helper, at, faller) : Double.POSITIVE_INFINITY;
                best = Math.min(best, gap);
                if ((gap <= 0 || mouth && ContactGeometry.inMouthReach(helper, at, faller))
                        && SurfaceApproach.supported(helper, at) && (fromHull || SurfaceApproach.canApproach(helper, at))) return at;
            }
        }
        int suppressed = GameplayLog.admit(helper, "aquatic", "rescue.bank_reach", 200);
        if (suppressed >= 0) GameplayLog.limitedEvent(helper, "aquatic", suppressed,
                "rescue bank reach none faller={} edges={} holds={} braid_gap={}",
                faller.getUUID(), edges, holds.stream().map(h -> h.reach()).toList(), best);
        return null;
    }

    private List<Supplier<Step>> carryAshore() {
        return List.of(() -> new Step.Sub(landing = Ashore.come(helper)));
    }

    @Override public void ended(IntentRunner.Result result) {
        boolean aboard = AquaticLife.aboard(faller, AquaticLife.hat(helper));
        String outcome = result == IntentRunner.Result.DONE ? aboard ? "rescued" : landing != null || held ? "set_down" : "self_climbed"
                : result.name();
        if (faller.getVehicle() == helper && !aboard) helper.family().carry().finish(faller, "rescue_ended");
        if (result == IntentRunner.Result.DONE && held) {
            // The release ends the lowering pose. Reassure the child through tears before the cue extends the fright face.
            var feeling = helper.mind().feeling();
            if (feeling.shaking() && !feeling.terrified() && feeling.about() == null
                    && !helper.isPanicking() && helper.status().reactions().threat().stage() == ThreatReaction.Stage.NONE
                    && !helper.isOnFire() && !helper.waterDistress().active() && !helper.body().condition().needsPainExpression()
                    && (!helper.faceHeld() || helper.reactingTo("shaken_after")))
                Performances.play(helper, "sad.distress_stage", Facts.of(""));
            helper.speakCue(aboard ? "braid_rescue_safe" : "braid_rescue_safe_ashore");
        }
        AskLedger.server().ended(incident, helper.getUUID(), outcome);
        if (result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST)
            AskLedger.server().failedAt(incident, helper.getUUID(), approach(helper, faller));
        GameplayLog.event(helper, "aquatic", "rescue end result={} outcome={} faller={} incident={} aboard={} last={}",
                result, outcome, faller.getUUID(), incident, aboard, helper.motor().lastDetail());
    }

    /** A protecting parent stays facing an independent child and cries; she never accepts its rescue. Before a child of hers that sails
     *  but is still her family child ({@code graceUntil} > 0) she watches only for the grace in which it tries its own way out; the
     *  watch then ends with no word to the ledger, and her decision to rescue it is drawn afterwards like any other. */
    static final class Watch implements Intent {
        private static final int REFACE = 20, TEARS = 40;
        private final YukkuriEntity parent, faller;
        private final String incident;
        private final long started, graceUntil;
        private final boolean tearful;

        Watch(YukkuriEntity parent, YukkuriEntity faller, String incident, long graceUntil) {
            this.parent = parent; this.faller = faller; this.incident = incident; this.graceUntil = graceUntil;
            started = parent.level().getGameTime();
            // a cool parent only watches; an attached one cries
            tearful = graceUntil == 0 || parent.life().personality().temperament().attached() >= .5;
            Performances.play(parent, "sad.water_watch", Facts.of("").band(tearful ? "attached" : "cool"));
            if (graceUntil == 0) GameplayLog.event(parent, "aquatic", "watch start faller={} incident={} reason=can_sail", faller.getUUID(), incident);
            else GameplayLog.event(parent, "aquatic", "rescue grace faller={} incident={} grace={}", faller.getUUID(), incident, graceUntil - started);
        }
        YukkuriEntity faller() { return faller; }
        String incident() { return incident; }
        long graceUntil() { return graceUntil; }
        @Override public String id() { return "watch_water"; }
        @Override public long deadline() { return started + (long) DriveWeights.of(AquaticGoal.DOMAIN, "rescue_ticks"); }
        @Override public boolean satisfied() {
            return !faller.isInWaterOrBubble() || !incident.equals(AskLedger.server().openOf(faller.getUUID(), "water"))
                    || graceUntil > 0 && parent.level().getGameTime() >= graceUntil;
        }
        @Override public List<Method> methods() { return List.of(Plan.of("tearful_watch", this::derive)); }
        private float yaw() { return SurfaceApproach.yaw(parent.position(), faller.position()); }
        private List<Supplier<Step>> derive() {
            return List.of(() -> new Step.Do(new Face(yaw())), () -> new Step.Wait(() -> {
                if ((parent.level().getGameTime() - started) % TEARS == 0) Performances.play(parent, "sad.water_watch", Facts.of("").band(tearful ? "attached" : "cool"));
                return satisfied() || Math.abs(Mth.wrapDegrees(yaw() - parent.yBodyRot)) > REFACE;
            }, (int) Math.max(1, deadline() - parent.level().getGameTime()), Behaviors.BOAT_REASSURE));
        }
        @Override public void ended(IntentRunner.Result result) {
            if (graceUntil == 0) AskLedger.server().ended(incident, parent.getUUID(), result == IntentRunner.Result.DONE ? "watched" : result.name());
            GameplayLog.event(parent, "aquatic", "watch end result={} faller={} incident={}", result, faller.getUUID(), incident);
        }
    }
}

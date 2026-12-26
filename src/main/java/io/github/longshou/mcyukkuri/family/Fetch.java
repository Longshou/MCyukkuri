package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.HostIntent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.action.Grab;
import io.github.longshou.mcyukkuri.motor.action.Release;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;

/**
 * One dependent young off a host and down to supported ground outside the host's brim: walk to a stand outside the brim on
 * its side, grab it with the shared host lift (the carrier turns only as far as the braid needs, the braid lifts the young over the brim
 * and swings it aside onto the ground beside the carrier, clear of the brim) and release it there. The carrier never turns away
 * with it; never puts it back into the hat, never moves it to a landing spot, and a refused step ends the method with its
 * reason so the runner picks the other method.
 */
public final class Fetch implements HostIntent {
    /** One young; the parent intent's own deadline bounds the whole unload. */
    static final int DEADLINE_TICKS = 600;

    private final YukkuriEntity child;
    private final YukkuriEntity taker;
    private final PlacedHatEntity hat;
    private final long started;
    private boolean fallbackExit;

    /** Maximum distance (blocks) from the catch hat for a mother to count as beside it when setting a newborn down. */
    private static final double MOTHER_NEAR_HAT = 6.0;

    public Fetch(YukkuriEntity child, YukkuriEntity taker, PlacedHatEntity hat) {
        this.child = child;
        this.taker = taker;
        this.hat = hat;
        this.started = hat.level().getGameTime();
    }

    @Override public String id() { return "fetch"; }

    /** The host this fetch empties; {@code unloadRequested(YukkuriEntity)} names this young only while {@link SelfExit} asks it off. */
    @Override public SurfaceHost host() { return hat; }

    @Override public java.util.UUID unloadTarget() { return fallbackExit ? child.getUUID() : null; }

    /** Free on supported ground: not on the host, not in a hold, and something carries its feet. */
    @Override public boolean satisfied() {
        if (!(Attach.of(child) instanceof AttachState.Free free) || free.inWater()) return false;
        return child.onGround() || SurfaceApproach.supported(child, child.position());
    }

    @Override public long deadline() { return started + DEADLINE_TICKS; }

    @Override public IntentRunner.Target worldFacts() {
        return new IntentRunner.Target(child.position(), hat.position(), Encounter.hostBlockers(taker, hat));
    }

    /**
     * The intent ended without the young down — stopped by its parent, interrupted, out of time or out of attempts — while
     * the taker still carries it. The ordinary set-down goal inherits the actual attempt and keeps the hold until a
     * supported release is possible; an unchanged failure does not start again under its new owner.
     */
    @Override public void ended(IntentRunner.Result result) {
        if (result == IntentRunner.Result.DONE || !held()) return;
        taker.family().carry().finish(child, "fetch_ended");
        GameplayLog.event(taker, "family", "fetch handoff child={} result={} held=true", child.getUUID(), result);
    }

    /** Babies and young still needing newborn care are lifted with the braid first; hopping out is only a fallback when nobody can lift them. */
    public static boolean prefersLift(YukkuriEntity child) {
        return child.family().stage() == FamilyLife.Stage.BABY || child.childhood().needsNewbornCare();
    }

    /** True when {@code taker} is able to lift {@code child} off {@code host} (braid first, or another hold if free). */
    public static boolean canLift(YukkuriEntity taker, YukkuriEntity child, SurfaceHost host) {
        if (taker == null || child == null || taker == child || !taker.isAlive() || taker.inert()
                || taker.body().condition().dying() || taker.level() != child.level()) return false;
        if (ContactGeometry.braided(taker)) {
            String problem = ParentCarry.holdProblem(taker, child, ParentCarry.Hold.BRAID, false, host);
            if (problem == null || problem.equals("occupied") || problem.equals("braid_occupied")) return true;
        }
        return !ParentCarry.holdsFor(taker, child).isEmpty();
    }

    /** True when a living, awake, nearby caregiver (or the hat's owner) is able to lift or is tending {@code child} on {@code host}. */
    public static boolean hasCapableParent(YukkuriEntity child, SurfaceHost host) {
        if (child == null || host == null || !(child.level() instanceof ServerLevel level)) return false;
        var hostEntity = host.entity();
        var ids = new java.util.LinkedHashSet<java.util.UUID>();
        for (var id : child.family().caregiverIds()) if (id != null) ids.add(id);
        if (host instanceof PlacedHatEntity placed && placed.ownerYukkuri() != null) ids.add(placed.ownerYukkuri());
        for (var id : ids) {
            if (!(level.getEntity(id) instanceof YukkuriEntity parent) || parent == child || !parent.isAlive()
                    || parent.inert() || parent.body().condition().dying() || parent.level() != level) continue;
            if (parent.distanceToSqr(hostEntity) > 24 * 24 && parent.getVehicle() != hostEntity) continue;
            boolean tending = parent.family().birthDuty() || parent.family().laboring() || parent.family().carryingOrLifting();
            boolean ownerDead = host instanceof PlacedHatEntity p && p.ownerYukkuri() != null
                    && FamilyData.get(level).person(p.ownerYukkuri()) instanceof FamilyData.Person rec
                    && rec.status == FamilyData.Status.DEAD;
            boolean may = FamilyDutyMath.mayEmptyHat(host instanceof PlacedHatEntity,
                    host instanceof PlacedHatEntity p && id.equals(p.ownerYukkuri()), ownerDead);
            if (tending || may && !parent.life().isSleeping() && canLift(parent, child, host)) return true;
        }
        return false;
    }

    /** True when {@code taker} currently has a hold that can lift {@code child} off {@code hat} (braid first, or mouth if the braid is occupied/lost). */
    private boolean canLift() {
        return canLift(taker, child, hat);
    }

    @Override public List<Method> methods() {
        return FamilyDutyMath.assistFirst(prefersLift(child), canLift())
                ? List.of(new Assist(), new SelfExit())
                : List.of(new SelfExit(), new Assist());
    }

    private boolean held() { return child.getVehicle() == taker; }

    /**
     * For older young, every able rider gets its own opportunity to hop off first. For newborns, this is the fallback
     * only after {@link Assist} cannot lift it (braid hurt/occupied/lost, unreachable, or stalled for long).
     */
    private final class SelfExit implements Method {
        @Override public String id() { return "self_exit"; }
        @Override public Feasibility applicable() {
            if (!Unload.onHost(child, hat) || !BodyAbility.of(child).canJump())
                return Feasibility.of(Reason.NO_SUPPORT, 0, "needs_lift");
            if (prefersLift(child) || hat.level().getGameTime() < started + Unload.HOP_WAIT_TICKS)
                return Feasibility.pass();
            return Feasibility.of(Reason.NO_SUPPORT, 0, "needs_lift");
        }
        @Override public Set<Reason> reduces() {
            return Set.of(Reason.NO_ROOM, Reason.NO_CONTACT, Reason.NO_SUPPORT, Reason.NO_PROGRESS, Reason.TOO_FAR, Reason.TOO_HIGH);
        }
        @Override public Step next() {
            fallbackExit = true;
            long waitUntil = prefersLift(child)
                    ? Math.min(deadline(), hat.level().getGameTime() + Unload.HOP_WAIT_TICKS)
                    : started + Unload.HOP_WAIT_TICKS;
            return new Step.Wait(Fetch.this::satisfied,
                    (int) Math.max(1, waitUntil - hat.level().getGameTime()), "child_hop");
        }
    }

    private final class Assist implements Method {
        @Override public String id() { return "assist"; }
        @Override public Feasibility applicable() {
            if (!child.isAlive()) return Feasibility.of(Reason.TARGET_GONE, 0, "child_gone");
            if (prefersLift(child) && !held() && !canLift()) return Feasibility.of(Reason.NO_SUPPORT, 0, "cannot_lift");
            return Feasibility.pass();
        }
        @Override public Set<Reason> reduces() { return Set.of(Reason.NO_PROGRESS, Reason.NO_SUPPORT); }
        @Override public Step next() {
            if (!child.isAlive()) return null;
            if (!held()) {
                var grip = new Grab(child, hat).grip(taker);
                if (Unload.onHost(child, hat) && grip.possible()) return new Step.Do(grip.action());
                int wait = (int) Math.max(1, Math.min(deadline() - hat.level().getGameTime(), Unload.HOP_WAIT_TICKS));
                return new Step.Wait(() -> satisfied() || !child.isAlive() || held()
                        || Unload.onHost(child, hat) && new Grab(child, hat).grip(taker).possible(),
                        wait, "child_to_edge");
            }
            child.life().wakeInHat();
            var mother = motherNearHat();
            var release = mother == null ? new Release(child) : Release.near(child, mother.position());
            return new Step.Do(taker.family().carry().transfer(hat, release));
        }

        private YukkuriEntity motherNearHat() {
            var id = child.family().mother();
            if (id == null || !(hat.level() instanceof ServerLevel server)
                    || !(server.getEntity(id) instanceof YukkuriEntity mom) || !mom.isAlive()) return null;
            if (mom.level() != hat.level() || mom.distanceToSqr(hat) > MOTHER_NEAR_HAT * MOTHER_NEAR_HAT) return null;
            return mom;
        }
    }
}

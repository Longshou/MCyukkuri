package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.HatGeometry;
import io.github.longshou.mcyukkuri.intent.HostIntent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Method;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.action.Release;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.Set;
import net.minecraft.world.phys.Vec3;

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
    /** The family pickup's navigation coefficient, so the taker walks at the speed its other pickups use. */
    private static final double STAND_SPEED = 1.1;
    /** Bearings round the brim tried for a stand: the young's own first, then eighths either side. */
    private static final int STAND_TRIES = 8;

    private final YukkuriEntity child;
    private final YukkuriEntity taker;
    private final PlacedHatEntity hat;
    private final long started;

    public Fetch(YukkuriEntity child, YukkuriEntity taker, PlacedHatEntity hat) {
        this.child = child;
        this.taker = taker;
        this.hat = hat;
        this.started = hat.level().getGameTime();
    }

    @Override public String id() { return "fetch"; }

    /** The host this fetch empties; {@code unloadRequested()} therefore stays derivable while the taker carries. */
    @Override public SurfaceHost host() { return hat; }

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

    @Override public List<Method> methods() {
        return List.of(new SelfExit(), new Assist());
    }

    /**
     * Where the taker stands to reach the young: outside the brim by its own footprint ({@link HatGeometry#outside}) on the
     * young's bearing from the hat's middle (the taker's for a young in the middle), else the next bearings either side; the
     * first with a floor the taker can get to. Nothing is reserved.
     */
    private Vec3 stand() {
        if (SurfaceApproach.supported(taker, taker.position()) && ContactGeometry.reachesFrom(taker, taker.position(), child)) return taker.position();
        var centre = hat.position();
        var toward = child.position().subtract(centre).multiply(1, 0, 1);
        if (toward.lengthSqr() < .01) toward = taker.position().subtract(centre).multiply(1, 0, 1);
        for (int i = 0; i < STAND_TRIES; i++) {
            float turn = (float) ((i + 1) / 2 * (i % 2 == 0 ? 1 : -1) * Math.PI / 4);
            var at = SurfaceApproach.floor(taker, HatGeometry.outside(hat, taker, centre.add(toward.yRot(turn)), 0));
            if (at != null && ContactGeometry.reachesFrom(taker, at, child) && (SurfaceApproach.arrived(taker, at) || SurfaceApproach.canApproach(taker, at))) return at;
        }
        return null;
    }

    private boolean held() { return child.getVehicle() == taker; }

    /** Every able young gets its own opportunity, including after another young needed a lift. */
    private final class SelfExit implements Method {
        @Override public String id() { return "self_exit"; }
        @Override public Feasibility applicable() {
            return Unload.onHost(child, hat) && BodyAbility.of(child).canJump()
                    && hat.level().getGameTime() < started + Unload.HOP_WAIT_TICKS
                    ? Feasibility.pass() : Feasibility.of(Reason.NO_SUPPORT, 0, "needs_lift");
        }
        @Override public Set<Reason> reduces() { return Set.of(Reason.NO_ROOM); }
        @Override public Step next() {
            return new Step.Wait(Fetch.this::satisfied,
                    (int) Math.max(1, started + Unload.HOP_WAIT_TICKS - hat.level().getGameTime()), "child_hop");
        }
    }

    private final class Assist implements Method {
        @Override public String id() { return "assist"; }
        @Override public Feasibility applicable() {
            return child.isAlive() ? Feasibility.pass() : Feasibility.of(Reason.TARGET_GONE, 0, "child_gone");
        }
        @Override public Set<Reason> reduces() { return Set.of(Reason.NO_PROGRESS, Reason.NO_SUPPORT); }
        @Override public Step next() {
            if (!child.isAlive()) return null;
            if (held()) child.life().wakeInHat();
            else {
                var at = stand();
                if (at == null || !Unload.onHost(child, hat))
                    return new Step.Wait(() -> satisfied() || !child.isAlive() || Unload.onHost(child, hat) && stand() != null,
                            (int) Math.max(1, deadline() - hat.level().getGameTime()), "child_to_edge");
                if (!SurfaceApproach.arrived(taker, at)) return new Step.Do(Walk.stand(at, STAND_SPEED, SurfaceApproach.ARRIVAL));
            }
            return new Step.Do(taker.family().carry().transfer(hat, new Release(child)));
        }
    }
}

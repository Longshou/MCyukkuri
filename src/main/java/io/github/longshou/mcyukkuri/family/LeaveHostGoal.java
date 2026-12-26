package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Chooser;
import io.github.longshou.mcyukkuri.intent.Desire;
import io.github.longshou.mcyukkuri.intent.Drive;
import io.github.longshou.mcyukkuri.intent.DriveGoal;
import io.github.longshou.mcyukkuri.intent.ExecutorGate.Step;
import io.github.longshou.mcyukkuri.intent.Intent;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.Tier;
import io.github.longshou.mcyukkuri.intent.WorldSignature;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import java.util.EnumSet;
import java.util.List;

/**
 * A young on a host that asks to be unloaded leaves it on its own; a crawler on an attended host (a catcher watching) crawls
 * to the brim on the attendant's side instead. The triggers are the host's {@code unloadRequested()} and {@code attended()},
 * derived from the running intents of the bodies near it; nothing is stored. A newborn first wakes where it landed.
 *
 * <p>The whole body of the goal is one {@link GetTo} run, and the goal only releases the body once that intent has ended:
 * a young that is grabbed mid-step therefore ends its own intent DONE instead of being reported as interrupted.
 */
public final class LeaveHostGoal extends DriveGoal {
    private final YukkuriEntity child;
    private IntentRunner runner;
    private SurfaceHost host;
    private SurfaceHost unattendedHost;
    private int unattendedTicks;
    /** The run is the unload ask's (off the host), not the gathering at the attendant's side. */
    private boolean leave;
    private record Ended(WorldSignature world, Object exit, boolean leave) {}

    public LeaveHostGoal(YukkuriEntity child) {
        super(child);
        this.child = child;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    private int patience() {
        var traits = child.life().personality().temperament();
        return FamilyDutyMath.unattendedExitTicks(traits.curious(), traits.timid());
    }

    /** Advances the catch-hat unattended clock once per entity tick; brief flickers pause rather than reset it. */
    public void tickClock() {
        if (!Fetch.prefersLift(child) || !(Attach.of(child) instanceof AttachState.OnHost on)
                || !(on.host() instanceof PlacedHatEntity placed) || !placed.catches()
                || !BodyAbility.of(child).canJump()) {
            unattendedHost = null;
            unattendedTicks = 0;
            return;
        }
        var surface = on.host();
        if (unattendedHost != surface) {
            unattendedHost = surface;
            unattendedTicks = 0;
        }
        if (!child.life().isSleeping() && !child.body().condition().dying() && !child.firstWaking()
                && !surface.attended() && !surface.unloadRequested(child)
                && !Fetch.hasCapableParent(child, surface)) {
            unattendedTicks++;
        }
    }

    /** True when a newborn has sat on a catch hat unattended for longer than its patience (read-only). */
    private boolean unattendedFallback(SurfaceHost surface) {
        return unattendedHost == surface && !surface.attended() && !surface.unloadRequested(child)
                && !Fetch.hasCapableParent(child, surface) && unattendedTicks >= patience();
    }

    /** The host this young rides that wants its young off, or (a crawler or newborn not yet at the brim on that side) is attended; else null. */
    private SurfaceHost unloadHost() {
        if (child.life().isSleeping() || child.body().condition().dying() || child.firstWaking()) return null;
        if (!(Attach.of(child) instanceof AttachState.OnHost on)) return null;
        var surface = on.host();
        if (surface.unloadRequested(child) || unattendedFallback(surface)) return surface;
        if (surface.attended() && (child.crawler() || Fetch.prefersLift(child)) && !GetTo.gathered(child, surface)) return surface;
        return null;
    }

    private boolean wantsLeave(SurfaceHost surface) {
        return surface.unloadRequested(child) || unattendedFallback(surface);
    }

    @Override protected boolean eligible() { return runner != null || unloadHost() != null; }
    @Override protected List<Desire> wants() {
        var surface = runner == null ? unloadHost() : host;
        boolean unload = runner != null && leave || wantsLeave(surface);
        return List.of(Desire.offer("host", unload ? "leave" : "gather", surface.entity().getUUID(), unload ? 95 : 60, 0,
                unload ? Tier.URGENT : Tier.ORDINARY, () -> ended(surface, unload), () -> "unload=" + unload));
    }

    /** Where the young and its host are, who rides or stands beside the host, and actual exit feasibility: what can change the way off. */
    private Ended ended(SurfaceHost host, boolean wantsLeave) {
        var world = WorldSignature.of(child.position(), host.entity().position(), Encounter.hostBlockers(child, host.entity()));
        return new Ended(world, new GetTo(child, host, wantsLeave).exitFacts(), wantsLeave);
    }

    /**
     * Runs exactly as long as its intent: the host only has to ask once. The ask is derived from the taker's running intent,
     * and the taker is between two body actions for the tick in which it hands the work to its own {@code Fetch}, so a
     * single unanswered tick must not read as a withdrawal. The young's own intent is bounded by its deadline and its one wait.
     */
    @Override public boolean stillValid() { return leave || !host.unloadRequested(child); }
    @Override public Intent runningIntent() { return runner == null ? null : runner.intent(); }

    @Override public boolean begin(Chooser.Offer<Drive.Executor> offer) {
        host = unloadHost();
        leave = wantsLeave(host);
        runner = new IntentRunner(child, new GetTo(child, host, leave), "leave_host");
        runner.start(child.drive().startDetail(offer));
        return true;
    }

    @Override public Step advance() {
        runner.tick();
        return switch (runner.result()) {
            case RUNNING -> Step.RUNNING;
            case EXHAUSTED, LOST -> Step.FAILED;
            default -> Step.DONE;
        };
    }

    @Override public void end(String reason) {
        if (runner.result() == IntentRunner.Result.RUNNING) runner.stop(reason);
        runner = null;
        host = null;
    }
}

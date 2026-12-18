package io.github.longshou.mcyukkuri.family;

import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.intent.IntentRunner;
import io.github.longshou.mcyukkuri.intent.WorldSignature;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import java.util.EnumSet;
import net.minecraft.world.entity.ai.goal.Goal;

/**
 * A young on a host that asks to be unloaded leaves it on its own; a crawler on an attended host (a catcher watching) crawls
 * to the brim on the attendant's side instead. The triggers are the host's {@code unloadRequested()} and {@code attended()},
 * derived from the running intents of the bodies near it; nothing is stored. A newborn first wakes where it landed.
 *
 * <p>The whole body of the goal is one {@link GetTo} run, and the goal only releases the body once that intent has ended:
 * a young that is grabbed mid-step therefore ends its own intent DONE instead of being reported as interrupted.
 */
public final class LeaveHostGoal extends Goal {
    private final YukkuriEntity child;
    private IntentRunner runner;
    private SurfaceHost host;
    /** The run is the unload ask's (off the host), not the gathering at the attendant's side. */
    private boolean leave;
    /** The world and exit conditions a run ended EXHAUSTED/LOST under; the same conditions may not restart it until they change. */
    private Ended ended;
    private record Ended(WorldSignature world, Object exit, boolean leave) {}

    public LeaveHostGoal(YukkuriEntity child) {
        this.child = child;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    /** The host this young rides that wants its young off, or (a crawler not yet at the brim on that side) is attended; else null. */
    private SurfaceHost unloadHost() {
        if (child.life().isSleeping() || child.body().condition().dying() || child.firstWaking()) return null;
        if (!(Attach.of(child) instanceof AttachState.OnHost on)) return null;
        var host = on.host();
        return host.unloadRequested() || host.attended() && child.crawler() && !GetTo.gathered(child, host) ? host : null;
    }

    /**
     * A run that ended EXHAUSTED or LOST keeps its world and exit conditions: the same run is not started again until the young,
     * its host, nearby blockers or actual exit feasibility (cleared stand, restored support, jump ability) have changed.
     */
    @Override public boolean canUse() {
        SurfaceHost host = unloadHost();
        if (host == null) return false;
        if (ended == null) return true;
        boolean wantsLeave = host.unloadRequested();
        if (wantsLeave != ended.leave() || !ended(host, wantsLeave).equals(ended)) {
            ended = null;
            return true;
        }
        return false;
    }

    /** Where the young and its host are, who rides or stands beside the host, and actual exit feasibility: what can change the way off. */
    private Ended ended(SurfaceHost host, boolean wantsLeave) {
        var world = WorldSignature.of(child.position(), host.entity().position(), Encounter.hostBlockers(child, host.entity()));
        return new Ended(world, GetTo.exitFacts(child, host, wantsLeave), wantsLeave);
    }

    /**
     * Runs exactly as long as its intent: the host only has to ask once. The ask is derived from the taker's running intent,
     * and the taker is between two body actions for the tick in which it hands the work to its own {@code Fetch}, so a
     * single unanswered tick must not read as a withdrawal. The young's own intent is bounded by its deadline and its one wait.
     */
    @Override public boolean canContinueToUse() {
        // Gathering gives way at once to an unload ask.
        return runner != null && runner.result() == IntentRunner.Result.RUNNING && (leave || !host.unloadRequested());
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override public void start() {
        var host = unloadHost();
        if (host == null) return;
        this.host = host;
        leave = host.unloadRequested();
        runner = new IntentRunner(child, new GetTo(child, host, leave), "leave_host");
        runner.start();
    }

    @Override public void tick() {
        if (runner != null) runner.tick();
    }

    @Override public void stop() {
        if (runner == null) return;
        runner.stop("leave_host_stop");
        var result = runner.result();
        ended = (result == IntentRunner.Result.EXHAUSTED || result == IntentRunner.Result.LOST)
                && host != null && !host.entity().isRemoved() ? ended(host, leave) : null;
        runner = null;
        host = null;
    }
}

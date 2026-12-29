package io.github.longshou.mcyukkuri.intent;

import io.github.longshou.mcyukkuri.entity.Encounter;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Get to a stand: walk there (around a partner body when named), turn to the stand's yaw, then one closing action; arrival and facing are shared facts, a deadline is the caller's. */
public final class GoTo implements Intent {
    private final String id;
    private final YukkuriEntity body;
    private Vec3 target;
    private final long deadline;
    private Walk walk;
    private Entity avoid;
    private boolean against;
    private boolean haltOnDone = true;
    /** How near a contact stand counts as reached by the walk itself (blocks). */
    public static final double CONTACT_ARRIVED = .3;
    private double speed = 1;
    private float yaw = Float.NaN;
    private BooleanSupplier until;
    private Supplier<Action> then;

    public GoTo(String id, YukkuriEntity body, Vec3 target, long deadline) {
        this.id = id;
        this.body = body;
        this.target = target;
        this.deadline = deadline;
    }

    public GoTo speed(double value) {
        speed = value;
        if (walk != null) walk.speed(value);
        return this;
    }

    /** Whether arriving stops horizontal momentum immediately (true for tight stands/final legs; false for passing legs and wide radii). */
    public GoTo haltOnDone(boolean value) {
        haltOnDone = value;
        if (walk != null) walk.haltOnDone(value);
        return this;
    }

    public GoTo around(Entity other) { avoid = other; return this; }

    /** The stand is a contact stand pressed against {@code partner}'s body, so it may overlap the partner's clearance margin; only its core is kept off the route. */
    public GoTo against(Entity partner) { avoid = partner; against = true; return this; }

    public GoTo facing(float value) { yaw = value; return this; }

    /** The fact that ends the intent instead of "at the stand, facing its yaw". */
    public GoTo until(BooleanSupplier fact) { until = fact; return this; }

    /** The one action done at the stand. */
    public GoTo then(Supplier<Action> action) { then = action; return this; }

    /** At the stand and, when a yaw is given, turned to it (the yaw Face completes on, not the head's). */
    public static boolean at(YukkuriEntity body, Vec3 stand, float yaw) {
        return SurfaceApproach.arrived(body, stand)
                && (Float.isNaN(yaw) || Math.abs(Mth.wrapDegrees(yaw - body.yBodyRot)) <= Face.FACE_ARRIVED);
    }

    @Override public String id() { return id; }

    @Override public boolean satisfied() { return until != null ? until.getAsBoolean() : at(body, target, yaw); }

    @Override public long deadline() { return deadline; }

    /** Around the partner first, the plain route second; one method only when an action closes it (no second try of it). */
    @Override public List<Method> methods() {
        return avoid == null || then != null || against ? List.of(new Route(avoid)) : List.of(new Route(avoid), new Route(null));
    }

    /** Source selection and execution must agree on the first leg, including the final approach on a short route. */
    private static Vec3 firstLeg(YukkuriEntity body, Vec3 stand) {
        var leg = SurfaceApproach.dryLeg(body, stand);
        return leg != null && (SurfaceApproach.arrived(body, stand) || SurfaceApproach.canApproach(body, leg)) ? leg : null;
    }

    /** The stand drifted on with the body it belongs to: the walk under way goes along without stopping. False when it has to start anew. */
    private boolean follow(Vec3 leg, Vec3 stand) {
        if (walk == null || body.motor().current() != walk || !walk.follow(body, leg)) return false;
        walk.legTo(stand);
        target = stand;
        return true;
    }

    private final class Route implements Method {
        private final Entity around;
        private boolean acted;
        private Vec3 leg;

        private Route(Entity around) { this.around = around; }

        @Override public String id() { return around == null ? "walk" : "walk_around"; }

        @Override public Feasibility applicable() {
            leg = firstLeg(body, target);
            return leg != null ? Feasibility.pass() : Feasibility.of(Reason.NO_PATH, 0, "no_route");
        }

        @Override public Set<Reason> reduces() { return Set.of(Reason.NO_PATH, Reason.NO_PROGRESS); }

        @Override public Step next() {
            // Pushed off the stand: walk and turn back, and the closing action may run again from there (a wait, not a second try).
            if (!SurfaceApproach.arrived(body, target)) {
                acted = false;
                if (leg == null) leg = SurfaceApproach.dryLeg(body, target);
                // Beside a leg nobody can stand on it has come as near as it can: walking there once more moves nothing.
                if (leg == null || SurfaceApproach.arrived(body, leg) || walk != null && walk.endsBeside(body, leg)) return null;
                walk = (against ? Walk.against(leg, speed, CONTACT_ARRIVED, around) : Walk.to(leg, speed, around)).legTo(target).haltOnDone(haltOnDone);
                leg = null;
                return new Step.Do(walk);
            }
            if (!at(body, target, yaw)) { acted = false; return new Step.Do(new Face(yaw)); }
            if (then == null || acted) return null;
            acted = true;
            return new Step.Do(then.get());
        }
    }
    /**
     * A goal following a live stand keeps its walk until the stand changes or the actual contact is met. It ends {@code DONE} there and
     * {@code EXHAUSTED} once walking brings the body no nearer, so its caller keeps no clock beside it.
     */
    public static final class Travel {
        /** How far a followed stand may drift from the one the walk was planned to before it is another stand (blocks). */
        private static final double STAND_DRIFT = .25;
        private IntentRunner runner;
        private final TravelRetry retry = new TravelRetry();
        private int doneNoReach;
        private Vec3 doneAt;

        private static WorldSignature worldAt(YukkuriEntity body, Vec3 stand) {
            return WorldSignature.of(stand, body.position(), Encounter.occupantIds(body, stand));
        }

        /**
         * A failed source outlives its task. A different stand, route, starting place or occupant can reopen it. The walk under way to
         * it is not asked again: a body that stands in a doorway for a moment closes the way to a fresh look, and the walk itself knows
         * how to get past it and when to give up.
         */
        public boolean admits(YukkuriEntity body, Vec3 stand) {
            if (body.getNavigation() instanceof YukkuriGroundNavigation ground && ground.refuses(stand)) return false;
            if (active() && ((GoTo) runner.intent()).target.distanceTo(stand) < TravelRetry.ELSEWHERE) return true;
            var world = worldAt(body, stand);
            long now = body.level().getGameTime();
            Vec3[] probed = new Vec3[1];
            boolean[] didProbe = new boolean[1];
            if (!retry.allows(world, now, () -> {
                didProbe[0] = true;
                return probed[0] = firstLeg(body, stand);
            })) return false;
            return (didProbe[0] ? probed[0] : firstLeg(body, stand)) != null;
        }

        /** Whether a walk is under way. */
        public boolean active() { return runner != null; }

        /** Whether a walk has failed that nothing has reopened yet: only then is {@link #admits} worth its probe. */
        public boolean failed() { return retry.active(); }

        /** Pure O(1) candidate filter (no entity query when memory is empty): true when navigation refuses {@code stand} or retry memory holds it closed. */
        public boolean refusedOrFailed(YukkuriEntity body, Vec3 stand) {
            if (body.getNavigation() instanceof YukkuriGroundNavigation ground && ground.refuses(stand)) return true;
            if (!retry.active()) return false;
            if (active() && ((GoTo) runner.intent()).target.distanceTo(stand) < TravelRetry.ELSEWHERE) return false;
            return retry.heldClosed(worldAt(body, stand), body.level().getGameTime());
        }

        /** True when a recent failed walk from near this walker's current spot targeted within {@code radius} blocks of {@code stand}. */
        public boolean failedNear(YukkuriEntity body, Vec3 stand, double radius) {
            return retry.active() && retry.failedNear(stand.x, stand.y, stand.z, body.getX(), body.getY(), body.getZ(), radius, body.level().getGameTime());
        }

        /** Records an external failure at {@code stand} (such as a failed harvest on arrival), skipping only that stand. */
        public void fail(YukkuriEntity body, Vec3 stand) {
            retry.failedStand(worldAt(body, stand), firstLeg(body, stand), body.level().getGameTime());
        }

        public IntentRunner.Result tick(String id, YukkuriEntity body, Vec3 stand, double speed, BooleanSupplier reached) {
            return tick(id, body, stand, speed, reached, null, false, true);
        }

        public IntentRunner.Result tick(String id, YukkuriEntity body, Vec3 stand, double speed, BooleanSupplier reached, Entity avoid) {
            return tick(id, body, stand, speed, reached, avoid, false, true);
        }

        /** Same as {@link #tick}, keeping momentum on completion (intermediate waypoints and wide-radius follows or piles). */
        public IntentRunner.Result tickPassing(String id, YukkuriEntity body, Vec3 stand, double speed, BooleanSupplier reached) {
            return tick(id, body, stand, speed, reached, null, false, false);
        }

        public IntentRunner.Result tickPassing(String id, YukkuriEntity body, Vec3 stand, double speed, BooleanSupplier reached, Entity avoid) {
            return tick(id, body, stand, speed, reached, avoid, false, false);
        }

        /** The same walk to a contact stand pressed against {@code partner}'s body. */
        public IntentRunner.Result tickAgainst(String id, YukkuriEntity body, Vec3 stand, double speed, BooleanSupplier reached,
                                               Entity partner) {
            return tick(id, body, stand, speed, reached, partner, true, true);
        }

        private IntentRunner.Result tick(String id, YukkuriEntity body, Vec3 stand, double speed, BooleanSupplier reached, Entity avoid,
                                         boolean against, boolean haltOnDone) {
            if (reached.getAsBoolean()) {
                stop("reached");
                retry.clear();
                doneNoReach = 0;
                doneAt = null;
                return IntentRunner.Result.DONE;
            }
            // A live stand beside a body that sways or shifts moves a little every tick: that is the same stand. One that drifts on
            // takes the walk along: a walk started anew for each step of the other body would never get up to its pace. A stand beside
            // one body is the same errand on whichever side of it the stand lies now.
            if (runner == null) retry.setOut();
            else {
                // The contact is with the body where it is now, not where it was when the walk began.
                var route = ((GoTo) runner.intent()).until(reached).speed(speed).haltOnDone(haltOnDone);
                double moved = route.target.distanceTo(stand);
                boolean same = route.avoid == avoid && route.against == against;
                // At the place it set out for while the stand has shifted a little since: the rest is a new walk, not a failed one.
                boolean beside = body.motor().current() != route.walk
                        && SurfaceApproach.arrived(body, route.target) && !SurfaceApproach.arrived(body, stand);
                boolean keepGoing = false;
                if (!beside && same && moved > STAND_DRIFT) {
                    var leg = firstLeg(body, stand);
                    if (leg != null && (avoid != null || moved < TravelRetry.ELSEWHERE) && route.follow(leg, stand)) {
                        keepGoing = true;
                    } else if (leg == null && body.motor().current() == route.walk && !SurfaceApproach.arrived(body, route.target)) {
                        // Moving target briefly stepped off a routable cell: finish toward the last good spot and replan from there.
                        keepGoing = true;
                    }
                }
                if (beside || moved > STAND_DRIFT && !keepGoing) {
                    stop();
                    if (!same || moved >= TravelRetry.ELSEWHERE) retry.setOut();
                    else if (!retry.leadsOn(body.getX(), body.getY(), body.getZ())) {
                        GameplayLog.event(body, "intent", "no nearer id={} stand={}", id, GameplayLog.at(stand));
                        return exhausted(body, stand);
                    }
                }
            }
            if (runner == null) {
                var world = worldAt(body, stand);
                if (!retry.allowsWalk(world, body.level().getGameTime(), () -> firstLeg(body, stand)))
                    return IntentRunner.Result.EXHAUSTED;
                var route = new GoTo(id, body, stand, Long.MAX_VALUE).speed(speed).until(reached).haltOnDone(haltOnDone);
                if (against) route.against(avoid); else route.around(avoid);
                runner = new IntentRunner(body, route, id);
                runner.start();
            }
            runner.tick();
            var result = runner.result();
            if (!runner.active()) runner = null;
            if (result == IntentRunner.Result.DONE) {
                if (reached.getAsBoolean()) {
                    retry.clear();
                    doneNoReach = 0;
                    doneAt = null;
                } else if (doneAt != null && stand.distanceToSqr(doneAt) < STAND_DRIFT * STAND_DRIFT) {
                    if (++doneNoReach >= 3) {
                        doneNoReach = 0;
                        doneAt = null;
                        return exhausted(body, stand);
                    }
                } else {
                    doneNoReach = 1;
                    doneAt = stand;
                }
            } else if (result == IntentRunner.Result.EXHAUSTED) {
                doneNoReach = 0;
                doneAt = null;
                return exhausted(body, stand);
            }
            return result;
        }

        private IntentRunner.Result exhausted(YukkuriEntity body, Vec3 stand) {
            retry.failed(worldAt(body, stand), firstLeg(body, stand), body.level().getGameTime());
            return IntentRunner.Result.EXHAUSTED;
        }

        public void stop() {
            stop("approach_ended");
        }

        private void stop(String why) {
            if (runner != null) runner.stop(why);
            runner = null;
            doneNoReach = 0;
            doneAt = null;
        }
    }
}

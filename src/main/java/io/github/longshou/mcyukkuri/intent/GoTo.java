package io.github.longshou.mcyukkuri.intent;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Get to a stand: walk there (around a partner body when named), turn to the stand's yaw, then one closing action; arrival and facing are shared facts, the deadline the caller's. */
public final class GoTo implements Intent {
    private final String id;
    private final YukkuriEntity body;
    private final Vec3 target;
    private final long deadline;
    private Entity avoid;
    private double speed = 1;
    private float yaw = Float.NaN;
    private BooleanSupplier until;
    private Supplier<Action> then;

    public GoTo(String id, YukkuriEntity body, Vec3 target, long deadline) {
        if (deadline == Long.MAX_VALUE) throw new IllegalArgumentException("GoTo needs a finite deadline");
        this.id = id;
        this.body = body;
        this.target = target;
        this.deadline = deadline;
    }

    public GoTo speed(double value) { speed = value; return this; }

    public GoTo around(Entity other) { avoid = other; return this; }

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
        return avoid == null || then != null ? List.of(new Route(avoid)) : List.of(new Route(avoid), new Route(null));
    }

    private final class Route implements Method {
        private final Entity around;
        private boolean acted;
        private Vec3 leg;

        private Route(Entity around) { this.around = around; }

        @Override public String id() { return around == null ? "walk" : "walk_around"; }

        @Override public Feasibility applicable() {
            leg = SurfaceApproach.dryLeg(body, target);
            return leg != null && (SurfaceApproach.arrived(body, target) || SurfaceApproach.canApproach(body, leg))
                    ? Feasibility.pass() : Feasibility.of(Reason.NO_PATH, 0, "no_route");
        }

        @Override public Set<Reason> reduces() { return Set.of(Reason.NO_PATH, Reason.NO_PROGRESS); }

        @Override public Step next() {
            // Pushed off the stand: walk and turn back, and the closing action may run again from there (a wait, not a second try).
            if (!SurfaceApproach.arrived(body, target)) {
                acted = false;
                if (leg == null) leg = SurfaceApproach.dryLeg(body, target);
                if (leg == null || SurfaceApproach.arrived(body, leg)) return null;
                var walk = Walk.to(leg, speed, around);
                leg = null;
                return new Step.Do(walk);
            }
            if (!at(body, target, yaw)) { acted = false; return new Step.Do(new Face(yaw)); }
            if (then == null || acted) return null;
            acted = true;
            return new Step.Do(then.get());
        }
    }
    /** A goal following a live stand keeps its walk until the stand changes or the actual contact is met. */
    public static final class Travel {
        private IntentRunner runner;

        public IntentRunner.Result tick(String id, YukkuriEntity body, Vec3 stand, double speed, long deadline,
                                        BooleanSupplier reached) {
            return tick(id, body, stand, speed, deadline, reached, null);
        }

        public IntentRunner.Result tick(String id, YukkuriEntity body, Vec3 stand, double speed, long deadline,
                                        BooleanSupplier reached, Entity avoid) {
            if (reached.getAsBoolean()) {
                stop();
                return IntentRunner.Result.DONE;
            }
            if (runner != null && !((GoTo) runner.intent()).target.equals(stand)) stop();
            if (runner == null) {
                var route = new GoTo(id, body, stand, deadline).speed(speed).around(avoid).until(reached);
                runner = new IntentRunner(body, route, id);
                runner.start();
            }
            runner.tick();
            var result = runner.result();
            if (!runner.active()) runner = null;
            return result;
        }

        public void stop() {
            if (runner != null) runner.stop("approach_ended");
            runner = null;
        }
    }
}

package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.entity.YukkuriGroundNavigation;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.motor.geom.GridPath;
import io.github.longshou.mcyukkuri.motor.geom.RouteProgress;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.motor.surface.Floor;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Walk to a world target, or a host-local one: on the ground {@link SurfaceApproach} routes it, on a host a {@link GridPath} route is walked step by step against support and room. */
public final class Walk implements Action {
    public static final String ID = "walk";
    /** Navigation coefficient for a walk that names none. */
    private static final double SPEED = 1;
    /** Local distance (hat units) that counts as arrived on a host. */
    private static final double HOST_ARRIVED = .05;
    /** Horizontal distance (blocks) that counts as arrived at a stand beside another body. */
    public static final double STAND_ARRIVED = .1;
    /** Ticks between two {@code walk.sample} detail lines. */
    private static final int SAMPLE_TICKS = 20;

    private Vec3 target;
    private final SurfaceHost host;
    private final Vec3 local;
    private double speed;
    private final double arrive;
    /** A body the route must go around instead of through, or null (the shared {@code SurfaceApproach.walkAround}). */
    private final Entity avoid;
    /** The stand presses against {@link #avoid} on purpose (a contact stand), so the route only keeps off its core. */
    private final boolean against;
    private boolean haltOnDone = true;
    private double pace;
    /** Honest expected progress per tick (blocks on ground, hat units on a host) for {@link #progressEpsilon()}. */
    private double pacePerTick;
    /** A crawler on a host goes at its crawl gait and stroke clock, not the walk pace. */
    private boolean crawl;
    private Vec3 from;
    /** Where the way ends that this walk is a leg of, or null when it is the whole way. */
    private Vec3 wayEnd;
    /** Where the ground walk actually goes: the target, or just clear of a hat's brim it lies under. */
    private Vec3 goal;
    private boolean navDone;
    private int nodesLeft;
    private final RouteProgress progress = new RouteProgress();
    /** The host route's waypoints (hat units, the target last) and the one being walked to. */
    private List<double[]> route = List.of();
    private int leg;
    /** A host walk replans once, around the other riders, when a step leaves the surface or meets a body. */
    private boolean replanned;

    /** Walks to a world point, arrived when {@link SurfaceApproach#arrived}. */
    public Walk(Vec3 target) {
        this(target, SPEED, 0, null);
    }

    private Walk(Vec3 target, double speed, double arrive) {
        this(target, speed, arrive, null);
    }

    private Walk(Vec3 target, double speed, double arrive, Entity avoid) {
        this(target, speed, arrive, avoid, false);
    }

    private Walk(Vec3 target, double speed, double arrive, Entity avoid, boolean against) {
        if (target == null) throw new IllegalArgumentException("Walk needs a target");
        this.target = target;
        this.speed = speed;
        this.arrive = Math.max(0, arrive);
        this.avoid = avoid;
        this.against = against;
        this.host = null;
        this.local = null;
    }

    /** Walks to a world point around another body (a partner at a rendezvous): the shared {@link SurfaceApproach#walkAround} plans the route around it instead of through it. */
    public static Walk to(Vec3 target, double speed, Entity other) {
        return new Walk(target, speed, 0, other);
    }

    /** Walks to a contact stand pressed against another body (a rear contact): done within {@code arrive} of it, never through the partner's core. */
    public static Walk against(Vec3 target, double speed, double arrive, Entity other) {
        return new Walk(target, speed, arrive, other, true);
    }

    public static Walk around(Vec3 target, Entity other) {
        return to(target, SPEED, other);
    }

    /** Walks to a stand beside another body: a supported floor point, so the last 0.1 blocks horizontally count as arrived (the stand's height need not equal the other body's). */
    public static Walk stand(Vec3 target, double speed) {
        return stand(target, speed, STAND_ARRIVED);
    }

    /** A contact pose can require a closer finish than an ordinary stand beside a peer. */
    public static Walk stand(Vec3 target, double speed, double arrive) {
        return new Walk(target, speed, arrive);
    }

    /** Walks to a target on {@code host}, in hat units of that host's frame. */
    public Walk(SurfaceHost host, Vec3 local) {
        if (host == null || local == null) throw new IllegalArgumentException("A host walk needs the host and its local target");
        this.host = host;
        this.local = local;
        this.target = null;
        this.speed = SPEED;
        this.arrive = 0;
        this.avoid = null;
        this.against = false;
    }

    @Override public String id() { return ID; }

    /** The world point this walk goes to, or null on a host. */
    public Vec3 target() { return target; }

    /** The body whose side this walk goes to, or null. */
    public Entity partner() { return avoid; }

    @Override public Feasibility check(YukkuriEntity body) {
        from = body.position();
        if (host != null) {
            if (!(Attach.of(body) instanceof AttachState.OnHost on) || on.host() != host)
                return Feasibility.of(Reason.NO_SUPPORT, 0, "not_on_host");
            if (host.support(local, body).isEmpty())
                return Feasibility.of(Reason.NO_SUPPORT, 0, "no_surface");
            return plan(body, false);
        }
        goal = SurfaceApproach.stand(body, target);
        if (goal == null) return Feasibility.of(Reason.NO_PATH, 0, "under_hat");
        return SurfaceApproach.canApproach(body, goal)
                ? Feasibility.pass() : Feasibility.of(Reason.NO_PATH, 0, "no_route");
    }

    @Override public void start(YukkuriEntity body) {
        pace = BodyAbility.of(body).walkSpeed() * BodyAbility.carrying(body);
        from = body.position();
        if (goal == null) goal = target;
        if (host == null) measured(body);
        crawl = host != null && body.crawler();
        if (crawl) body.syncCrawl(true);
        measurePace(body);
    }

    @Override public double progressEpsilon() {
        return RouteProgress.epsilon(pacePerTick, progressWindow());
    }

    private void measurePace(YukkuriEntity body) {
        if (host != null) {
            pacePerTick = (crawl ? body.crawlSpeed() : pace) / Math.max(1E-6, host.frame().unit());
            return;
        }
        double req = BodyAbility.frail(body) && !BodyAbility.runsOnAdrenaline(body) ? Math.min(speed, 1) : speed;
        pacePerTick = body.crawler() || body.isCrawling()
                ? body.crawlSpeed() * body.species().stride(req)
                : BodyAbility.groundTravel(body, req) * (body.profile().amphibious() && body.isInWaterOrBubble() ? 0.5 : 1.0);
    }

    /** The pace its caller asks for now. */
    public void speed(double value) { speed = value; }

    /** Whether ground completion zeroes horizontal velocity immediately (true for tight stands; false for passing legs and wide radii). */
    public Walk haltOnDone(boolean value) { haltOnDone = value; return this; }

    /** This walk is a leg of the way to {@code end}. */
    public Walk legTo(Vec3 end) { wayEnd = end; return this; }

    /** The point drifted on with the body it belongs to: the walk goes along without stopping, and what that added to the way counts neither
     *  for nor against its progress. False when the body cannot stand there. */
    public boolean follow(YukkuriEntity body, Vec3 to) {
        var stand = host == null ? SurfaceApproach.stand(body, to) : null;
        if (stand == null) return false;
        measured(body); // the steps made toward the old point count
        target = to;
        goal = stand;
        progress.leave();
        return true;
    }

    /** Whether {@code body} is where this walk to {@code to} ends though {@code to} lies elsewhere: it comes no nearer to a contact stand, or
     *  a hat's brim hangs over the point and the stand is beside. */
    public boolean endsBeside(YukkuriEntity body, Vec3 to) {
        return goal != null && to.equals(target) && (arrive > 0 || goal.subtract(target).horizontalDistance() > STAND_ARRIVED)
                && body.position().subtract(goal).horizontalDistance() <= Math.max(arrive, STAND_ARRIVED);
    }

    @Override public Progress tick(YukkuriEntity body) {
        measurePace(body);
        sample(body);
        if (host == null) return groundTick(body);
        var progress = hostTick(body);
        if (crawl && progress instanceof Outcome) body.syncCrawl(false);
        return progress;
    }

    /** At its stand it stops there; given up on the way, it keeps its speed for the walk that may follow. */
    @Override public void abort(YukkuriEntity body, String why) {
        if (host != null) { if (crawl) body.syncCrawl(false); }
        else if (body.position().subtract(goal == null ? target : goal).horizontalDistance() <= STAND_ARRIVED) SurfaceApproach.halt(body);
        else SurfaceApproach.stopWalking(body);
    }

    /** Halts ground travel on tight arrival (keeps momentum when passing), or clears host crawl state, on {@link Outcome.Done}. */
    @Override public void finished(YukkuriEntity body, Outcome outcome) {
        if (!(outcome instanceof Outcome.Done)) return;
        if (host != null) { if (crawl) body.syncCrawl(false); }
        else if (haltOnDone) SurfaceApproach.halt(body);
        else SurfaceApproach.stopWalking(body);
    }

    @Override public String startDetail() {
        return String.format(Locale.ROOT, "from=%s to=%s arrive=%.2f",
                GameplayLog.at(from), GameplayLog.at(host == null ? target : host.frame().toWorld(local)), arrive);
    }

    /** The ground walk's end line: whether navigation had finished and how many nodes were left, next to the outcome. */
    @Override public String endDetail(Outcome outcome) {
        if (host != null) return String.format(Locale.ROOT, "leg=%d/%d", Math.min(leg + 1, route.size()), route.size());
        return String.format(Locale.ROOT, "navDone=%b nodesLeft=%d", navDone, nodesLeft)
                + (goal == null || goal.equals(target) ? "" : " snapped=" + GameplayLog.at(goal));
    }

    private Progress groundTick(YukkuriEntity body) {
        // A negotiated detour owns the feet until the keeper passes. It has its own failure and deadline.
        // Do not steer back into the keeper or count movement to the side as a stalled approach.
        if (body.getNavigation() instanceof YukkuriGroundNavigation ground && ground.yielding()) {
            progress.leave();
            return new Running(progress.left(), TravelMode.PASS, true);
        }
        // Already at the stand, or within STAND_ARRIVED of it: a walk with that tolerance is done there; one without closes the last
        // centimetres with a straight step (the route planner makes no progress on three). It must not end BLOCKED or stall at its goal.
        var stand = goal != null ? goal : target;
        double near = body.position().subtract(stand).horizontalDistance();
        if (Math.abs(body.getY() - stand.y) < .08 && near <= STAND_ARRIVED) {
            if (near <= arrive || SurfaceApproach.arrived(body, target) || Motor.step(body, stand, 1)) {
                if (haltOnDone) SurfaceApproach.halt(body);
                return new Outcome.Done(String.format(Locale.ROOT, "at=%s settled", GameplayLog.at(body.position())));
            }
            return new Running(measured(body), TravelMode.PASS, false);
        }
        if (wayEnd != null && body.getNavigation() instanceof YukkuriGroundNavigation ground) ground.wayEnds(wayEnd);
        boolean arrived = avoid == null
                ? SurfaceApproach.walk(body, target, speed)
                : against ? SurfaceApproach.walkAgainst(body, target, avoid, speed) == SurfaceApproach.Result.ARRIVED
                : SurfaceApproach.walkAround(body, target, avoid, speed);
        var moved = SurfaceApproach.goal(body, target);
        if (moved != null) goal = moved;
        double flat = body.position().subtract(goal).horizontalDistance();
        double left = SurfaceApproach.left(body, goal);
        readNavigation(body);
        double metric = measured(body);
        if (arrived || arrive > 0 && flat <= arrive) {
            if (!arrived && haltOnDone) SurfaceApproach.halt(body);
            return new Outcome.Done(String.format(Locale.ROOT, "at=%s flat=%.2f", GameplayLog.at(body.position()), flat));
        }
        if (SurfaceApproach.lastResult(body, target) == SurfaceApproach.Result.BLOCKED) {
            if (body.profile().amphibious() && body.isInWaterOrBubble() && !body.onGround())
                return new Running(metric, TravelMode.PASS, false);
            return Outcome.of(Reason.NO_PATH, left, String.format(Locale.ROOT, "left=%.2f route=blocked why=%s", left, SurfaceApproach.why(body, target)));
        }
        // While the navigation gets round a body in the way, that has its own end: the watchdog waits for it.
        return new Running(metric, TravelMode.PASS, body.getNavigation() instanceof YukkuriGroundNavigation ground && ground.passing());
    }

    private double measured(YukkuriEntity body) { return SurfaceApproach.left(body, goal, progress); }

    /** Plans the host route on its walk grid, both ends snapped to a supported cell: no route is {@code NO_PATH} with the straight distance; a replan keeps off other riders. */
    private Feasibility plan(YukkuriEntity body, boolean aroundRiders) {
        var targetHeight = host.support(local, body);
        if (targetHeight.isPresent() && !Motor.clearAt(body, host.frame().toWorld(new Vec3(local.x, targetHeight.getAsDouble(), local.z))))
            return Feasibility.of(Reason.NO_ROOM, 0, "target_blocked");
        var spot = host.riders().local(body.getUUID());
        var path = host.walkRoute(body, local, aroundRiders);
        if (path.isEmpty()) {
            double distance = Math.hypot(local.x - spot.x, local.z - spot.z) * host.frame().unit();
            String detail = String.format(Locale.ROOT, "no_host_path distance=%.2f from=%s to=%s", distance, spot, local);
            // Observation only: the refusal line of the driver carries no distance.
            GameplayLog.limited(body, "action", "walk.no_path", 100, "walk refused host={} {}", host.entity().getUUID(), detail);
            return Feasibility.of(Reason.NO_PATH, distance, detail);
        }
        var legs = new ArrayList<>(path.subList(1, path.size()));
        if (!legs.isEmpty()) legs.removeLast();
        legs.add(new double[]{local.x, local.z});
        route = legs;
        leg = 0;
        return Feasibility.pass();
    }

    private Progress hostTick(YukkuriEntity body) {
        // The body left the host (grabbed, put down, host gone): the walk is over and must not write a rider spot it no longer has.
        if (!(Attach.of(body) instanceof AttachState.OnHost on) || on.host() != host) return new Outcome.Done("left_host");
        Vec3 spot = host.riders().local(body.getUUID());
        if (Math.hypot(local.x - spot.x, local.z - spot.z) <= HOST_ARRIVED) return new Outcome.Done(String.format(Locale.ROOT, "local=%s", local));
        double[] aim = route.get(leg);
        double dx = aim[0] - spot.x, dz = aim[1] - spot.z, d = Math.hypot(dx, dz);
        double step = Math.min((crawl ? body.crawlStep() : pace) / Math.max(1E-6, host.frame().unit()), d);
        if (d <= step && leg < route.size() - 1) leg++;
        Vec3 next = d < 1E-9 ? spot : new Vec3(spot.x + dx / d * step, 0, spot.z + dz / d * step);
        var height = host.support(next, body);
        if (height.isEmpty()) return replan(body, spot) ? new Running(routeLeft(spot), TravelMode.CONSUMED) : Outcome.of(Reason.NO_SUPPORT, 0, "off_surface");
        next = new Vec3(next.x, height.getAsDouble(), next.z);
        if (!host.room(body, next)) return replan(body, spot) ? new Running(routeLeft(spot), TravelMode.CONSUMED) : Outcome.of(Reason.NO_ROOM, 0, "occupied");
        if (!Motor.clearStep(host, body, next)) return replan(body, spot) ? new Running(routeLeft(spot), TravelMode.CONSUMED) : Outcome.of(Reason.NO_ROOM, 0, "blocked");
        // The body turns toward where it goes, at its own turn rate.
        if (d > 1E-9) Floor.turn(host, body, Mth.wrapDegrees(Mth.approachDegrees(body.getYRot(),
                SurfaceApproach.yaw(host.frame().toWorld(spot), host.frame().toWorld(next)),
                (float) BodyAbility.of(body).turnRate()) - body.getYRot()));
        height = host.support(next, body);
        if (height.isEmpty()) return Outcome.of(Reason.NO_SUPPORT, 0, "turned_off_surface");
        next = new Vec3(next.x, height.getAsDouble(), next.z);
        if (!host.room(body, next)) return Outcome.of(Reason.NO_ROOM, 0, "turned_occupied");
        if (!Motor.clearStep(host, body, next)) return Outcome.of(Reason.NO_ROOM, 0, "turned_blocked");
        Motor.spot(host, body, next, host.riders().yaw(body.getUUID()), "walk");
        return new Running(routeLeft(next), TravelMode.CONSUMED);
    }

    /** The one replan of a host walk, around the other riders' feet: true when it found a route to go on with. */
    private boolean replan(YukkuriEntity body, Vec3 spot) {
        if (replanned) return false;
        replanned = true;
        return plan(body, true).ok();
    }

    /** The host route still ahead of a local spot (hat units): to the current waypoint, then waypoint to waypoint. */
    private double routeLeft(Vec3 at) {
        double left = 0, x = at.x, z = at.z;
        for (int i = leg; i < route.size(); i++) {
            left += Math.hypot(route.get(i)[0] - x, route.get(i)[1] - z);
            x = route.get(i)[0];
            z = route.get(i)[1];
        }
        return left;
    }

    private void readNavigation(YukkuriEntity body) {
        var navigation = body.getNavigation();
        var path = navigation.getPath();
        navDone = navigation.isDone();
        nodesLeft = path == null ? 0 : Math.max(0, path.getNodeCount() - path.getNextNodeIndex());
    }

    /** {@code walk.sample}: position, navigation state, nodes left, owner and the metric, only with the detail switch on. */
    private void sample(YukkuriEntity body) {
        if (!GameplayLog.detailEnabled()) return;
        int suppressed = GameplayLog.admit(body, "walk", "sample", SAMPLE_TICKS);
        if (suppressed < 0) return;
        var navigation = body.getNavigation();
        var path = navigation.getPath();
        int nodes = path == null ? 0 : Math.max(0, path.getNodeCount() - path.getNextNodeIndex());
        var owner = body.motor().owner();
        GameplayLog.limitedEvent(body, "walk", suppressed,
                "sample at={} from={} target={} host={} navDone={} nodesLeft={} owner={} metric={}",
                GameplayLog.at(body.position()), GameplayLog.at(from),
                GameplayLog.at(host == null ? target : host.frame().toWorld(local)),
                host == null ? "ground" : host.entity().getUUID(),
                navigation.isDone(), nodes, owner == null ? "none" : owner.ownerId(),
                String.format(Locale.ROOT, "%.2f", host == null ? progress.left() : routeLeft(host.riders().local(body.getUUID()))));
    }
}

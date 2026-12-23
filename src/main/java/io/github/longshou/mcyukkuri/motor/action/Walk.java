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
    private final double speed;
    private final double arrive;
    /** A body the route must go around instead of through, or null (the shared {@code SurfaceApproach.walkAround}). */
    private final Entity avoid;
    /** The stand presses against {@link #avoid} on purpose (a contact stand), so the route only keeps off its core. */
    private final boolean against;
    private double pace;
    /** A crawler on a host goes at its crawl gait and stroke clock, not the walk pace. */
    private boolean crawl;
    private Vec3 from;
    /** Ticks the ground walk's remaining distance has not shrunk before it asks idle bodies on its line to step aside, and how far it asks. */
    private static final int STALL_ASK = 10;
    private static final double ASK_RANGE = 1.75;
    private double best = Double.MAX_VALUE;
    private int stall;
    /** Replans that may restart the watchdog window in one walk; after them NO_PROGRESS fires as usual. */
    private static final int REPLAN_RESETS = 3;
    /** Where the ground walk actually goes (the target, or just clear of a hat's brim it lies under), the navigation's replans seen so far, and the window restarts used. */
    private Vec3 goal;
    private boolean navDone;
    private int nodesLeft, replans, resets;
    /** Offset between the direct approach's first samples and the first installed route's longer distance. */
    private double groundRouteOffset;
    private boolean measuredGroundRoute;
    /** The ground walk's last progress metric, and whether an encounter has moved the body aside since it was measured. */
    private double metric;
    private boolean steppedAside;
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
        replans = replans(body);
        crawl = host != null && body.crawler();
        if (crawl) body.syncCrawl(true);
    }

    /** The point drifted on with the body it belongs to: the walk goes along without stopping, and what that added to the way counts neither
     *  for nor against its progress. False when the body cannot stand there. */
    public boolean follow(YukkuriEntity body, Vec3 to) {
        var stand = host == null ? SurfaceApproach.stand(body, to) : null;
        if (stand == null) return false;
        double before = remaining(body);
        target = to;
        goal = stand;
        double shift = remaining(body) - before;
        groundRouteOffset += shift;
        best += shift;
        measuredGroundRoute = false;
        return true;
    }

    @Override public Progress tick(YukkuriEntity body) {
        sample(body);
        if (host == null) return groundTick(body);
        var progress = hostTick(body);
        if (crawl && progress instanceof Outcome) body.syncCrawl(false);
        return progress;
    }

    @Override public void abort(YukkuriEntity body, String why) {
        if (host == null) SurfaceApproach.halt(body);
        else if (crawl) body.syncCrawl(false);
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
            steppedAside = measuredGroundRoute;
            return new Running(steppedAside ? metric : remaining(body), TravelMode.PASS, true);
        }
        // Already at the stand, or within STAND_ARRIVED of it: a walk with that tolerance is done there; one without closes the last
        // centimetres with a straight step (the route planner makes no progress on three). It must not end BLOCKED or stall at its goal.
        var stand = goal != null ? goal : target;
        double near = body.position().subtract(stand).horizontalDistance();
        if (Math.abs(body.getY() - stand.y) < .08 && near <= STAND_ARRIVED) {
            if (near <= arrive || SurfaceApproach.arrived(body, target) || Motor.step(body, stand, 1)) {
                SurfaceApproach.halt(body);
                return new Outcome.Done(String.format(Locale.ROOT, "at=%s settled", GameplayLog.at(body.position())));
            }
            return new Running(near - groundRouteOffset, TravelMode.PASS, false);
        }
        double beforeRoute = measuredGroundRoute ? 0 : remaining(body);
        boolean arrived = avoid == null
                ? SurfaceApproach.walk(body, target, speed)
                : against ? SurfaceApproach.walkAgainst(body, target, avoid, speed) == SurfaceApproach.Result.ARRIVED
                : SurfaceApproach.walkAround(body, target, avoid, speed);
        var moved = SurfaceApproach.goal(body, target);
        if (moved != null) goal = moved;
        double flat = body.position().subtract(goal).horizontalDistance();
        double left = remaining(body);
        readNavigation(body);
        // A route around a corner can be longer than the direct distance measured while leaving a bed.
        // Measure it from the same origin so planning a detour neither earns nor erases physical progress.
        if (!measuredGroundRoute && !navDone) {
            double detour = Math.max(0, left - beforeRoute);
            groundRouteOffset += detour;
            best += detour;
            measuredGroundRoute = true;
        } else if (steppedAside && !navDone) {
            // Stepping aside for the keeper is a detour too: the walk goes on from the metric it had, not from its best before it gave way.
            groundRouteOffset = left - metric;
            best = left;
            steppedAside = false;
        }
        if (arrived || arrive > 0 && flat <= arrive) {
            if (!arrived) SurfaceApproach.halt(body);
            return new Outcome.Done(String.format(Locale.ROOT, "at=%s flat=%.2f", GameplayLog.at(body.position()), flat));
        }
        if (left < best - .01) {
            best = left;
            stall = 0;
        } else if (++stall >= STALL_ASK) askWay(body);
        if (SurfaceApproach.lastResult(body, target) == SurfaceApproach.Result.BLOCKED)
            return Outcome.of(Reason.NO_PATH, left, String.format(Locale.ROOT, "left=%.2f route=blocked why=%s", left, SurfaceApproach.why(body, target)));
        // A route planned round what held the body up restarts the watchdog window (best metric kept), at most REPLAN_RESETS times.
        int seen = replans(body);
        boolean fresh = seen != replans && resets < REPLAN_RESETS;
        if (fresh) resets++;
        replans = seen;
        metric = left - groundRouteOffset;
        return new Running(metric, TravelMode.PASS, fresh);
    }

    /** A walk held up on its line asks the idle bodies there to step aside, as shop staff and park pets do ({@code giveWay}); a body
     *  that cannot (busy, asleep, carried) is not asked again by that call, and the walk's watchdog still ends a walk nothing clears. */
    private void askWay(YukkuriEntity body) {
        var line = YukkuriGroundNavigation.nextStep(body, goal).subtract(body.position()).multiply(1, 0, 1);
        if (line.lengthSqr() < 1e-6) return;
        var heading = line.normalize();
        for (var other : body.level().getEntitiesOfClass(YukkuriEntity.class, body.getBoundingBox().inflate(ASK_RANGE, 0, ASK_RANGE),
                y -> y != body && y.isAlive() && !y.isPassenger() && !body.hasPassenger(y)
                        && y.position().subtract(body.position()).dot(heading) >= -.1))
            YukkuriGroundNavigation.giveWay(other, body, goal);
    }

    private static int replans(YukkuriEntity body) {
        return body.getNavigation() instanceof YukkuriGroundNavigation ground ? ground.replans() : 0;
    }

    /** Plans the host route on its walk grid, both ends snapped to a supported cell: no route is {@code NO_PATH} with the straight distance; a replan keeps off other riders. */
    private Feasibility plan(YukkuriEntity body, boolean aroundRiders) {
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
        // The body turns toward where it goes, at its own turn rate.
        if (d > 1E-9) Floor.turn(host, body, Mth.wrapDegrees(Mth.approachDegrees(body.getYRot(),
                SurfaceApproach.yaw(host.frame().toWorld(spot), host.frame().toWorld(next)),
                (float) BodyAbility.of(body).turnRate()) - body.getYRot()));
        height = host.support(next, body);
        if (height.isEmpty()) return Outcome.of(Reason.NO_SUPPORT, 0, "turned_off_surface");
        next = new Vec3(next.x, height.getAsDouble(), next.z);
        if (!host.room(body, next)) return Outcome.of(Reason.NO_ROOM, 0, "turned_occupied");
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

    /** The route still ahead: the installed path's remaining nodes plus the last leg, or the straight line without one. */
    private double remaining(YukkuriEntity body) {
        Vec3 at = body.position();
        var path = body.getNavigation().getPath();
        if (path == null || path.isDone() || path.getNodeCount() <= 0) {
            // steering round a footprint, the way round is what is left, not the straight line
            double way = body.getNavigation() instanceof YukkuriGroundNavigation ground ? ground.way(goal) : Double.NaN;
            return Double.isFinite(way) ? way : at.distanceTo(goal);
        }
        double left = 0;
        for (int i = Math.max(0, path.getNextNodeIndex()); i < path.getNodeCount(); i++) {
            Vec3 node = path.getEntityPosAtNode(body, i);
            left += at.distanceTo(node);
            at = node;
        }
        return left + at.distanceTo(goal);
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
                String.format(Locale.ROOT, "%.2f", host == null ? remaining(body) - groundRouteOffset : routeLeft(host.riders().local(body.getUUID()))));
    }
}

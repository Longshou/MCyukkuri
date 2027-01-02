package io.github.longshou.mcyukkuri.motor.action;

import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.Attach;
import io.github.longshou.mcyukkuri.motor.AttachState;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.ContactResolver;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.MotionPose;
import io.github.longshou.mcyukkuri.motor.Motor;
import io.github.longshou.mcyukkuri.motor.Outcome;
import io.github.longshou.mcyukkuri.motor.Progress;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.Running;
import io.github.longshou.mcyukkuri.motor.TravelMode;
import io.github.longshou.mcyukkuri.motor.WaterEntry;
import io.github.longshou.mcyukkuri.motor.geom.ArcSolver;
import io.github.longshou.mcyukkuri.motor.geom.Ballistic;
import io.github.longshou.mcyukkuri.motor.geom.BankStand;
import io.github.longshou.mcyukkuri.motor.geom.TakeoffLip;
import io.github.longshou.mcyukkuri.motor.geom.HopPath;
import io.github.longshou.mcyukkuri.motor.geom.HopHeading;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.motor.surface.SurfaceHost;
import io.github.longshou.mcyukkuri.motor.surface.HostFrame;
import io.github.longshou.mcyukkuri.motor.surface.SeatTarget;
import io.github.longshou.mcyukkuri.motor.surface.Floor;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import io.github.longshou.mcyukkuri.status.StatusEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;

/** One collision-clear ballistic path; a seat's world point is sampled at take-off and attached at contact. */
public final class Hop implements Action {
    private CarriedHop carried;
    /** A hop between local points while retaining the carrier's passenger relation. */
    public static Hop carried(YukkuriEntity carrier, Vec3 destination) {
        var hop = new Hop(Vec3.ZERO);
        hop.carried = new CarriedHop(carrier, destination);
        return hop;
    }
    public static Vec3 carriedPosition(CompoundTag motion, double now) { return CarriedHop.position(motion, now); }
    public static float carriedClock(CompoundTag motion, double now) { return CarriedHop.clock(motion, now); }
    public static float carriedFacing(CompoundTag motion, double now, float outward) { return CarriedHop.facing(motion, now, outward); }
    public static final String ID = "hop";
    static final String CLIP = YukkuriAction.HOP_LEG.id();
    static final int SETTLE = 10;
    private static final double TOUCH = .05;
    /** How far (blocks) a carried young may graze a block once its carrier's hop is under way: the arc was admitted with it
     *  clear, and the rocking hull it is flown in differs from the forecast frames (a carried young rose out of a bank top by 0.02
     *  in a run). The body's own contact tolerance, so the flight and its carried young are held to the same reading. Invisible. */
    private static final double HELD_GIVE = TOUCH;
    private Vec3 target;
    private Vec3 runUp;
    private SurfaceHost seatHost;
    private YukkuriEntity wornBrim;
    private Predicate<Vec3> releaseSpace;
    private Vec3 bank;
    private BiConsumer<YukkuriEntity, Reason> exitBlocked;
    private boolean brimOnly;
    private Vec3 entryNear;
    private SurfaceHost departure;
    private SeatTarget seat;
    private List<Vec> flight;
    private List<HopPath.Leg> path;
    private int leg;
    private Vec3 from;
    private int takeoff, crouch, air;
    private int plannedAir;
    private float launchYaw, landingYaw;
    private double peak;
    private boolean launched;
    private boolean aboard;
    private boolean more;
    private boolean bodyBlocked;
    private String obstruction = "";
    private double obstructionShortfall;
    private long startTick;
    private long dismountTick = Long.MIN_VALUE;
    private Face seatingTurn;
    private Face legTurn;
    private int recovery;
    private int completedLegs;
    private SeatTarget rest;
    /** Started: from here on its own checks are the flight's, with {@link #HELD_GIVE} for the young it carries. */
    private boolean underway;

    public Hop(Vec3 target) { this.target = target; seatHost = null; }
    /** A running interception springs from its current step, at the clip's takeoff marker. The
     * intercepted point is committed at admission; a change of course in flight can evade the hop. */
    public Hop(YukkuriEntity body, Vec3 target) {
        this(target);
        runUp = BodyAbility.groundMotion(body);
    }

    /** Extrapolate a moving ground destination over the body's full spring flight, plus the one tick between this
     *  landing decision and the hop actually launching (review 12-07: a pursuit hop at a moving target fell short
     *  by a few centimetres, exactly one tick of the target's own panic speed). */
    public static Vec3 intercept(YukkuriEntity body, YukkuriEntity target, Vec3 stand) {
        double ticks = ArcSolver.flightTicks(BodyAbility.of(body).hopHeight(), stand.y - body.getY()) + 1;
        return stand.add(BodyAbility.groundMotion(target).scale(ticks));
    }

    /** Distance admission only. An out-of-range moving target remains a chase, never an action refusal. */
    public boolean withinReach(YukkuriEntity body) {
        var origin = body.position();
        var ability = BodyAbility.of(body);
        return target.subtract(origin).horizontalDistance()
                <= ArcSolver.runningReach(ability.hopHeight(), ability.hopReach() + ArcSolver.REACH_SLACK,
                        runUp.horizontalDistance(), target.y - origin.y, ability.hopSpeed());
    }
    /** Real ground contact, before the landing clip finishes recovering. */
    public boolean contacted() { return seatHost == null && completedLegs > 0; }
    public Hop(SurfaceHost host) { seatHost = host; target = null; }
    /** A destination on the host already carrying the body; the flight stays in its live frame. */
    public Hop(SurfaceHost host, Vec3 local) { seatHost = host; target = local; }
    /** A rider keeps its worn-brim seat through the turn and wind-up, then takes the ordinary ground flight. */
    static Hop offWornBrim(YukkuriEntity carrier, Vec3 ground, Predicate<Vec3> releaseSpace) {
        var hop = new Hop(ground);
        hop.wornBrim = carrier;
        hop.releaseSpace = releaseSpace;
        return hop;
    }

    /** Admission at the pose a supported carrier turn would offer. Launch still solves in the real pose. */
    boolean admitsAfterBrimTurn(YukkuriEntity body, float yaw) {
        var from = ParentCarry.seatAfterTurn(wornBrim, body, yaw);
        return releaseSpace.test(target) && ground(body, target)
                && arc(body, vec(from), null, hosts(body, from, target), vec(target), 0, false, true, yaw) instanceof ArcSolver.Plan;
    }
    /** Leave through a supported host point, then hop to the admitted ground stand after settling there. */
    public static Hop off(SurfaceHost host, Vec3 local, Vec3 bank) {
        var hop = new Hop(host, local); hop.bank = bank; return hop;
    }
    /** The shore planner can remember the driver's real refusal at this approach: who was refused, and for what reason. */
    public static Hop off(SurfaceHost host, Vec3 local, Vec3 bank, BiConsumer<YukkuriEntity, Reason> exitBlocked) {
        var hop = off(host, local, bank);
        hop.exitBlocked = exitBlocked;
        return hop;
    }
    /** One synchronous landing decision's memo: the hull's stops and its arcs are the same for every candidate. Nothing
     *  survives the decision and nothing here moves a body. */
    public static final class Search {
        private final Map<ArcKey, ArcAnswer> arcs = new HashMap<>();
        private final Map<SurfaceHost, List<Vec3>> stops = new HashMap<>();
        private final Map<SurfaceHost, List<Vec>> usable = new HashMap<>();
        private final Map<SurfaceHost, Optional<SeatTarget>> entries = new HashMap<>();
        private final boolean report;
        public Search() { this(true); }
        private Search(boolean report) { this.report = report; }
        /** A search that only asks whether a landing is admitted: a refused arc skips the report of the rise it would have needed. */
        public static Search admission() { return new Search(false); }
        /** The local stands this hull offers to a body of its size. */
        public List<Vec3> stops(SurfaceHost host, YukkuriEntity body) {
            return stops.computeIfAbsent(host, h -> h.hopStops(body));
        }
        /** Those of them this body may stand on now, in hull units for the arc solver. */
        private List<Vec> usable(SurfaceHost host, YukkuriEntity body) {
            return usable.computeIfAbsent(host, h -> stops(host, body).stream()
                    .filter(p -> new SeatTarget(host, p).available(body))
                    .map(p -> vec(p.scale(host.frame().unit()))).toList());
        }
        /** The host's place this body would come to rest in ({@link SurfaceHost#restEntry}): the same from every stand. */
        private SeatTarget entry(SurfaceHost host, YukkuriEntity body) {
            return entries.computeIfAbsent(host, h -> Optional.ofNullable(h.restEntry(body))).orElse(null);
        }
    }
    /** Stop at a reachable supported entry nearest the requested work point. */
    public static Hop ontoBrim(SurfaceHost host, Vec3 near) {
        var hop = new Hop(host); hop.brimOnly = true; hop.entryNear = near; return hop;
    }
    @Override public SurfaceHost host() { return seatHost != null ? seatHost : departure; }
    /** Whether this hop lands on {@code host} (false when hopping off it). */
    public boolean targets(SurfaceHost host) { return seatHost == host; }
    @Override public String id() { return ID; }

    private record Flight(Feasibility ready, SeatTarget seat, ArcSolver.Plan plan, boolean more) {
        Flight(Feasibility ready, SeatTarget seat, ArcSolver.Plan plan) { this(ready, seat, plan, false); }
    }
    @Override public Feasibility check(YukkuriEntity body) {
        if (carried != null) return carried.check(body);
        return check(body, new Search());
    }
    /** {@link #check(YukkuriEntity)} within one decision that also asks other hops, sharing its memo. */
    public Feasibility check(YukkuriEntity body, Search search) {
        if (onEntryFloor(body)) return Feasibility.pass();
        if (seatHost == null && target != null && !body.isInWaterOrBubble()) {
            var entry = WaterEntry.check(body, target);
            if (!entry.ok()) return entry;
        }
        long started = System.nanoTime();
        var ready = solve(body, runUp == null ? takeoffTicks() - 1 : 0, search).ready();
        timing(body, "check", started);
        if (bank != null && !ready.ok() && StatusEvents.trace()) GameplayLog.limited(body, "move", "exit." + ready.reason(), 200,
                "exit refused brim={} bank={} reason={} detail={} width={}", target, bank, ready.reason(), ready.detail(), body.getBbWidth());
        return ready;
    }

    /** The same boarding arc from a proposed dry stand, without moving the body. */
    public Feasibility checkFrom(YukkuriEntity body, Vec3 from) {
        return checkFrom(body, from, new Search());
    }
    public Feasibility checkFrom(YukkuriEntity body, Vec3 from, Search search) {
        return solve(body, from, runUp == null ? takeoffTicks() - 1 : 0, search).ready();
    }

    /** A body that already settled into the interior resumes the same final seating move. */
    private boolean onEntryFloor(YukkuriEntity body) {
        return seatHost != null && target == null && !brimOnly && body.getVehicle() == seatHost.entity()
                && seatHost.insideFloor(body, seatHost.riders().local(body.getUUID()));
    }

    /** Whether the body's own ability makes one collision-clear hop from a planned stand to {@code target}, judged by the same
     *  arc the takeoff judges. */
    public static boolean reaches(YukkuriEntity body, Vec3 from, Vec3 target) {
        if (!ground(body, target)) return false;
        if (body.getVehicle() instanceof SurfaceHost host)
            from = host.frameAfter(takeoffTicks() - 1).toWorld(host.frame().toLocal(from));
        return new Hop(target).arc(body, vec(from), null, hosts(body, from, target), vec(target), 0) instanceof ArcSolver.Plan;
    }

    /** Nearest centre supported by the bank; the arc and vanilla contact still check the whole collision box. */
    public static Vec3 bankStand(Vec3 edge, Vec3 normal, Vec3 from) {
        return Floor.point(BankStand.nearest(vec(edge), vec(normal), TOUCH, vec(from)));
    }

    /** World blocks carry a landing when their collision top supports the centre, without a full-sole inset. */
    public static boolean ground(YukkuriEntity body, Vec3 feet) {
        var probe = body.getBoundingBox().move(feet.subtract(body.position())).move(0, -TOUCH, 0);
        for (var shape : body.level().getBlockCollisions(body, probe)) for (var box : shape.toAabbs())
            if (box.minX <= feet.x && feet.x < box.maxX && box.minZ <= feet.z && feet.z < box.maxZ
                    && Math.abs(box.maxY - feet.y) <= TOUCH) return true;
        return false;
    }

    /** Compare local horizontal points before applying a host's tilt to the bearing. */
    private static float heading(YukkuriEntity body, SurfaceHost host, Vec3 from, Vec3 to, float facing) {
        double unit = host == null ? 1 : host.frame().unit();
        double local = HopHeading.yaw(vec(from.scale(unit)), vec(to.scale(unit)), facing, TOUCH);
        if (from.subtract(to).horizontalDistance() * unit <= TOUCH) return facing;
        return host == null ? (float) local : SurfaceApproach.yaw(host.frame().toWorld(from), host.frame().toWorld(to));
    }

    /** Judge seat room at admission and launch with the heading the body will land with, relative to the host. */
    public static float arrivalYaw(YukkuriEntity body, Vec3 from, SeatTarget seat) {
        var host = seat.host();
        float yaw = body.getVehicle() == host.entity()
                ? heading(body, host, host.riders().local(body.getUUID()), seat.local(), body.yBodyRot)
                : heading(body, null, from, seat.world(), body.yBodyRot);
        return yaw - host.entity().getYRot();
    }

    private float legBearing(YukkuriEntity body) {
        if (seat != null && body.getVehicle() == seat.host().entity())
            return heading(body, seat.host(), seat.host().riders().local(body.getUUID()), seat.local(), body.yBodyRot);
        return heading(body, null, body.position(), seat == null ? target : seat.world(), body.yBodyRot);
    }

    /** The degrees the body still has to turn to face its leg. */
    private float legError(YukkuriEntity body) { return Mth.wrapDegrees(legBearing(body) - body.yBodyRot); }

    /** Timed exits and a passenger's swept clearance depend on the supported turn before springing. */
    private boolean travelTurn(YukkuriEntity body) {
        return runUp == null && wornBrim == null && bank == null && !body.isVehicle()
                && (!(body.getVehicle() instanceof SurfaceHost)
                        || seatHost != null && body.getVehicle() == seatHost.entity());
    }

    /** One leg to a supported point on the current host, without routing through other stops. */
    public static boolean reaches(YukkuriEntity body, SurfaceHost host, Vec3 local) {
        var from = host.riders().local(body.getUUID()).scale(host.frame().unit());
        var seat = new SeatTarget(host, local);
        return seat.available(body, arrivalYaw(body, body.position(), seat)) && new Hop(host, local).arc(body, vec(from), host,
                hosts(body, body.position(), host.frame().toWorld(local)), vec(local.scale(host.frame().unit())), takeoffTicks() - 1) instanceof ArcSolver.Plan;
    }

    /** A planned host's nearest entry stop whose own arc from {@code from} is admitted at the pose every admission and takeoff
     *  reads ({@code takeoffTicks() - 1}: turned to its leg), so the stand that planning picks is the one the hop from it is
     *  admitted at. */
    public static Vec3 entry(YukkuriEntity body, Vec3 from, HostFrame frame, List<Vec3> stops) {
        return new Hop(from).entryFrom(body, from, frame, stops, takeoffTicks() - 1);
    }

    /** The nearest stop whose own arc from {@code from} is admitted at the enclosing call's delay: a planned stand and the hop
     *  from it are weighed in the same pose, a real takeoff (delay 0) in the one the body stands in. */
    private Vec3 entryFrom(YukkuriEntity body, Vec3 from, HostFrame frame, List<Vec3> stops, int delay) {
        var ability = BodyAbility.of(body);
        var ordered = stops.stream().sorted(Comparator.comparingDouble(p -> frame.toWorld(p).distanceToSqr(entryNear == null ? from : entryNear)))
                .toList();
        int clear = 0;
        ArcSolver.Result refusal = null;
        for (var p : ordered) {
            var world = frame.toWorld(p);
            // Match ArcSolver.lowest's standing budget checks before block collision and entity AABB sweeps.
            if (runUp == null) {
                double dx = world.subtract(from).horizontalDistance();
                double dy = world.y - from.y;
                if (dx > ability.hopReach() + ArcSolver.REACH_SLACK) {
                    if (refusal == null) refusal = new ArcSolver.Blocked(ArcSolver.Kind.TOO_FAR, dx - ability.hopReach() - ArcSolver.REACH_SLACK);
                    continue;
                }
                if (dy > ability.hopHeight()) {
                    if (refusal == null) refusal = new ArcSolver.Blocked(ArcSolver.Kind.TOO_HIGH, dy - ability.hopHeight());
                    continue;
                }
            }
            if (body.level().getBlockCollisions(body,
                    body.getBoundingBox().move(world.subtract(body.position()))).iterator().hasNext()) continue;
            clear++;
            var answer = arc(body, vec(from), null, hosts(body, from, world), vec(world), delay);
            if (answer instanceof ArcSolver.Plan) return p;
            if (refusal == null) refusal = answer;
        }
        // A refused entry leaves the caller without a reason: name the stand and what the arc budget lacked.
        GameplayLog.limited(body, "move", "hop.entry.none", 200, "hop entry none from={} stops={} clear={} refusal={}",
                GameplayLog.at(from), ordered.size(), clear, refusal == null ? "no_stop" : refusal);
        return null;
    }

    /** Whether no takeoff arc passes the shared sweep and another body is in a swept arc. The action's own check still has
     *  the last word after any wait; a body entering after takeoff is an ordinary flight failure. */
    public boolean blockedByBody(YukkuriEntity body) {
        bodyBlocked = false;
        return !check(body).ok() && bodyBlocked;
    }

    /** The steady hosts a hop from {@code from} to {@code to} sweeps: those it may come down on or clip. */
    private static List<SurfaceHost> hosts(YukkuriEntity body, Vec3 from, Vec3 to) {
        var ability = BodyAbility.of(body);
        return body.level().getEntities(body, new AABB(from, to).inflate(ability.hopHeight() + body.getBbHeight() + 1),
                e -> e instanceof SurfaceHost host && host.steady()).stream().map(e -> (SurfaceHost) e).toList();
    }

    /** The one arc answer: the lowest collision-clear hop from {@code from} to {@code to} past {@code hosts}. */
    private ArcSolver.Result arc(YukkuriEntity body, Vec from, SurfaceHost anchor, List<SurfaceHost> hosts, Vec to, int delay) {
        return arc(body, from, anchor, hosts, to, delay, true, false);
    }

    /** As above. {@code diagnose} only adds the rise a refused arc would need to the report; {@code visibleRise} spends more of
     *  the body's height budget the further a hop that ends on the ground goes, so that it reads as a jump. */
    private ArcSolver.Result arc(YukkuriEntity body, Vec from, SurfaceHost anchor, List<SurfaceHost> hosts, Vec to, int delay,
                                 boolean diagnose, boolean visibleRise) {
        return arc(body, from, anchor, hosts, to, delay, diagnose, visibleRise, wornBrim == null ? 0 : wornBrim.bodyYaw());
    }

    private ArcSolver.Result arc(YukkuriEntity body, Vec from, SurfaceHost anchor, List<SurfaceHost> hosts, Vec to, int delay,
                                 boolean diagnose, boolean visibleRise, float brimYaw) {
        long started = System.nanoTime();
        obstruction = "";
        obstructionShortfall = 0;
        var ability = BodyAbility.of(body);
        var start = new Vec3(from.x(), from.y(), from.z());
        var end = new Vec3(to.x(), to.y(), to.z());
        var frame = anchor == null ? null : anchor.frameAfter(delay);
        float yaw = heading(body, anchor, frame == null ? start : start.scale(1 / frame.unit()),
                frame == null ? end : end.scale(1 / frame.unit()), body.yBodyRot);
        var brim = wornBrim == null ? null : brimClearance(body, brimYaw);
        float startYaw = delay == 0 && travelTurn(body) ? body.yBodyRot : yaw;
        var result = runUp == null
                ? ArcSolver.lowest(from, to, ability.hopHeight(), ability.hopReach(), ability.scale(), ability.leapSpeed(),
                        points -> clear(body, start, anchor, hosts, points, delay, startYaw, yaw, brim), visibleRise, diagnose)
                : ArcSolver.running(from, to, ability.hopHeight(), ability.hopReach(), vec(runUp), ability.hopSpeed(),
                        points -> clear(body, start, anchor, hosts, points, delay, yaw));
        timing(body, "arc", started);
        return result;
    }

    private static void timing(YukkuriEntity body, String operation, long started) {
        double millis = (System.nanoTime() - started) / 1_000_000.0;
        if (StatusEvents.trace() && millis >= 50) GameplayLog.event(body, "move",
                "hop admission operation={} millis={}", operation, millis);
    }

    private record ArcKey(Vec from, Vec to, SurfaceHost anchor, List<SurfaceHost> hosts, int delay, boolean diagnose,
                          boolean visibleRise) {}
    private record ArcAnswer(ArcSolver.Result result, String obstruction, boolean bodyBlocked) {}

    private ArcSolver.Result arc(YukkuriEntity body, Vec from, SurfaceHost anchor, List<SurfaceHost> hosts, Vec to, int delay,
                                 Search search, boolean diagnose, boolean visibleRise) {
        var key = new ArcKey(from, to, anchor, hosts, delay, diagnose, visibleRise);
        var answer = search.arcs.computeIfAbsent(key, ignored -> {
            var result = arc(body, from, anchor, hosts, to, delay, diagnose, visibleRise);
            return new ArcAnswer(result, obstruction, bodyBlocked);
        });
        obstruction = answer.obstruction();
        bodyBlocked |= answer.bodyBlocked();
        return answer.result();
    }

    /** Keeps the local stops; the same arc solver admits each check and each takeoff in the current frame. */
    private Flight solve(YukkuriEntity body, int delay) {
        return solve(body, body.position(), delay, new Search());
    }
    private Flight solve(YukkuriEntity body, int delay, Search search) {
        return solve(body, body.position(), delay, search);
    }
    private Flight solve(YukkuriEntity body, Vec3 from, int delay, Search search) {
        SeatTarget candidate = null;
        if (wornBrim != null) {
            if (!onWornBrim(body)) return new Flight(Feasibility.of(Reason.NO_CONTACT, 0, "brim_lost"), null, null);
            var ability = BodyAbility.of(body);
            if (!ability.canJump() || ability.turnRate() <= 0)
                return new Flight(Feasibility.of(Reason.TOO_HIGH, 0, "brim_jump_unavailable"), null, null);
            if (!releaseSpace.test(target)) return new Flight(Feasibility.of(Reason.NO_SUPPORT, 0, "release_ground_lost"), null, null);
        }
        if (runUp != null && !ground(body, from))
            return new Flight(Feasibility.of(Reason.NO_SUPPORT, 0, "takeoff_support"), null, null);
        Vec3 to = target;
        if (seatHost == null && !ground(body, to))
            return new Flight(Feasibility.of(Reason.NO_SUPPORT, 0, "ground_centre"), null, null);
        if (seatHost != null) {
            if (seatHost.entity().isRemoved()) return new Flight(Feasibility.of(Reason.TARGET_GONE, 0, "host_gone"), null, null);
            candidate = target == null ? search.entry(seatHost, body) : new SeatTarget(seatHost, target);
            if (candidate == null) return new Flight(Feasibility.of(Reason.NO_ROOM, 0, "no_spot size=" + body.growthScale() * body.getScale()), null, null);
            if (!seatHost.steady()) return new Flight(Feasibility.of(Reason.NO_SUPPORT, 0, "host_unsteady"), null, null);
            var refusal = candidate.unavailable(body, arrivalYaw(body, from, candidate));
            if (refusal != null) return new Flight(Feasibility.of(Reason.NO_ROOM, 0, "destination_occupied:" + refusal), null, null);
            to = candidate.world();
        }
        var ability = BodyAbility.of(body);
        SurfaceHost anchor = seatHost != null && body.getVehicle() == seatHost.entity() ? seatHost : null;
        // The bank leg is admitted against the hull she rides: off it (swept off, picked up, moved to another host) the exit
        // is over where she physically is, and the caller's own failure path decides what comes next.
        if (bank != null && anchor == null) {
            GameplayLog.limited(body, "move", "exit.off_host", 200, "exit ended: no longer on host brim={} bank={}", target, bank);
            return new Flight(Feasibility.of(Reason.NO_CONTACT, 0, "off_host"), null, null);
        }
        boolean entering = seatHost != null && anchor == null && target == null && !search.stops(seatHost, body).isEmpty();
        if (entering) {
            var places = search.stops(seatHost, body).stream()
                    .filter(p -> { var at = new SeatTarget(seatHost, p); return at.available(body, arrivalYaw(body, from, at)); }).toList();
            // At takeoff the body keeps the place it is turning to. Half turned it may be refused there and admitted at another place,
            // which refuses it in turn: only a refusal while facing its own place sends it to the next.
            boolean own = delay == 0 && places.contains(seat.local());
            var stop = own ? entryFrom(body, from, seatHost.frame(), List.of(seat.local()), delay) : null;
            if (stop == null && (!own || Math.abs(legError(body)) <= Face.FACE_ARRIVED))
                stop = entryFrom(body, from, seatHost.frame(), places, delay);
            if (stop == null) return new Flight(Feasibility.of(Reason.TOO_FAR, 0, "no_reachable_brim"), null, null);
            candidate = new SeatTarget(seatHost, stop);
            to = candidate.world();
        }
        var origin = anchor == null ? from : anchor.riders().local(body.getUUID()).scale(anchor.frame().unit());
        if (anchor == null && delay > 0 && body.getVehicle() instanceof SurfaceHost carrier) {
            var local = carrier.frame().toLocal(body.position());
            float yaw = SurfaceApproach.yaw(body.position(), to);
            var height = carrier.turnSupport(local, body, yaw - carrier.entity().getYRot());
            if (height.isEmpty()) return new Flight(Feasibility.of(Reason.NO_SUPPORT, 0, "takeoff_support"), null, null);
            origin = carrier.frameAfter(delay).toWorld(new Vec3(local.x, height.getAsDouble(), local.z));
        }
        var destination = anchor == null ? to : candidate.local().scale(anchor.frame().unit());
        var swept = hosts(body, from, to);
        boolean following = anchor != null && path != null;
        if (following) {
            var next = path.get(leg);
            destination = new Vec3(next.at().x(), next.at().y(), next.at().z());
            candidate = new SeatTarget(anchor, destination.scale(1 / anchor.frame().unit()));
            if (!candidate.available(body, arrivalYaw(body, from, candidate))) return new Flight(Feasibility.of(Reason.NO_ROOM, 0, "destination_occupied"), null, null);
        }
        if (anchor != null) {
            float yaw = heading(body, anchor, origin.scale(1 / anchor.frame().unit()), candidate.local(), body.yBodyRot);
            // The turn to face the leg is the first thing the hop does: refuse here what the shared turn would refuse there.
            if (!Face.admitted(body, yaw)) return new Flight(Feasibility.of(Reason.NO_ROOM, 0, "turn:riders"), null, null);
            if (delay > 0) {
                var height = Floor.turnHeight(anchor, body, origin.scale(1 / anchor.frame().unit()),
                        body.yBodyRot - anchor.entity().getYRot(), yaw - anchor.entity().getYRot());
                if (height.isEmpty()) return new Flight(Feasibility.of(Reason.NO_SUPPORT, 0, "takeoff_support"), null, null);
                origin = new Vec3(origin.x, height.getAsDouble() * anchor.frame().unit(), origin.z);
            }
            var height = anchor.turnSupport(candidate.local(), body, yaw - anchor.entity().getYRot());
            if (height.isEmpty()) return new Flight(Feasibility.of(Reason.NO_SUPPORT, 0, "landing_support"), null, null);
            candidate = new SeatTarget(anchor, new Vec3(candidate.local().x, height.getAsDouble(), candidate.local().z));
            destination = candidate.local().scale(anchor.frame().unit());
        }
        var result = arc(body, vec(origin), anchor, swept, vec(destination), delay, search, search.report, seatHost == null);
        if (result instanceof ArcSolver.Plan plan) {
            if (anchor != null && !following) path = List.of(new HopPath.Leg(vec(destination), plan));
            var ready = bank == null || exitClear(body, anchor, delay) ? Feasibility.pass()
                    : Feasibility.of(Reason.NO_SUPPORT, obstructionShortfall, "bank_handoff " + obstruction);
            return new Flight(ready, candidate, plan, following ? leg + 1 < path.size() : entering && !brimOnly);
        }
        String directObstruction = obstruction;
        if (anchor != null && !following) {
            var stops = search.usable(anchor, body);
            long started = System.nanoTime();
            path = HopPath.solve(vec(origin), vec(destination), stops,
                    (a, b) -> arc(body, a, anchor, swept, b, delay, search, false, false));
            timing(body, "path", started);
            if (path != null) {
                var next = path.getFirst();
                var ready = bank == null || exitClear(body, anchor, delay) ? Feasibility.pass()
                        : Feasibility.of(Reason.NO_SUPPORT, obstructionShortfall, "bank_handoff " + obstruction);
                return new Flight(ready, new SeatTarget(anchor,
                        new Vec3(next.at().x(), next.at().y(), next.at().z()).scale(1 / anchor.frame().unit())), next.flight(), path.size() > 1);
            }
        }
        var blocked = (ArcSolver.Blocked) result;
        var reason = blocked.kind() == ArcSolver.Kind.TOO_FAR ? Reason.TOO_FAR : Reason.TOO_HIGH;
        return new Flight(Feasibility.of(reason, blocked.shortfall(), String.format(Locale.ROOT,
                "dx=%.2f dy=%.2f hopHeight=%.2f hopReach=%.2f blocked=%s", origin.subtract(destination).horizontalDistance(),
                destination.y - origin.y, ability.hopHeight(), ability.hopReach(), directObstruction)), null, null);
    }

    private static int marker(String name) { return Math.round(ClipMarkers.of(CLIP).markers().get(name) * 20); }
    public static int takeoffTicks() { return marker("takeoff"); }
    static int landingMarker() { return marker("land"); }
    static int recoveryTicks() { return marker("settled") - landingMarker(); }

    /** Admit the bank leg after the host's drift, each landing beat and the supported turn, not at the old brim point. */
    private boolean exitClear(YukkuriEntity body, SurfaceHost host, int delay) {
        obstructionShortfall = 0;
        if (!ground(body, bank)) { obstruction = "ground_centre"; return false; }
        var local = host.riders().local(body.getUUID());
        float yaw = body.yBodyRot;
        var swept = hosts(body, body.position(), bank);
        for (int i = leg; i < path.size(); i++) {
            var next = path.get(i);
            var at = new Vec3(next.at().x(), next.at().y(), next.at().z()).scale(1 / host.frame().unit());
            float bearing = heading(body, host, local, at, yaw);
            var turnHeight = Floor.turnHeight(host, body, local, yaw - host.entity().getYRot(), bearing - host.entity().getYRot());
            if (turnHeight.isEmpty()) { obstruction = "takeoff_turn"; return false; }
            if (delay > 0) delay += turnTicks(body, yaw, bearing);
            yaw = bearing;
            delay += (int) Math.ceil(next.flight().ticks());
            var height = host.turnSupport(at, body, yaw - host.entity().getYRot());
            if (height.isEmpty()) { obstruction = "landing_support"; return false; }
            local = new Vec3(at.x, height.getAsDouble(), at.z);
            for (int tick = 0; tick <= recoveryTicks(); tick++, delay++) {
                var stand = host.frameAfter(delay).toWorld(local);
                if (!clear(body, stand, null, swept, List.of(Vec.ZERO), delay, yaw)) return false;
            }
            if (i + 1 < path.size()) delay += takeoffTicks() - 1;
        }
        float bearing = SurfaceApproach.yaw(host.frameAfter(delay).toWorld(local), bank);
        if (Floor.turnHeight(host, body, local, yaw - host.entity().getYRot(), bearing - host.entity().getYRot()).isEmpty()) {
            obstruction = "bank_turn"; return false;
        }
        double angle = Mth.wrapDegrees(bearing - yaw);
        int turns = turnTicks(body, yaw, bearing);
        for (int tick = 1; tick <= turns; tick++, delay++) {
            float facing = (float) (yaw + angle * tick / turns);
            var height = host.turnSupport(local, body, facing - host.entity().getYRot());
            if (height.isEmpty()) { obstruction = "turn_support"; return false; }
            local = new Vec3(local.x, height.getAsDouble(), local.z);
            var stand = host.frameAfter(delay).toWorld(local);
            if (!clear(body, stand, null, swept, List.of(Vec.ZERO), delay, facing)) return false;
        }
        for (int tick = 0; tick < takeoffTicks(); tick++, delay++) {
            var stand = host.frameAfter(delay).toWorld(local);
            if (!clear(body, stand, null, swept, List.of(Vec.ZERO), delay, bearing)) return false;
        }
        var result = arc(body, vec(host.frameAfter(delay).toWorld(local)), null, swept, vec(bank), delay, true, true);
        if (result instanceof ArcSolver.Blocked blocked) {
            obstructionShortfall = blocked.shortfall();
            obstruction = blocked.kind() + " shortfall=" + blocked.shortfall() + " " + obstruction;
        }
        return result instanceof ArcSolver.Plan;
    }

    private static int turnTicks(YukkuriEntity body, float from, float to) {
        return (int) Math.ceil(Math.max(0, Math.abs(Mth.wrapDegrees(to - from)) - Face.FACE_ARRIVED) / BodyAbility.of(body).turnRate());
    }

    private boolean onWornBrim(YukkuriEntity body) {
        return body.getVehicle() == wornBrim && ParentCarry.brimmed(wornBrim) && ParentCarry.hold(wornBrim, body) == ParentCarry.Hold.BRIM;
    }

    @Override public void start(YukkuriEntity body) {
        if (carried != null) { carried.start(body); return; }
        if (wornBrim != null) Motor.riderFacing(body, ParentCarry.brimYaw(wornBrim, body));
        departure = body.getVehicle() instanceof SurfaceHost host ? host : null;
        aboard = departure != null && departure == seatHost;
        takeoff = takeoffTicks();
        from = body.position();
        startTick = body.level().getGameTime() - (runUp == null ? 0 : marker("takeoff"));
        underway = true;
    }

    private Progress turn(YukkuriEntity body, float yaw, double tolerance) {
        if (legTurn == null || legTurn.tolerance() != tolerance) {
            legTurn = new Face(yaw, tolerance);
            legTurn.start(body);
        } else {
            legTurn.retarget(yaw);
        }
        return legTurn.tick(body);
    }

    /** A free travel leg shares its turn with the crouch. A supported exit keeps its forecast wind-up. */
    private Progress prepare(YukkuriEntity body) {
        if (plannedAir == 0) {
            var next = solve(body, takeoff - 1);
            if (!next.ready().ok()) return Outcome.of(next.ready().reason(), next.ready().shortfall(), next.ready().detail());
            seat = next.seat();
            plannedAir = Mth.ceil(next.plan().ticks());
        }
        float bearing = legBearing(body);
        float error = Mth.wrapDegrees(bearing - body.yBodyRot);
        boolean blend = travelTurn(body);
        if (crouch == 0 && (blend ? HopHeading.standingTurn(error) : Math.abs(error) > Face.FACE_ARRIVED))
            return turn(body, bearing, Face.FACE_ARRIVED);

        legTurn = null;
        startTick = body.level().getGameTime() - crouch;
        int remaining = takeoff - crouch;
        double rate = BodyAbility.of(body).turnRate();
        if (blend) {
            float step = (float) HopHeading.crouchTurn(error, remaining, plannedAir, rate);
            if (aboard) {
                var result = turn(body, body.yBodyRot + step, 0);
                if (result instanceof Outcome && !(result instanceof Outcome.Done)) return result;
                legTurn = null;
            } else Motor.face(body, body.yBodyRot + step);
        } else if (Math.abs(error) > Face.FACE_ARRIVED && body.getVehicle() instanceof SurfaceHost) {
            // Track gentle host yaw/drift during wind-up so takeoff launches on the marker without toggling pose.
            var result = turn(body, bearing, Face.FACE_ARRIVED);
            if (result instanceof Outcome && !(result instanceof Outcome.Done)) return result;
            legTurn = null;
        }
        if (remaining > 1) return new Running(takeoff - ++crouch, TravelMode.CONSUMED);
        // Host drift and a partial supported turn can leave a different bearing at the takeoff marker.
        error = legError(body);
        if (blend) {
            if (Math.abs(error) > HopHeading.launchAllowance(plannedAir, rate))
                return new Running(Math.abs(error), TravelMode.CONSUMED);
        } else if (Math.abs(error) > Face.FACE_ARRIVED) return turn(body, legBearing(body), Face.FACE_ARRIVED);
        return null;
    }

    @Override public Progress tick(YukkuriEntity body) {
        if (carried != null) return carried.tick(body);
        // The level can tick a just-dismounted passenger again as a free entity in the same world tick.
        if (dismountTick == body.level().getGameTime())
            return new Running(recovery > 0 ? recovery : flight.size() - air, TravelMode.CONSUMED);
        if (rest != null) return finishSeating(body);
        if (recovery > 0) {
            if (--recovery > 0) return new Running(recovery, TravelMode.CONSUMED);
            return settled(body);
        }
        if (!launched) {
            if (wornBrim != null && !onWornBrim(body)) return new Outcome.Interrupted("brim_lost");
            if (onEntryFloor(body)) {
                var entry = seatHost.restEntry(body);
                if (entry == null) return Outcome.of(Reason.NO_ROOM, 0, "entry_place_lost");
                // The entry is only the roomiest way to the turn: she is in already. Where it is taken (a captain's floor centre under a
                // rider seated by her), she turns where she stands and moves straight to her rest place, under the same room checks.
                if (!Floor.advance(seatHost, body, entry.local())) return seatFromEntry(body);
                double left = seatHost.riders().local(body.getUUID()).subtract(entry.local()).horizontalDistance() * seatHost.frame().unit();
                return left > SurfaceApproach.ARRIVAL ? new Running(left, TravelMode.CONSUMED) : seatFromEntry(body);
            }
            if (runUp != null) {
                turn(body, legBearing(body), Face.FACE_ARRIVED);
                legTurn = null;
            } else {
                var preparing = prepare(body);
                if (preparing != null) return preparing;
            }
            // A supported turn can change the sole height. Solve from the position it actually left behind.
            var launch = solve(body, 0);
            if (!launch.ready().ok()) {
                // The leg was admitted facing it, so a refusal counts once the body has turned the rest of the way.
                if (travelTurn(body) && turn(body, legBearing(body), Face.FACE_ARRIVED) instanceof Running turning) return turning;
                return Outcome.of(launch.ready().reason(), launch.ready().shortfall(), launch.ready().detail());
            }
            seat = launch.seat();
            float bearing = legBearing(body);
            boolean blend = travelTurn(body);
            plannedAir = Mth.ceil(launch.plan().ticks());
            double error = Math.abs(Mth.wrapDegrees(bearing - body.yBodyRot));
            if (blend && error > HopHeading.launchAllowance(plannedAir, BodyAbility.of(body).turnRate()))
                return new Running(error, TravelMode.CONSUMED);
            // Aboard, both ends of the turn travel with the same frame as the flight samples.
            float hostYaw = aboard ? seatHost.entity().getYRot() : 0;
            landingYaw = bearing - hostYaw;
            launchYaw = blend ? body.yBodyRot - hostYaw : landingYaw;
            more = launch.more();
            from = aboard ? seatHost.riders().local(body.getUUID()).scale(seatHost.frame().unit()) : body.position();
            var plan = launch.plan();
            var impulse = new Vec(plan.vh() * plan.dir().x(), plan.vy(), plan.vh() * plan.dir().z());
            flight = Ballistic.samples(impulse, plan.ticks());
            if (!aboard) {
                if (wornBrim != null || Attach.of(body) instanceof AttachState.OnHost) {
                    Motor.dismount(body, from, Vec3.ZERO, "hop_takeoff");
                    dismountTick = body.level().getGameTime();
                    if (wornBrim != null) ParentCarry.released(wornBrim, body, "brim_hop");
                }
                Motor.takeoff(body, new Vec3(impulse.x(), impulse.y(), impulse.z()), "hop_takeoff");
            }
            launched = true;
            if (wornBrim != null || StatusEvents.trace()) GameplayLog.event(body, "move",
                    "hop leg={} from={} to={} yaw={} bearing={} airTicks={} width={} apex={} ability={} windUpTicks={} recoveryTicks={}",
                    completedLegs + 1, GameplayLog.at(body.position()), GameplayLog.at(seat == null ? target : seat.world()),
                    body.yBodyRot, SurfaceApproach.yaw(body.position(), seat == null ? target : seat.world()), plan.ticks(),
                    body.getBbWidth(), plan.apex(), BodyAbility.of(body).detail(), runUp == null ? takeoff : 0, recoveryTicks());
            // Consumed travel must advance the first flight segment on the takeoff tick too.
        }
        startTick = body.level().getGameTime() - landingMarker();
        if (seatHost != null && seatHost.entity().isRemoved()) return Outcome.of(Reason.TARGET_GONE, 0, "host_gone");
        if (aboard && body.getVehicle() != seatHost.entity()) return new Outcome.Interrupted("left_host");
        // A sampled endpoint is not ground contact. Let the final downward velocity meet the real floor before handing off.
        if (air >= flight.size() - 1) {
            var contact = ContactResolver.resolve(body);
            if (contact != null) return contact.refused() ? Outcome.of(Reason.NO_ROOM, 0, "mount_refused") : landed(body);
            if (body.onGround()) return landed(body);
            if (body.isInWaterOrBubble()) return Outcome.of(Reason.NO_SUPPORT, 0, "landed_in_water");
            if (++air >= flight.size() + SETTLE) return Outcome.of(Reason.NO_CONTACT, 0, "landing_contact_missing");
            return new Running(flight.size() + SETTLE - air, TravelMode.PASS);
        }
        var p = flight.get(++air);
        if (!aboard && seat == null && body.body() != null && body.body().keptDeformTotal() > 0.05f) {
            float r = Math.clamp(body.body().keptDeformTotal() / io.github.longshou.mcyukkuri.body.SqueezeMarks.MAX_KEPT, 0f, 1f);
            float frac = (float) air / Math.max(1, flight.size() - 1);
            float side = ((startTick / 10L & 1L) == 0L) ? 1f : -1f;
            float baseYaw = launchYaw != landingYaw ? (float) HopHeading.flightYaw(launchYaw, landingYaw, air, flight.size() - 1) : landingYaw;
            Motor.face(body, baseYaw + side * 22f * r * Mth.sin(frac * Mth.PI));
        } else if (air > 1 && launchYaw != landingYaw) {
            float yaw = (float) HopHeading.flightYaw(launchYaw, landingYaw, air, flight.size() - 1);
            Motor.face(body, yaw + (aboard ? seatHost.entity().getYRot() : 0));
        }
        var aim = from.add(p.x(), p.y(), p.z());
        if (aboard) aim = seatHost.frame().toWorld(aim.scale(1 / seatHost.frame().unit()));
        var delta = aim.subtract(body.position());
        if (!carriedClear(body, body.position(), aim)) return Outcome.of(Reason.NO_SUPPORT, 0, "held_arc_blocked " + heldReading(body, aim));
        Motor.velocity(body, aboard ? Vec3.ZERO : delta, "hop_flight");
        var contact = aboard ? null : ContactResolver.resolve(body);
        if (contact != null) return contact.refused() ? Outcome.of(Reason.NO_ROOM, 0, "mount_refused") : landed(body);
        // Cross a bank horizontally before descending, matching the clearance sweep.
        if (aboard && StatusEvents.trace()) {
            var prior = flight.get(air - 1);
            GameplayLog.event(body, "move", "hop flight host={} localDelta={}", seatHost.entity().getUUID(),
                    new Vec3(p.x() - prior.x(), p.y() - prior.y(), p.z() - prior.z()));
        }
        var before = body.position();
        var base = body.getBoundingBox();
        advance(body, delta, "hop_flight");
        if (aboard) {
            // The flight stays in the host's live frame when clear or only grazing a bank lip (see TakeoffLip);
            // a deeper obstruction or barrier along the step leaves the rider at the collision-stopped position.
            var spot = body.position().distanceTo(aim) <= TOUCH || aboardLipClear(body, base, before, aim) ? aim : body.position();
            Motor.spot(seatHost, body, seatHost.frame().toLocal(spot), seatHost.riders().yaw(body.getUUID()), "hop_start");
        } else carriedFlight(body, air);
        peak = Math.max(peak, aboard ? p.y() : body.getY() - from.y);
        double blocked = body.position().distanceTo(aim);
        if (blocked > TOUCH) return Outcome.of(Reason.NO_SUPPORT, blocked, "arc_blocked at=" + GameplayLog.at(body.position()));
        if (air == flight.size() - 1) {
            if (seat != null && !seat.land(body, "hop_contact")) return Outcome.of(Reason.NO_ROOM, 0, "seat_landing_refused");
            if (seat != null) return landed(body);
            // The sampled horizontal travel is already consumed; vanilla only settles down onto the admitted ground point.
            Motor.velocity(body, new Vec3(0, delta.y, 0), "hop_ground_contact");
            return new Running(SETTLE, TravelMode.PASS);
        }
        return new Running(flight.size() - air, TravelMode.CONSUMED);
    }

    /** One tick's step of a flight: across a bank before it drops, the two legs the sweep checked. */
    static void advance(YukkuriEntity body, Vec3 delta, String cause) {
        if (delta.y < 0) Motor.move(body, new Vec3(delta.x, 0, delta.z), cause);
        Motor.move(body, delta.y < 0 ? new Vec3(0, delta.y, 0) : delta, cause);
    }

    /** The sweep every free hop is admitted by, for another flight: whether {@code points} from {@code from} toward {@code to} meet no
     *  block, host surface or body. */
    static boolean sweeps(YukkuriEntity body, Vec3 from, Vec3 to, List<Vec> points) {
        return new Hop(to).clear(body, from, null, hosts(body, from, to), points, 0, body.yBodyRot);
    }

    /** The carried young keeps its seat through the free flight; the sample is traced only. */
    private static void carriedFlight(YukkuriEntity body, int air) {
        for (var passenger : body.getPassengers()) if (passenger instanceof YukkuriEntity child) {
            body.positionRider(child);
            if (StatusEvents.trace()) GameplayLog.event(body, "family", "carry flight child={} hold={} air={} at={} expected={}",
                    child.getUUID(), ParentCarry.hold(body, child).key(), air, child.position(), ParentCarry.rawSeat(body, child, 1));
        }
    }

    private Progress landed(YukkuriEntity body) {
        launched = false;
        plannedAir = 0;
        completedLegs++;
        recovery = recoveryTicks();
        startTick = body.level().getGameTime() - landingMarker();
        return new Running(recovery, TravelMode.CONSUMED, true);
    }

    private Progress settled(YukkuriEntity body) {
        if (!more) {
            if (bank != null) {
                target = bank; bank = null; seatHost = null; aboard = false; path = null; leg = 0;
                crouch = air = 0;
                startTick = body.level().getGameTime();
                return new Running(takeoff, TravelMode.CONSUMED, true);
            }
            if (seatHost == null) return ground(body, body.position()) && (wornBrim == null || !body.isPassenger())
                    ? new Outcome.Done("at=" + GameplayLog.at(body.position()) + " centre_support=true")
                    : Outcome.of(Reason.NO_SUPPORT, 0, "ground_centre_lost");
            if (target != null || brimOnly) return new Outcome.Done("at=" + GameplayLog.at(body.position()));
            return seatFromEntry(body);
        }
        if (!aboard) { aboard = true; path = null; leg = 0; }
        else leg++;
        launched = false;
        crouch = air = 0;
        startTick = body.level().getGameTime();
        return new Running(takeoff, TravelMode.CONSUMED, true);
    }

    /** The shared final turn and supported floor move after a hop or climb reaches the interior entry. */
    Progress seatFromEntry(YukkuriEntity body) {
        rest = seatHost.restSpot(body);
        if (rest == null) return Outcome.of(Reason.NO_ROOM, 0, "rest_place_lost");
        seatingTurn = new Face(seatHost.restFacing(body));
        seatingTurn.start(body);
        return new Running(1, TravelMode.CONSUMED, true);
    }
    private Progress finishSeating(YukkuriEntity body) {
        if (seatingTurn != null) {
            var progress = seatingTurn.tick(body);
            if (!(progress instanceof Outcome.Done)) return progress;
            seatingTurn = null;
        }
        if (!Floor.advance(seatHost, body, rest.local())) return Outcome.of(Reason.NO_ROOM, 0, "rest_place_blocked");
        if (seatHost.settled(body)) {
            GameplayLog.event(body, "body", "boarding complete place=cabin local={} yaw={}", seatHost.riders().local(body.getUUID()), seatHost.riders().yaw(body.getUUID()));
            return new Outcome.Done("rest_place=" + rest.local());
        }
        return new Running(seatHost.riders().local(body.getUUID()).distanceTo(rest.local()), TravelMode.CONSUMED);
    }

    @Override public void abort(YukkuriEntity body, String why) {
        if (carried != null) carried.freeze(body, body.level().getGameTime());
    }
    @Override public void finished(YukkuriEntity body, Outcome outcome) {
        if (exitBlocked != null && (outcome instanceof Outcome.Blocked || outcome instanceof Outcome.Incapable))
            exitBlocked.accept(body, outcome.reason());
    }
    @Override public boolean interruptible() { return !launched && recovery == 0; }
    @Override public boolean brief() { return true; }
    @Override public boolean airborne() { return launched; }
    @Override public MotionPose pose() {
        if (legTurn != null) return legTurn.pose();
        if (seatingTurn != null) return seatingTurn.pose();
        return rest != null ? MotionPose.NONE : new MotionPose(CLIP, startTick, false);
    }
    @Override public String startDetail() { return "from=" + GameplayLog.at(from) + " to=" + (seatHost == null ? GameplayLog.at(target) : seatHost.entity().getUUID())
            + (bank == null ? "" : " bank=" + GameplayLog.at(bank))
            + (wornBrim == null ? "" : " departure=worn_brim carrier=" + wornBrim.getUUID())
            + (runUp == null ? "" : " runSpeed=" + runUp.horizontalDistance()); }
    @Override public String endDetail(Outcome outcome) { return String.format(Locale.ROOT, "legs=%d peak=%.2f airTicks=%d", completedLegs, peak, air); }

    private boolean clear(YukkuriEntity body, Vec3 from, SurfaceHost anchor, List<SurfaceHost> hosts, List<Vec> points, int delay, float yaw) {
        return clear(body, from, anchor, hosts, points, delay, yaw, yaw, null);
    }

    /** Whether an aboard flight step blocked by collision only grazed a lip within {@link TakeoffLip#MAX} along its sweep. */
    private static boolean aboardLipClear(YukkuriEntity body, AABB base, Vec3 before, Vec3 aim) {
        var corner = aim.y < before.y ? new Vec3(aim.x, before.y, aim.z) : new Vec3(before.x, aim.y, before.z);
        var bend = base.move(corner.subtract(before));
        var first = base.minmax(bend);
        var second = bend.minmax(base.move(aim.subtract(before)));
        return TakeoffLip.lift(lift -> body.level().noCollision(body, first.move(0, lift, 0))
                && body.level().noCollision(body, second.move(0, lift, 0))) >= 0;
    }

    /** How far the box of a stand at {@code at} (take-off or landing) sits sunk in a block it rises out of (see {@link TakeoffLip}), 0 if it does not. */
    private static double takeoffLip(YukkuriEntity body, AABB base, Vec3 at) {
        var start = base.move(at.subtract(body.position()));
        double lift = TakeoffLip.lift(l -> body.level().noCollision(body, start.move(0, l, 0)));
        return Math.max(0, lift);
    }

    private record BrimClearance(Predicate<Vec3> hat, List<AABB> occupants) {
        boolean clear(Vec3 corner, Vec3 at, AABB first, AABB second) {
            return hat.test(corner) && hat.test(at) && occupants.stream().noneMatch(box -> box.intersects(first) || box.intersects(second));
        }
    }

    private BrimClearance brimClearance(YukkuriEntity body, float yaw) {
        var occupants = new ArrayList<AABB>();
        occupants.add(wornBrim.getBoundingBox());
        for (var rider : wornBrim.getPassengers()) if (rider instanceof YukkuriEntity other && other != body) {
            var box = other.getBoundingBox();
            if (yaw != wornBrim.bodyYaw()) box = box.move(ParentCarry.seatAfterTurn(wornBrim, other, yaw).subtract(other.position()));
            occupants.add(box);
        }
        return new BrimClearance(ParentCarry.brimExitClearance(wornBrim, body, yaw), occupants);
    }

    private boolean clear(YukkuriEntity body, Vec3 from, SurfaceHost anchor, List<SurfaceHost> hosts, List<Vec> points, int delay,
                          float startYaw, float bearing, BrimClearance brim) {
        AABB base = body.getBoundingBox();
        Vec3 previous = anchor == null ? from : anchor.frameAfter(delay).toWorld(from.scale(1 / anchor.frame().unit()));
        double startY = previous.y, lip = takeoffLip(body, base, previous);
        boolean lipSpent = false;
        // a host stand may sit a hair into the bank block beside it: the fall onto it is held up by that lip (see TakeoffLip.lifted)
        double landing = 0, endY = 0;
        if (anchor != null) {
            var last = points.getLast();
            var frame = anchor.frameAfter(delay + points.size() - 1);
            var end = frame.toWorld(from.add(last.x(), last.y(), last.z()).scale(1 / frame.unit()));
            landing = takeoffLip(body, base, end);
            endY = end.y;
        }
        for (int tick = 0; tick < points.size(); tick++) {
            float yaw = (float) HopHeading.flightYaw(startYaw, bearing, tick, points.size() - 1);
            var point = points.get(tick);
            Vec3 at = from.add(point.x(), point.y(), point.z());
            var frame = anchor == null ? null : anchor.frameAfter(delay + tick);
            if (frame != null) at = frame.toWorld(at.scale(1 / frame.unit()));
            if (anchor != null) {
                var local = frame.toLocal(at);
                if (!anchor.room(body, local, local.y + body.getBbHeight() / frame.unit(), yaw - anchor.entity().getYRot())) {
                    obstruction = "host_room at=" + GameplayLog.at(at); return false;
                }
            }
            Vec3 corner = at.y < previous.y ? new Vec3(at.x, previous.y, at.z) : new Vec3(previous.x, at.y, previous.z);
            if (!carriedClear(body, previous, at, yaw)) {
                obstruction = "held_world at=" + GameplayLog.at(at); return false;
            }
            // the sunk edge of a take-off stand leaves its block with the first rise (this leg's start still counts as sunk)
            double startLip = lipSpent ? 0 : lip;
            boolean falling = at.y < previous.y;
            AABB startBox = base.move(previous.subtract(body.position())).move(0,
                    TakeoffLip.lifted(startLip, previous.y - startY, landing, previous.y - endY, falling), 0);
            AABB cornerBox = base.move(corner.subtract(body.position())).move(0,
                    TakeoffLip.lifted(startLip, corner.y - startY, landing, corner.y - endY, falling), 0);
            AABB atBox = base.move(at.subtract(body.position())).move(0,
                    TakeoffLip.lifted(startLip, at.y - startY, landing, at.y - endY, falling), 0);
            var first = startBox.minmax(cornerBox);
            var second = cornerBox.minmax(atBox);
            if (brim != null && !brim.clear(corner, at, first, second)) {
                obstruction = "worn_brim at=" + GameplayLog.at(at); return false;
            }
            if (!body.level().noCollision(body, first) || !body.level().noCollision(body, second)) {
                bodyBlocked |= bodyCollision(body, first, second);
                obstruction = "world at=" + GameplayLog.at(at) + " from=" + GameplayLog.at(previous)
                        + " tick=" + tick + "/" + (points.size() - 1) + " start=" + GameplayLog.at(from) + " lip=" + lip;
                return false;
            }
            for (SurfaceHost host : hosts) {
                var contactFrame = host == anchor ? frame : host.frameAfter(delay + tick);
                Vec3 local = contactFrame.toLocal(at);
                var height = host.support(local, Floor.shape(host, body, yaw - host.entity().getYRot()));
                if (height.isPresent() && local.y < height.getAsDouble() - TOUCH / host.frame().unit()) {
                    obstruction = "surface at=" + GameplayLog.at(at); return false;
                }
                for (var passenger : body.getPassengers()) if (passenger instanceof YukkuriEntity child) {
                    var offset = carriedOffset(body, child, yaw);
                    var childAt = at.add(offset);
                    var childLocal = contactFrame.toLocal(childAt);
                    var childTop = host.support(childLocal, Floor.shape(host, child,
                            child.yBodyRot + yaw - body.yBodyRot - host.entity().getYRot()));
                    if (childTop.isPresent() && childLocal.y < childTop.getAsDouble() - TOUCH / host.frame().unit()) {
                        obstruction = "held_surface at=" + GameplayLog.at(childAt); return false;
                    }
                }
            }
            // a descent never takes the lip back
            if (lip > 0 && at.y - startY >= lip && at.y >= previous.y) lipSpent = true;
            previous = at;
        }
        return true;
    }

    /** The carried boxes follow both legs of the same horizontal/vertical sweep as their carrier. */
    private boolean carriedClear(YukkuriEntity body, Vec3 from, Vec3 to) {
        return carriedClear(body, from, to, body.yBodyRot);
    }

    private boolean carriedClear(YukkuriEntity body, Vec3 from, Vec3 to, float yaw) {
        var corner = to.y < from.y ? new Vec3(to.x, from.y, to.z) : new Vec3(from.x, to.y, from.z);
        for (var passenger : body.getPassengers()) if (passenger instanceof YukkuriEntity child) {
            var base = child.getBoundingBox().deflate(underway ? HELD_GIVE : 0)
                    .move(body.position().add(carriedOffset(body, child, yaw)).subtract(child.position()));
            var start = base.move(from.subtract(body.position()));
            var bend = base.move(corner.subtract(body.position()));
            var end = base.move(to.subtract(body.position()));
            var first = start.minmax(bend);
            var second = bend.minmax(end);
            if (!body.level().noCollision(child, first) || !body.level().noCollision(child, second)) {
                bodyBlocked |= bodyCollision(child, first, second);
                return false;
            }
        }
        return true;
    }

    /** Where the carried young are against the arc that refused them: their seat, whether the box already stands in a block, and the
     *  yaw the seat will turn through this tick. */
    private String heldReading(YukkuriEntity body, Vec3 aim) {
        var out = new StringBuilder("air=" + air + "/" + (flight == null ? 0 : flight.size() - 1) + " body=" + GameplayLog.at(body.position())
                + " aim=" + GameplayLog.at(aim));
        for (var passenger : body.getPassengers()) if (passenger instanceof YukkuriEntity child)
            out.append(" child=").append(child.getUUID()).append(" hold=").append(ParentCarry.hold(body, child).key())
                    .append(" at=").append(GameplayLog.at(child.position())).append(" inBlock=")
                    .append(!body.level().noCollision(child, child.getBoundingBox().deflate(HELD_GIVE)));
        return out.toString();
    }

    private static Vec3 carriedOffset(YukkuriEntity body, YukkuriEntity child, float yaw) {
        return child.position().subtract(body.position()).yRot((float) Math.toRadians(body.yBodyRot - yaw));
    }

    private static boolean bodyCollision(YukkuriEntity body, AABB corner, AABB at) {
        return !body.level().getEntitiesOfClass(YukkuriEntity.class, corner.minmax(at), other -> other != body && other.isAlive()
                && (other.getBoundingBox().intersects(corner) || other.getBoundingBox().intersects(at))).isEmpty();
    }

    private static Vec vec(Vec3 at) { return new Vec(at.x, at.y, at.z); }
}

package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.family.BraidFetch;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.intent.Step;
import io.github.longshou.mcyukkuri.life.SurfaceApproach;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.ClipMarkers;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.Feasibility;
import io.github.longshou.mcyukkuri.motor.Reason;
import io.github.longshou.mcyukkuri.motor.WaysOver;
import io.github.longshou.mcyukkuri.motor.action.Beckon;
import io.github.longshou.mcyukkuri.motor.action.ChargedHop;
import io.github.longshou.mcyukkuri.motor.action.Face;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Paddle;
import io.github.longshou.mcyukkuri.motor.action.PushOff;
import io.github.longshou.mcyukkuri.motor.action.Walk;
import io.github.longshou.mcyukkuri.motor.geom.BankStand;
import io.github.longshou.mcyukkuri.motor.surface.Floor;
import io.github.longshou.mcyukkuri.motor.surface.SeatTarget;
import io.github.longshou.mcyukkuri.motor.surface.HostMove;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * The short runs of shared actions for boarding, leaving and fetching a young from the captain seat: every target
 * is read when its step is due. A step that cannot be done ends blocked and the intent's runner counts it; nothing here retries.
 */
final class Ferry {
    private Ferry() {}

    private static Step act(Action action) { return new Step.Do(action); }

    /** The shared takeoff from the bank that carries her young with her. Logged when the hop is really taken, so an approach
     *  that never commits is no boarding; whether it landed is read from the mount that follows. */
    private static Step boardingHop(YukkuriEntity body, Hop hop, PlacedHatEntity hat) {
        if (hat.upsideDown()) {
            GameplayLog.limited(body, "aquatic", "boarding.capsized", 200, "boarding none reason=hat_capsized hat={} carrying={}",
                    hat.getUUID(), body.getPassengers().size());
            return act(hop);
        }
        if (!AquaticLife.aboard(body, hat)) for (var rider : body.getPassengers()) if (rider instanceof YukkuriEntity child)
            GameplayLog.event(body, "aquatic", "boarding from bank child={} hat={}", child.getUUID(), hat.getUUID());
        return act(hop);
    }

    /** One approach and up to two corrections before the shared lift. */
    static List<Supplier<Step>> rescuePickup(YukkuriEntity carrier, PlacedHatEntity hat, YukkuriEntity child) {
        return List.of(new Plan.Approach<>(3, () -> ContactGeometry.braidGrip(carrier, child).check(),
                        reason -> rescueMove(carrier, hat, child, reason), Ferry::act),
                () -> act(carrier.family().carry().pickup(child, hat)));
    }

    /** Stop rowing when the grip is ready or its next correction needs different footing. */
    private static boolean alongside(YukkuriEntity carrier, YukkuriEntity child) {
        if (child.isPassenger() || AquaticLife.ashore(child)) return true;
        var grip = ContactGeometry.braidGrip(carrier, child);
        return grip.ready() || !grip.supported();
    }

    private static Action rescueMove(YukkuriEntity carrier, PlacedHatEntity hat, YukkuriEntity child, Reason reason) {
        if (!child.isAlive() || child.isPassenger() || AquaticLife.ashore(child)) return null;
        if (reason == Reason.NO_CONTACT)
            return new Paddle(() -> child.isAlive() ? child.position() : null, distance -> alongside(carrier, child));

        var from = hat.riders().local(carrier.getUUID());
        var rest = hat.restSpot(carrier);
        var stops = new ArrayList<>(hat.hopStops(carrier));
        var entry = hat.restEntry(carrier);
        if (entry != null) stops.add(entry.local());
        var frame = hat.frame();
        stops.sort(Comparator.comparingDouble(stop -> frame.toWorld(stop).distanceToSqr(child.position())));
        if (rest != null) stops.addFirst(rest.local());
        var search = Hop.Search.admission();
        Hop move = null;
        Vec3 destination = null;
        for (var stop : stops) {
            if (Waters.standsAt(hat, carrier, stop)) continue;
            // Inside the cabin the seating move crosses the floor before turning. A direct jump
            // would need a supported takeoff turn at the very spot that refused the grip.
            boolean reseat = rest != null && stop.equals(rest.local()) && hat.insideFloor(carrier, from);
            float yaw = reseat ? hat.restFacing(carrier) - hat.getYRot()
                    : Hop.arrivalYaw(carrier, carrier.position(), new SeatTarget(hat, stop));
            var grip = ContactGeometry.braidGrip(carrier, hat, stop, yaw, child);
            if (!grip.supported() || !grip.ready() && move != null) continue;
            var hop = reseat ? new Hop(hat) : new Hop(hat, stop);
            if (!hop.check(carrier, search).ok()) continue;
            destination = stop;
            move = hop;
            if (grip.ready()) break;
        }
        if (move != null) GameplayLog.event(carrier, "aquatic", "rescue change stance faller={} reason=unstable_grip_stand from={} to={}",
                child.getUUID(), from, destination);
        return move;
    }

    /** Load one young from the bank: board the brim place its braid reaches it from and lift it into a seat; when no brim place
     *  does, do not board first but take it from the ground and carry it aboard; when she has no way aboard now (the hull out
     *  of reach, her place taken) she works on getting aboard herself first and lifts nothing. No step is started on a stand
     *  its own admission refuses, and no failed step is run again. */
    static List<Supplier<Step>> loadFromBank(YukkuriEntity carrier, PlacedHatEntity hat, YukkuriEntity child, Beckoning beckoning) {
        boolean aboard = AquaticLife.aboard(carrier, hat);
        if (aboard && BraidFetch.withinReach(carrier, child))
            return List.of(() -> act(carrier.family().carry().pickup(child, hat)));
        var stops = reachingStops(carrier, hat, child);
        if (aboard) {
            var seen = child.position();
            return List.of(() -> boardHop(carrier, hat, child, beckoning, stops, seen));
        }
        if (!stops.isEmpty()) return boardNear(carrier, hat, child, beckoning, stops);
        // She does not lift a young she could only set down again: with no way aboard now (the hull out of reach, her place taken)
        // she works on getting aboard herself first.
        if (!canBoard(carrier, hat)) return hopAboard(carrier, hat, beckoning);
        return List.of(() -> act(carrier.family().carry().pickup(child, hat)));
    }

    /** How many brim places a boarding is chosen from. */
    private static final int STOPS = 8;

    /** The brim places she could work a young from, nearest to it first: those whose braid reaches it once she stands there.
     *  Empty when no brim place does. */
    private static List<Vec3> reachingStops(YukkuriEntity carrier, PlacedHatEntity hat, YukkuriEntity child) {
        var frame = hat.frame();
        int asked = 0;
        var out = new ArrayList<Vec3>();
        for (var stop : hat.hopStops(carrier).stream()
                .sorted(Comparator.comparingDouble(stop -> frame.toWorld(stop).distanceToSqr(child.position()))).toList()) {
            if (asked++ >= STOPS) break;
            if (AquaticLife.aboard(carrier, hat) && Waters.standsAt(hat, carrier, stop)) continue;
            var seat = new SeatTarget(hat, stop);
            float yaw = Hop.arrivalYaw(carrier, carrier.position(), seat);
            if (!seat.available(carrier, yaw)) continue;
            if (ContactGeometry.braidGrip(carrier, hat, stop, yaw, child).ready()) out.add(stop);
        }
        return out;
    }

    /** Pure: the bank pressing {@code hat} while its captain stands off the floor on the brim (null if seated, capsized, or clear of banks). */
    static Waters.Edge pinnedBank(YukkuriEntity body, PlacedHatEntity hat) {
        if (!AquaticLife.aboard(body, hat) || hat.owner() != body || hat.capsized()
                || hat.insideFloor(body, hat.riders().local(body.getUUID()))) return null;
        return Waters.edges(body, body.position(), 2, false).stream().findFirst()
                .filter(e -> e.edge().subtract(body.position()).multiply(1, 0, 1).length() < body.getBbWidth() + .5).orElse(null);
    }

    /** The captain's own hull holds her on its brim, off the floor (a launch hop that came down short and left her on the rim
     *  stand): she cannot turn there, so every turn from that spot is refused for ever. She steps in to her rest place first (the
     *  shared seating hop), from where each later turn, paddle stroke and take-off works. Only when the hull lies pressed to the bank, where the
     *  turn is refused by the bank blocks: she poles the hull off first. Null when she stands on the floor, no bank holds her, or the push is not feasible. */
    static List<Supplier<Step>> reseat(YukkuriEntity body, PlacedHatEntity hat) {
        if (!AquaticLife.aboard(body, hat) || hat.owner() != body || hat.capsized()
                || hat.insideFloor(body, hat.riders().local(body.getUUID()))) return null;
        var bank = pinnedBank(body, hat);
        GameplayLog.limited(body, "aquatic", "reseat.brim", 200, "reseat from brim hat={} at={} pressed_to_bank={}", hat.getUUID(),
                GameplayLog.at(body.position()), bank != null);
        if (bank == null) return null;
        var push = new PushOff(bank.normal());
        if (!push.check(body).ok()) return null;
        return List.of(() -> act(push), () -> act(HostMove.board(body, hat)));
    }

    /** Aboard but on the brim (a hop that landed short of her seat, or one that took her over the rim): the shared seating hop to her
     *  rest place, from where turns and strokes work. Null when she is seated or not aboard. */
    static List<Supplier<Step>> seat(YukkuriEntity body, PlacedHatEntity hat) {
        if (!AquaticLife.aboard(body, hat) || hat.capsized() || !PlayAboard.onBrim(body, hat)) return null;
        return List.of(() -> act(HostMove.board(body, hat)));
    }

    /** Approach the bank, then land at the host's current admitted seat. A body standing in the takeoff arc — one not riding the
     *  hull — is waited out with the boat call; a body entering after takeoff remains an honest flight failure. A capsized hull is
     *  no footing to board: its righting belongs to the reclaim, so the boarding ends there instead of waiting for it to steady. */
    static List<Supplier<Step>> hopAboard(YukkuriEntity body, PlacedHatEntity hat, Beckoning beckoning) {
        if (AquaticLife.aboard(body, hat)) return hat.settled(body) ? null : List.of(() -> act(HostMove.board(body, hat)));
        // Only a righting makes a capsized hull steady again; that is the reclaim's own way, not a wait a boarding could end.
        if (hat.upsideDown()) {
            GameplayLog.limited(body, "aquatic", "boarding.capsized", 200, "boarding none reason=hat_capsized hat={} carrying={}",
                    hat.getUUID(), body.getPassengers().size());
            return null;
        }
        var hop0 = new Hop(hat);
        var ready0 = hop0.check(body, Hop.Search.admission());
        boolean canBeckon0 = beckoning != null && drawnToBank(ready0) && beckoning.near(body, hat);
        boolean canWalk0 = boardingApproach(body, hat, beckoning, Hop.Search.admission(), canBeckon0) != null;
        if (WatersKeys.boardStep(ready0.ok(), canWalk0, canBeckon0, hop0.blockedByBody(body)) == WatersKeys.BoardStep.FAIL) {
            GameplayLog.limited(body, "aquatic", "board.no_stand", 200,
                    "board none reason=no_dry_hop_stand hat={} hop={} detail={} carrying={}", hat.getUUID(), ready0.reason(), ready0.detail(),
                    body.getPassengers().size());
            return null;
        }
        Supplier<Hop> hop = () -> new Hop(hat);
        return List.of(() -> hat.upsideDown() ? null : new Step.Wait(() -> hat.steady() || hat.upsideDown(), 60, "hat_settles"),
                () -> hat.upsideDown() ? null : approachHull(body, hat, beckoning),
                () -> hat.upsideDown() ? null : act(new Face(SurfaceApproach.yaw(body.position(), hat.position()))),
                () -> hat.upsideDown() || beckoning == null || !drawnToBank(hop.get().check(body)) ? null : beckoning.step(body, hat),
                // after the turn the way aboard is read again from where she now stands (a lip leg, a stroke already paid)
                () -> hat.upsideDown() ? null : approachHull(body, hat, null),
                () -> {
                    if (hat.upsideDown()) return null;
                    var action = hop.get();
                    return action.blockedByBody(body) ? bodyWait(body, action) : null;
                },
                // Logged when the boarding is really taken: an approach that never commits is no boarding.
                () -> boardingHop(body, hop.get(), hat));
    }

    /** A refused landing a hull nearer the bank can change: out of hop reach, or no room because its young cannot leave it from here
     *  either (their own exit is out of reach too). One paddling session per run draws the hull in while it comes; another refusal is
     *  not helped. */
    private static boolean drawnToBank(Feasibility ready) {
        return ready.reason() == Reason.TOO_FAR || ready.reason() == Reason.NO_ROOM;
    }

    private static Step approachHull(YukkuriEntity body, PlacedHatEntity hat, Beckoning beckoning) {
        var hop = new Hop(hat);
        var search = Hop.Search.admission();
        var ready = hop.check(body, search);
        if (ready.ok()) return null;
        boolean canBeckon = beckoning != null && drawnToBank(ready) && beckoning.near(body, hat);
        var move = boardingApproach(body, hat, beckoning, search, canBeckon);
        return switch (WatersKeys.boardStep(ready.ok(), move != null, canBeckon, hop.blockedByBody(body))) {
            case READY -> null;
            case APPROACH -> act(move);
            case BECKON -> beckoning.step(body, hat);
            case WAIT_BODY -> bodyWait(body, hop);
            case FAIL -> {
                GameplayLog.limited(body, "aquatic", "board.no_stand", 200,
                        "board none reason=no_dry_hop_stand hat={} hop={} detail={} carrying={}", hat.getUUID(), ready.reason(), ready.detail(),
                        body.getPassengers().size());
                yield null;
            }
        };
    }

    /** Walk to an admitted takeoff when possible. A corner too narrow to walk onto can still support a hop landing; where neither a
     *  walk nor a hop gets her there, the charged jump or a step of earth may ({@link #overAboard}). */
    private static Action boardingApproach(YukkuriEntity body, PlacedHatEntity hat, Beckoning beckoning, Hop.Search search, boolean mayBeckon) {
        int range = Math.max(4, (int) Math.ceil(Beckon.reach(body)));
        var edges = Waters.edges(body, hat.position(), range, false);
        var board = new Hop(hat);
        Vec3 strokeStand = null;
        var walkStands = new ArrayList<Vec3>();
        var lips = new ArrayList<Vec3>();
        Map<Vec3, Boolean> approachable = new HashMap<>();
        for (var edge : edges) {
            var centre = Waters.boardingStand(edge, body);
            var aligned = Floor.point(BankStand.alongFace(Floor.vec(centre), Floor.vec(edge.normal()), Floor.vec(hat.position())));
            for (var stand : aligned.equals(centre) ? List.of(centre) : List.of(aligned, centre)) {
                if (!SurfaceApproach.supported(body, stand)) continue;
                walkStands.add(stand);
                // A walk already within its arrival tolerance would leave the refused takeoff unchanged.
                boolean reachable = !SurfaceApproach.at(body, stand) && board.checkFrom(body, stand, search).ok();
                if (!reachable && (strokeStand != null || beckoning == null
                        || !beckoning.nearFrom(body, hat, stand, SurfaceApproach.yaw(stand, hat.position())))) continue;
                if (!approachable.computeIfAbsent(stand, s -> SurfaceApproach.why(body, s) == null
                        && SurfaceApproach.occupant(body, s) == null && SurfaceApproach.canApproach(body, s))) continue;
                if (reachable) return new Walk(stand);
                strokeStand = stand;
            }
        }
        if (AquaticLife.ashore(body)) for (var edge : edges) {
            var lip = Hop.bankStand(edge.edge(), edge.normal(), hat.position());
            if (SurfaceApproach.at(body, lip)) continue;
            var toLip = new Hop(lip);
            if (!board.checkFrom(body, lip, search).ok()) continue;
            lips.add(lip);
            if (toLip.check(body, search).ok()) return toLip;
            // Too far from the bank corner here: walk to the stand beside it first, and hop there.
            for (var stand : walkStands)
                if (!SurfaceApproach.at(body, stand) && toLip.checkFrom(body, stand, search).ok()
                        && approachable.computeIfAbsent(stand, s -> SurfaceApproach.why(body, s) == null
                        && SurfaceApproach.occupant(body, s) == null && SurfaceApproach.canApproach(body, s))) return new Walk(stand);
        }
        if (strokeStand != null) return new Walk(strokeStand);
        // Drawing the hull in from where she stands is an ordinary way and comes before these, but only when beckoning can actually run.
        if (!AquaticLife.ashore(body) || mayBeckon) return null;
        return overAboard(body, lips, walkStands);
    }

    /** How many boarding stands a way over is looked for to. */
    private static final int OVER_STANDS = 2;

    /** The charged jump onto a lip no walk or hop reaches, else the way the shared chooser opens toward a boarding stand: walk to
     *  where it is done, then do it. Null when her body has none. */
    private static Action overAboard(YukkuriEntity body, List<Vec3> lips, List<Vec3> stands) {
        if (BodyAbility.chargeRefusal(body) == null && !body.motor().leapSpent(body.position(), body.life().energy()))
            for (var lip : lips)
                if (Hop.ground(body, lip) && ChargedHop.reaches(body, body.position(), lip)) return new ChargedHop(body.position(), lip);
        for (var stand : stands.subList(0, Math.min(OVER_STANDS, stands.size()))) {
            var ways = WaysOver.find(body, stand, Set.of());
            if (!ways.isEmpty()) {
                var way = ways.getFirst();
                return SurfaceApproach.arrived(body, way.stand()) ? way.action().get() : new Walk(way.stand());
            }
        }
        return null;
    }

    /** The same direct hop, bank walk or supported corner hop that boarding can actually use. */
    static boolean canBoard(YukkuriEntity body, PlacedHatEntity hat) {
        return Waters.boardable(body, hat, () -> {
            // One decision: the hull's place for this young is searched once, not again from every bank stand.
            var search = Hop.Search.admission();
            var ready = new Hop(hat).check(body, search);
            var beckon = new Beckoning();
            return ready.ok() || boardingApproach(body, hat, beckon, search, drawnToBank(ready) && beckon.near(body, hat)) != null;
        });
    }

    /** Board to work a young from the hull: walk to the boarding stand, face it, then hop where the braid reaches the young from —
     *  chosen where she stands, so its own hop admission is the one read. */
    private static List<Supplier<Step>> boardNear(YukkuriEntity body, PlacedHatEntity hat, YukkuriEntity child, Beckoning beckoning,
                                                  List<Vec3> stops) {
        var seen = child.position();
        var edge = Waters.beside(hat, body);
        var stand = edge == null ? null : Waters.boardingStand(edge, body);
        return List.of(() -> stand == null || SurfaceApproach.arrived(body, stand) ? null : act(new Walk(stand)),
                () -> {
                    float yaw = SurfaceApproach.yaw(body.position(), hat.position());
                    return Math.abs(Mth.wrapDegrees(yaw - body.yBodyRot)) > Face.FACE_ARRIVED ? act(new Face(yaw)) : null;
                },
                // Turning toward the hull can put the child behind her. Keep the observed aim until she sees it again.
                () -> body.family().headcount().perceivesNow(child)
                        ? boardHop(body, hat, child, beckoning, reachingStops(body, hat, child), child.position())
                        : boardHop(body, hat, child, beckoning, stops, seen));
    }

    /** One boarding hop: the nearest brim place the braid reaches the young from whose own hop is admitted here, else her own
     *  seat, else her entrance place. */
    private static Step boardHop(YukkuriEntity body, PlacedHatEntity hat, YukkuriEntity child, Beckoning beckoning,
                                 List<Vec3> stops, Vec3 seen) {
        var candidates = new ArrayList<SeatTarget>(stops.size() + 1);
        for (var stop : stops) candidates.add(new SeatTarget(hat, stop));
        var chosen = HostMove.firstHop(body, candidates);
        if (chosen != null) return boardingHop(body, (Hop) chosen.action(), hat);
        if (AquaticLife.aboard(body, hat)) return hopAshore(body).get();
        var seat = hat.restSpot(body);
        if (seat != null) {
            var seatMove = HostMove.firstHop(body, List.of(seat));
            if (seatMove != null) return boardingHop(body, (Hop) seatMove.action(), hat);
        }
        var entrance = Hop.ontoBrim(hat, seen);
        var available = entrance.check(body);
        if (available.ok()) return boardingHop(body, entrance, hat);
        if (beckoning != null && available.reason() == Reason.TOO_FAR) {
            var stroke = beckoning.step(body, hat);
            if (stroke != null) return stroke;
        }
        GameplayLog.limited(body, "aquatic", "board.no_place", 200, "board no place child={} reason={} detail={}",
                child.getUUID(), available.reason(), available.detail());
        return entrance.blockedByBody(body) ? bodyWait(body, entrance) : null;
    }

    /** Wait for a body in the takeoff arc, bounded by three boat calls; the shared hop check is read again every tick. */
    private static Step bodyWait(YukkuriEntity body, Hop hop) {
        int ticks = ClipMarkers.of(Behaviors.BOAT_CALL).length();
        GameplayLog.limited(body, "aquatic", "board.wait", ticks, "board waiting reason=body_in_arc budget={}", ticks * 3);
        return new Step.Wait(() -> !hop.blockedByBody(body), ticks * 3, null);
    }

    /** One intent run's beckoning: its own hat afloat within this body's stroke reach of the bank where it stands is stroked in
     *  (Beckon, itself one session that keeps paddling while the hat keeps coming nearer and stops once it does not), and once such
     *  a session failed (too far still, out of energy, nothing to draw) the run does not beckon again but waits for drift or takes
     *  another way: no strokes paid over and over. */
    static final class Beckoning {
        private Beckon tried;

        /** Whether one stroke could help now: none tried yet this run, her own hat on the water, and the stroke itself applicable
         *  where she stands facing it — the action's own check is the only reach test, so admitting a stroke and running it never
         *  disagree. The cheap read a wait can make every tick. */
        boolean near(YukkuriEntity body, PlacedHatEntity hat) {
            return nearFrom(body, hat, body.position(), body.getYRot());
        }

        private boolean nearFrom(YukkuriEntity body, PlacedHatEntity hat, Vec3 stand, float yaw) {
            return tried == null && PlacedHatEntity.find(body) == hat && AquaticLife.onWater(hat) && AquaticLife.ashore(body)
                    && new Beckon(hat).checkFrom(body, stand, yaw).ok();
        }

        /** Whether this intent run has already tried a beckoning session. */
        boolean tried() { return tried != null; }

        /** The beckon step, or null when no stroke applies; one session per run, so a drawn-in or failed one is never paid over
         *  again. */
        Step step(YukkuriEntity body, PlacedHatEntity hat) { return near(body, hat) ? act(tried = new Beckon(hat)) : null; }
    }

    /** Leave through the admitted brim and bank points in one shared hop action. */
    static Supplier<Step> hopAshore(YukkuriEntity body) {
        return () -> {
            if (body.getVehicle() instanceof PlacedHatEntity hat) {
                var hop = Waters.shoreHop(hat, body);
                return hop == null ? null : act(hop);
            }
            var at = Waters.ashore(body);
            return at == null ? null : act(new Hop(at));
        };
    }

}

package io.github.longshou.mcyukkuri.headwear;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.ContactGeometry;
import io.github.longshou.mcyukkuri.motor.geom.FloorSearch;
import io.github.longshou.mcyukkuri.motor.geom.Vec;
import io.github.longshou.mcyukkuri.motor.geom.BodyFootprint;
import io.github.longshou.mcyukkuri.motor.geom.BraidSweep;
import io.github.longshou.mcyukkuri.motor.geom.Disc;
import io.github.longshou.mcyukkuri.motor.geom.PlaceGeometry;
import io.github.longshou.mcyukkuri.family.ParentCarry;
import io.github.longshou.mcyukkuri.motor.surface.Floor;
import io.github.longshou.mcyukkuri.motor.surface.Occupancy;
import io.github.longshou.mcyukkuri.motor.surface.SeatTarget;
import io.github.longshou.mcyukkuri.status.GameplayLog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The round hull carries real footprints on a continuous floor; preferences never reserve positions. */
public final class HullSurface implements HatSurface {
    static final HatSurface INSTANCE = new HullSurface();
    @Override public double contactHeight(PlacedHatEntity hat, YukkuriEntity body, Vec3 feet, List<AABB> envelope) {
        return hat.support(hat.frame().toLocal(feet), body).orElse(Double.NaN);
    }
    @Override public boolean bears(PlacedHatEntity hat, YukkuriEntity body) {
        return hat.hasPassenger(body) || !hat.cooling(body) && (body.getUUID().equals(hat.ownerYukkuri())
                || hat.admits(body));
    }
    @Override public boolean mountable(PlacedHatEntity hat, YukkuriEntity body) {
        var local = hat.frame().toLocal(body.position());
        var height = support(hat, local, body);
        return hat.bears(body) && height.isPresent() && Math.abs(local.y - height.getAsDouble()) * hat.unit() <= .05
                && hat.room(body, local);
    }
    @Override public Vec3 boarded(PlacedHatEntity hat, YukkuriEntity body) { return hat.frame().toLocal(body.position()); }
    @Override public void tickRiders(PlacedHatEntity hat) { hat.squeeze(); Floor.settle(hat); }
    /** Whether {@code local} lies on the captain's horizontal seat line (HullBounds.HOME), regardless of yaw or swollen height. */
    public static boolean onCaptainSeat(PlacedHatEntity hat, Vec3 local) {
        return local != null && HullBounds.onCaptainSeat(local.x, local.z, hat.unit(), Occupancy.MARGIN);
    }
    /** The captain's seat line and bow-facing pose; a swollen underside can rest above the floor. */
    public static boolean captainAtRest(PlacedHatEntity hat, YukkuriEntity body) {
        return onCaptainSeat(hat, hat.riders().local(body.getUUID()))
                && Math.abs(hat.riders().yaw(body.getUUID())) <= 3;
    }
    @Override public boolean settled(PlacedHatEntity hat, YukkuriEntity body) {
        if (hat.capsized()) return false;
        if (body.getVehicle() instanceof YukkuriEntity carrier && carrier == hat.placeCarrier()
                && ParentCarry.hold(carrier, body) == ParentCarry.Hold.HEAD)
            return ParentCarry.holdProblem(carrier, body, ParentCarry.Hold.HEAD, true) == null;
        if (body.getVehicle() != hat || !Floor.standing(body)) return false;
        var at = hat.riders().local(body.getUUID());
        var support = hat.support(at, body);
        if (support.isEmpty() || Math.abs(at.y - support.getAsDouble()) > Occupancy.MARGIN / hat.unit()) return false;
        return body.getUUID().equals(hat.ownerYukkuri()) ? captainAtRest(hat, body) : hat.room(body, at);
    }
    private static Disc hatDisc(PlacedHatEntity hat, YukkuriEntity body, Vec3 at) {
        double bottom = HatGeometry.anchor().y * body.growthScale() * body.getScale() / 16 / hat.unit();
        return new Disc(at.x, at.z, ParentCarry.headwearRadius(body) / hat.unit(), at.y + bottom,
                at.y + bottom + .3 * body.growthScale() * body.getScale() / 16 / hat.unit());
    }
    @Override public boolean room(PlacedHatEntity hat, YukkuriEntity body, Vec3 local, double top, float yaw) {
        if (!hat.shapedRoom(body, local, top, yaw)) return false;
        if (body.getUUID().equals(hat.ownerYukkuri()) || !hat.insideFloor(body, local)) return true;
        return roomAround(hat, body).clear(hatDisc(hat, body, local));
    }
    /** {@link #room} with the captain's envelope and the other riders' hats read once for the whole search. */
    @Override public Predicate<Vec3> roomAt(PlacedHatEntity hat, YukkuriEntity body) {
        var profile = hat.profile();
        double unit = hat.unit();
        return roomAt(hat, body, profile, unit, body.getBbHeight() / unit);
    }
    private static Predicate<Vec3> roomAt(PlacedHatEntity hat, YukkuriEntity body, HullProfile profile, double unit, double tall) {
        float yaw = Floor.yaw(hat, body);
        boolean owner = body.getUUID().equals(hat.ownerYukkuri());
        var around = owner ? null : roomAround(hat, body);
        double floorMargin = Occupancy.MARGIN / unit;
        return local -> hat.shapedRoom(body, local, local.y + tall, yaw)
                && (owner || !(profile.inOpening(local.x, local.z) && local.y - profile.floor() <= floorMargin)
                        || around.clear(hatDisc(hat, body, local)));
    }
    @Override public boolean stepRoom(PlacedHatEntity hat, YukkuriEntity body, Vec3 from, Vec3 to) {
        if (!hat.shapedRoom(body, to, to.y + body.getBbHeight() / hat.unit(), Floor.yaw(hat, body))) return false;
        if (body.getUUID().equals(hat.ownerYukkuri()) || !hat.insideFloor(body, to)) return true;
        return roomAround(hat, body).step(hatDisc(hat, body, from), hatDisc(hat, body, to));
    }
    private record Room(List<FloorSearch.Placed> captain, List<Disc> riders) {
        private static double wall(Disc hat) { return HullBounds.innerRadius(hat.bottom() * HullBounds.UNIT) / HullBounds.UNIT; }
        boolean clear(Disc hat) { return PlaceGeometry.cabin(hat, wall(hat), captain, riders, .3 / HullBounds.SCALE); }
        /** The same bodies, with no hollow wall: a brim seat lies outside the wall the hat's brim hangs over. */
        boolean clearBrim(Disc hat) { return PlaceGeometry.clear(hat, captain, riders, .3 / HullBounds.SCALE); }
        boolean step(Disc from, Disc to) { return PlaceGeometry.cabinStep(from, wall(from), to, wall(to), captain, riders, .3 / HullBounds.SCALE); }
    }
    private static Room roomAround(PlacedHatEntity hat, YukkuriEntity body) {
        var captain = hat.owner();
        var envelope = new ArrayList<FloorSearch.Placed>();
        if (captain != null) {
            var at = captain.getVehicle() == hat ? Floor.vec(hat.riders().local(captain.getUUID())) : HullBounds.HOME.scale(1 / HullBounds.UNIT);
            float yaw = captain.getVehicle() == hat ? hat.riders().yaw(captain.getUUID()) : 0;
            for (float turn : captain.family().holdsBirthStation() || captain.careApproach().cooperatingWith(body)
                    ? new float[]{yaw} : new float[]{-15, 0, 15, yaw}) envelope.add(new FloorSearch.Placed(BodyFootprint.envelope(captain.assetId(),
                    captain.getBbWidth() / hat.unit(), captain.getBbHeight() / hat.unit(), Math.toRadians(turn)), at));
        }
        var others = hat.getPassengers().stream().filter(p -> p != body && p != captain).map(p -> (YukkuriEntity) p)
                .map(p -> hatDisc(hat, p, hat.riders().local(p.getUUID()))).toList();
        return new Room(envelope, others);
    }
    @Override public List<Vec3> hopStops(PlacedHatEntity hat, YukkuriEntity body) {
        return HullBounds.brimPlaces(body.assetId(), body.getBbWidth(), body.getBbHeight(),
                hat.hullScale(), Floor.shape(hat, body).yaw()).stream().map(Floor::point)
                // the stops another rider's pose keeps empty beside the captain
                .filter(stop -> !hat.behavior().keepsOff(hat, body, stop)).toList();
    }
    /** The shared brim places this young plays from: out on the brim's edge ring ({@link #hopStops}, the huddle arc already
     *  empty), where its worn hat clears the captain and the other riders through the play and the rest and the captain's
     *  braid does not sweep through it. */
    @Override public List<SeatTarget> playSeats(PlacedHatEntity hat, YukkuriEntity body, int limit) {
        var around = roomAround(hat, body);
        return hat.places(body, SeatTarget.Kind.BRIM, Integer.MAX_VALUE).stream()
                .filter(seat -> around.clearBrim(hatDisc(hat, body, seat.local())))
                .filter(seat -> !braidHits(hat, body, seat.local())).limit(limit).toList();
    }
    /** The young's body and hair at {@code at} as a footprint circle over its height, in hat units. */
    private static Disc riderDisc(PlacedHatEntity hat, YukkuriEntity body, Vec3 at) {
        var shape = BodyFootprint.envelope(body.assetId(), body.getBbWidth() / hat.unit(), body.getBbHeight() / hat.unit(), 0);
        double bottom = Double.POSITIVE_INFINITY, top = Double.NEGATIVE_INFINITY;
        for (var column : shape.columns()) {
            bottom = Math.min(bottom, column.bottom());
            top = Math.max(top, column.top());
        }
        return new Disc(at.x, at.z, shape.radius(), at.y + bottom, at.y + top);
    }
    /** Whether the captain's braid, carried through her drifting and rowing clips, reaches this young's body or worn hat resting at {@code local}. */
    public static boolean braidHits(PlacedHatEntity hat, YukkuriEntity body, Vec3 local) {
        var captain = hat.placeCarrier();
        if (captain == null || !ContactGeometry.braided(captain)) return false;
        var seat = hat.riders().local(captain.getUUID());
        double yaw = Math.toRadians(hat.riders().yaw(captain.getUUID()));
        double scale = captain.growthScale() * captain.getScale() / hat.hullScale();
        var sweep = BraidSweep.marisa();
        return sweep.hits(seat.x, seat.y, seat.z, yaw, scale, riderDisc(hat, body, local))
                || sweep.hits(seat.x, seat.y, seat.z, yaw, scale, hatDisc(hat, body, local));
    }
    public static List<Vec3> hopStops(YukkuriEntity body, float hullScale) {
        return HullBounds.brimPlaces(body.assetId(), body.getBbWidth(), body.getBbHeight(), hullScale, 0)
                .stream().map(Floor::point).toList();
    }
    @Override public Vec3 landingSpot(PlacedHatEntity hat, YukkuriEntity body, Vec3 edge) {
        return hopStops(hat, body).stream().filter(p -> new SeatTarget(hat, p).available(body))
                .min(Comparator.comparingDouble(p -> p.distanceToSqr(edge))).orElse(null);
    }
    @Override public List<SeatTarget> restSpots(PlacedHatEntity hat, YukkuriEntity body, int limit) {
        if (!hat.bears(body)) return none(hat, body, "admission");
        if (body.getUUID().equals(hat.ownerYukkuri())) {
            var home = Floor.point(HullBounds.HOME.scale(1 / HullBounds.UNIT));
            var height = hat.support(home, Floor.shape(hat, body, 0));
            if (height.isEmpty()) return none(hat, body, "captain_support");
            var target = new SeatTarget(hat, new Vec3(home.x, height.getAsDouble(), home.z), SeatTarget.Kind.CABIN);
            return target.available(body) ? List.of(target) : none(hat, body, "captain_room");
        }
        var out = new ArrayList<SeatTarget>();
        var shape = Floor.shape(hat, body);
        var anchor = HullBounds.HOME.scale(1 / HullBounds.UNIT);
        var captain = hat.owner();
        if (!body.getUUID().equals(hat.ownerYukkuri()) && captain != null) {
            boolean aboard = hat.settled(captain);
            if (aboard) anchor = Floor.vec(hat.riders().local(captain.getUUID()));
            float yaw = aboard ? hat.riders().yaw(captain.getUUID()) : 0;
            double angle = Math.toRadians(yaw), x = Math.sin(angle), z = -Math.cos(angle);
            double reach = FloorSearch.extent(Floor.shape(hat, captain, yaw), x, z)
                    + FloorSearch.extent(shape, -x, -z) + hat.roomGap();
            anchor = anchor.add(new Vec(x * reach, 0, z * reach));
        }
        double range = HullBounds.MOUTH / HullBounds.UNIT + anchor.hlen();
        var profile = hat.profile();
        double unit = hat.unit();
        double floorY = profile.floor();
        double margin = Occupancy.MARGIN / unit;
        double gap = hat.roomGap();
        double width = body.getBbWidth() / unit, tall = body.getBbHeight() / unit;
        var baseFootprint = BodyFootprint.of(body.assetId(), width, tall, 0);
        var turnEnvelope = BodyFootprint.envelope(body.assetId(), width, tall, 0);
        double lowest = Double.POSITIVE_INFINITY;
        for (var c : baseFootprint.columns()) lowest = Math.min(lowest, c.bottom());
        double turnRest = floorY - lowest;
        var others = Floor.others(hat, body);
        var room = roomAt(hat, body, profile, unit, tall);
        // A place is one the rider can also turn round on and so leave: its hair, swept round, stays off the wall (PlacedHatEntity.turnable).
        var turnless = new int[1];
        var candidates = FloorSearch.spots((x,z,fp) -> {
                    if (!profile.inOpening(x,z)) return Double.NaN;
                    double y = profile.support(x,z,fp);
                    if (!Double.isFinite(y) || y - floorY > margin) return Double.NaN;
                    if (!FloorSearch.clear(fp, new Vec(x, y, z), others, gap)) return Double.NaN;
                    if (!room.test(new Vec3(x, y, z))) return Double.NaN;
                    if (profile.turnSupport(x, z, turnEnvelope) - turnRest <= margin) return y;
                    turnless[0]++;
                    return Double.NaN;
                },
                floorY, margin, shape, others, anchor,
                range, true, gap, limit);
        for (var p : candidates) {
            var target = new SeatTarget(hat, Floor.point(p));
            if (!out.contains(target)) out.add(target);
            if (out.size() == limit) return out;
        }
        // "turn": at least one floor point clear of the captain was left out because the rider could not turn round there.
        return out.isEmpty() ? none(hat, body, turnless[0] > 0 ? "turn" : "room") : out;
    }
    private static List<SeatTarget> none(PlacedHatEntity hat, YukkuriEntity body, String reason) {
        int suppressed = GameplayLog.admit(hat, "hat", "rest_spot." + body.getUUID(), 1200);
        if (suppressed >= 0) {
            double capacity = HullBounds.capacity(hat.hullScale() / HullBounds.SCALE);
            GameplayLog.limitedEvent(hat, "hat", suppressed,
                    "rest spot none body={} reason={} load={} capacity={}", body.getUUID(), reason, hat.loadRatio() * capacity, capacity);
        }
        return List.of();
    }
}

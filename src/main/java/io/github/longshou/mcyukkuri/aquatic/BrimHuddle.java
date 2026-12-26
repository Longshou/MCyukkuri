package io.github.longshou.mcyukkuri.aquatic;

import io.github.longshou.mcyukkuri.entity.Behaviors;
import io.github.longshou.mcyukkuri.entity.YukkuriAction;
import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.headwear.HullBounds;
import io.github.longshou.mcyukkuri.headwear.PlacedHatEntity;
import io.github.longshou.mcyukkuri.motor.action.Await;
import io.github.longshou.mcyukkuri.motor.action.HeadLeap;
import io.github.longshou.mcyukkuri.motor.surface.SeatTarget;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * The brim huddle (user 12-08, PD-09): in rain a young on its parent's head that the cabin cannot take leaps onto the brim beside
 * her and shivers there against her side ({@code kid_brim_huddle}) while she shelters it with hers ({@code boat_shelter}, where she
 * would drift). The seat is the art package's (layout.py --huddle): abeam of her axis on her non-braid side, its distance by the
 * young's growth, turned with her heading at the tick it lands. It is a real brim place that the young's own leap reaches, so
 * nothing here moves a body: the seat is only where {@code HeadLeap} aims and what other riders keep off. One young huddles at a time.
 */
final class BrimHuddle {
    /** Growths a huddle seat exists for (a 0.30 young has no seat: its ordinary brim stop is already past the hull's limit). */
    private static final double MIN = .12, MAX = .25;
    /** Distance from her axis (model units, at the hull's own scale) by growth: the seat table of layout.py --huddle. */
    private static final double[] GROWTH = {.12, .15, .20, .25}, RHO = {9.77, 10.28, 11.03, 11.83};
    /** How far (hat units) a young may sit from its seat and still be the huddler: her stroke seat slides a little. */
    private static final double HOLDS = 1.5;
    /** The ordinary brim stops this far (degrees, around the hull) either side of the seat stay empty (layout.py huddle_blocks). */
    private static final double KEEP_OFF = 55;

    private BrimHuddle() {}

    /** The young's size against the hull's own scale: the growth the seat table is measured at. */
    private static double growth(YukkuriEntity young, PlacedHatEntity hat) {
        return young.growthScale() * young.getScale() / (hat.hullScale() / HullBounds.SCALE);
    }

    private static double rho(double growth) {
        double g = Mth.clamp(growth, GROWTH[0], GROWTH[GROWTH.length - 1]);
        for (int i = 1; i < GROWTH.length; i++) if (g <= GROWTH[i])
            return RHO[i - 1] + (RHO[i] - RHO[i - 1]) * (g - GROWTH[i - 1]) / (GROWTH[i] - GROWTH[i - 1]);
        return RHO[RHO.length - 1];
    }

    /** Her heading in the hull's own frame (unit vector over the hull's x, z). */
    private static Vec3 heading(YukkuriEntity captain, PlacedHatEntity hat) {
        double yaw = Math.toRadians(hat.getYRot() + hat.riders().yaw(captain.getUUID()));
        var at = captain.position();
        var frame = hat.frame();
        var d = frame.toLocal(at.add(-Math.sin(yaw), 0, Math.cos(yaw))).subtract(frame.toLocal(at)).multiply(1, 0, 1);
        return d.lengthSqr() < 1e-9 ? null : d.normalize();
    }

    /** The huddle seat for this young beside her now (hull-local, at the ordinary brim support height), or null when it has none: a
     *  size outside the table, no captain seated, or the seat is not a free brim place for it. */
    static SeatTarget seat(YukkuriEntity young, PlacedHatEntity hat) {
        var captain = hat.placeCarrier();
        double growth = growth(young, hat);
        boolean flying = young.getVehicle() == null;
        // in the air she may have shifted a little: the seat then follows her (the landing asks again whether it is free)
        if (captain == null || growth < MIN - .005 || growth > MAX + .005 || !flying && !hat.settled(captain)) return null;
        var forward = heading(captain, hat);
        if (forward == null) return null;
        var her = hat.riders().local(captain.getUUID());
        // her non-braid side: with her facing the bow (-Z) it is -X, so a quarter turn clockwise of her heading in (x, z)
        double out = rho(growth) / HullBounds.SCALE;
        double x = her.x + out * forward.z, z = her.z - out * forward.x;
        var height = hat.support(new Vec3(x, 0, z), young);
        if (height.isEmpty()) return null;
        // a rider already on the brim within the seat's keep-off arc stays where it is: the young does not leap onto it
        if (young.getVehicle() != hat) for (var rider : hat.getPassengers()) if (rider != captain && rider != young && rider instanceof YukkuriEntity other) {
            var at = hat.riders().local(other.getUUID());
            if (!hat.insideFloor(other, at) && Math.abs(Mth.wrapDegrees(Math.toDegrees(Math.atan2(at.z, at.x) - Math.atan2(z, x)))) <= KEEP_OFF) return null;
        }
        var seat = new SeatTarget(hat, new Vec3(x, height.getAsDouble(), z), SeatTarget.Kind.BRIM);
        // In the air the place is only where the leap aims; the landing itself asks whether it is still free (SeatTarget.land).
        return flying || seat.available(young, hat.riders().yaw(captain.getUUID())) ? seat : null;
    }

    /** Her heading in the hull's own frame: the yaw a huddler lands with (it faces the bow with her). */
    static float yaw(PlacedHatEntity hat) {
        var captain = hat.placeCarrier();
        return captain == null ? 0 : hat.riders().yaw(captain.getUUID());
    }

    /** A young on its parent's head that a huddle seat is open to: no cabin place for it, nobody else huddling or leaping to it. */
    static boolean wanted(YukkuriEntity young, PlacedHatEntity hat) {
        return AquaticLife.jumper(young) && !seatTakenByOther(hat, young) && hat.places(young, SeatTarget.Kind.CABIN, 1).isEmpty()
                && seat(young, hat) != null;
    }

    /** Whether another young is already huddling on {@code hat} or mid-leap from the captain's head toward it. */
    private static boolean seatTakenByOther(PlacedHatEntity hat, YukkuriEntity self) {
        var existing = huddler(hat);
        if (existing != null && existing != self) return true;
        var captain = hat.placeCarrier();
        if (captain == null) return false;
        for (var rider : captain.getPassengers()) {
            if (rider != self && rider instanceof YukkuriEntity y
                    && y.motor().current() instanceof HeadLeap leap && leap.forHost(hat)) return true;
        }
        return false;
    }

    /** Whether this young on the brim is sitting where its huddle seat is. */
    static boolean at(YukkuriEntity young, PlacedHatEntity hat) {
        var seat = seat(young, hat);
        return young.getVehicle() == hat && seat != null && hat.riders().local(young.getUUID()).distanceTo(seat.local()) <= HOLDS;
    }

    /** The young now playing the huddle clip on this hull, or null. */
    static YukkuriEntity huddler(PlacedHatEntity hat) {
        for (var rider : hat.getPassengers()) if (rider instanceof YukkuriEntity y && huddling(y)) return y;
        return null;
    }

    private static boolean huddling(YukkuriEntity young) {
        return young.motor().current() instanceof Await wait && Behaviors.KID_BRIM_HUDDLE.equals(wait.pose().clip());
    }

    /** The clip she plays in place of a drift while a young huddles against her (the hull's behavior hands it to the arbiter). */
    static String clip(PlacedHatEntity hat, String clip) {
        return YukkuriAction.BOAT_DRIFT.id().equals(clip) && huddler(hat) != null ? YukkuriAction.BOAT_SHELTER.id() : clip;
    }

    /** When the clip of the huddle she shelters began: her clock is the young's, so her bow answers its glance. */
    static long start(PlacedHatEntity hat, long own) {
        var young = huddler(hat);
        return young == null ? own : young.motor().current().pose().startTick();
    }

    /** An ordinary brim stop the huddler's seat keeps empty (the stop is hull-local), for every young but the huddler itself. */
    static boolean keepsOff(PlacedHatEntity hat, YukkuriEntity body, Vec3 stop) {
        var huddler = huddler(hat);
        if (huddler == null || huddler == body) return false;
        var seat = hat.riders().local(huddler.getUUID());
        double apart = Math.toDegrees(Math.atan2(stop.z, stop.x) - Math.atan2(seat.z, seat.x));
        return Math.abs(Mth.wrapDegrees(apart)) <= KEEP_OFF;
    }
}

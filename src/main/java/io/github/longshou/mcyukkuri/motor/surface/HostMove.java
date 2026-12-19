package io.github.longshou.mcyukkuri.motor.surface;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Walk;

/** One live choice for a supported place. The action rechecks the surface and room as it moves. */
public record HostMove(SeatTarget target, Action action, String refusal) {
    public boolean possible() { return action != null; }

    public static HostMove cabin(YukkuriEntity body, SurfaceHost host) {
        var seats = host.places(body, SeatTarget.Kind.CABIN, 1);
        return seats.isEmpty() ? new HostMove(null, null, "no_cabin_place") : toward(body, seats.getFirst());
    }

    private static HostMove tryHop(YukkuriEntity body, SeatTarget seat, Hop hop) {
        var check = hop.check(body);
        return check.ok() ? new HostMove(seat, hop, null) : new HostMove(seat, null, check.reason() + " detail=" + check.detail());
    }

    public static HostMove toward(YukkuriEntity body, SeatTarget seat) {
        var host = seat.host();
        if (seat.kind() == SeatTarget.Kind.HEAD) return new HostMove(seat, null, "head_requires_lift");
        // A fixed seat also prescribes a facing. The host entry action turns and settles on that line,
        // even when the rider is already standing at the right coordinates after a release.
        if (host.holdsSeat(body, seat.local())) return tryHop(body, seat, new Hop(host));
        var ability = BodyAbility.of(body);
        if (body.getVehicle() == host.entity() && ability.walkSpeed() > 0
                && !host.walkRoute(body, seat.local(), true).isEmpty())
            return new HostMove(seat, new Walk(host, seat.local()), null);
        if (ability.hopReach() <= 0) return new HostMove(seat, null, "no_hop_reach");
        return tryHop(body, seat, new Hop(host, seat.local()));
    }

    /** The first of {@code seats}, in the caller's order of preference, this body's own hop reaches (a leap off a lip or out of the
     *  hollow, never a walk); null when none does. */
    public static HostMove firstHop(YukkuriEntity body, java.util.List<SeatTarget> seats) {
        for (var seat : seats) {
            var move = tryHop(body, seat, new Hop(seat.host(), seat.local()));
            if (move.possible()) return move;
        }
        return null;
    }

    /** For boarding from outside or moving off a lip, Hop also knows how to use a rim entry. */
    public static Action board(YukkuriEntity body, SurfaceHost host) {
        if (body.getVehicle() == host.entity()) {
            var cabin = cabin(body, host);
            if (cabin.possible()) return cabin.action();
        }
        return new Hop(host);
    }
}

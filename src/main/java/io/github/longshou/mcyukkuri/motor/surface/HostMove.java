package io.github.longshou.mcyukkuri.motor.surface;

import io.github.longshou.mcyukkuri.entity.YukkuriEntity;
import io.github.longshou.mcyukkuri.motor.Action;
import io.github.longshou.mcyukkuri.motor.BodyAbility;
import io.github.longshou.mcyukkuri.motor.action.Hop;
import io.github.longshou.mcyukkuri.motor.action.Walk;

/** One live choice for a supported place. The action rechecks the surface and room as it moves. */
public record HostMove(SeatTarget target, Action action) {
    public static HostMove cabin(YukkuriEntity body, SurfaceHost host) {
        for (var seat : host.places(body, SeatTarget.Kind.CABIN, 1)) {
            var move = toward(body, seat);
            if (move != null) return move;
        }
        return null;
    }

    public static HostMove toward(YukkuriEntity body, SeatTarget seat) {
        var host = seat.host();
        if (seat.kind() == SeatTarget.Kind.HEAD) return null;
        // A fixed seat also prescribes a facing. The host entry action turns and settles on that line,
        // even when the rider is already standing at the right coordinates after a release.
        if (host.holdsSeat(body, seat.local())) {
            var entry = new Hop(host);
            return entry.check(body).ok() ? new HostMove(seat, entry) : null;
        }
        var ability = BodyAbility.of(body);
        if (body.getVehicle() == host.entity() && ability.walkSpeed() > 0
                && !host.walkRoute(body, seat.local(), true).isEmpty())
            return new HostMove(seat, new Walk(host, seat.local()));
        if (ability.hopReach() <= 0) return null;
        var hop = new Hop(host, seat.local());
        return hop.check(body).ok() ? new HostMove(seat, hop) : null;
    }

    /** For boarding from outside or moving off a lip, Hop also knows how to use a rim entry. */
    public static Action board(YukkuriEntity body, SurfaceHost host) {
        if (body.getVehicle() == host.entity()) {
            var cabin = cabin(body, host);
            if (cabin != null) return cabin.action();
        }
        return new Hop(host);
    }
}
